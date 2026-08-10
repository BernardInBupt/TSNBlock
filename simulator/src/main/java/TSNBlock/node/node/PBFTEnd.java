package TSNBlock.node.node;
import TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue;
import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.*;
import TSNBlock.node.task.*;
import TSNBlock.simulator.Main;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.util.*;

import static TSNBlock.math.RealTimeCwndChart.updateChart;
import static TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue.BlockPreTime;
import static TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue.DetectNodeID;
import static TSNBlock.node.routing.AbstractRoutingTable.getDistance;
import static TSNBlock.node.task.LeaderRaisePBFTProposalTask.Height;
import static TSNBlock.node.task.LeaderRaisePBFTProposalTask.PBFTBlockInterval;
import static TSNBlock.node.task.Scheduled_End_RTT_ReTrans_Detect.RetransRate;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.*;
import static TSNBlock.simulator.Timer.*;

// PBFT 主流程概览：
// genesisBlock 创世块
// raiseProposal 开始PBFT
// makeFastPath 下一阶段 pp
// packetBroadcast 广播
// receiveMessage 处理信息
// makeFastPath 下一阶段 p
// packetBroadcast 广播
// receiveMessage 处理信息
// countTheVote 计票
// receiveMessage 处理信息
// countTheVote 计票
// makeFastPath 下一阶段 c
// packetBroadcast 广播
// receiveMessage 处理信息
// countTheVote 计票
// receiveMessage 处理信息
// countTheVote 计票
// receiveBlock 接受区块
// acceptBlock 上链
// doSchedule 周期性出块
// raiseProposal 开始PBFT
public class PBFTEnd extends ElectEnd {
    public static final Integer makeVoteProcessDuration = MAKEVOTEPROCESSDURATION;// 发送选票的传输时延
    public static final Integer ProcessVoteTradeOff = PROCESSVOTETRADEOFF;// 验证选票的时间
    // 块 -> 阶段 -> 已收到投票数。阶段 2/3 分别对应 prepare/commit 的计票。
    public final Map<DataBlock, Map<Integer,Integer>>theVoteCount = new HashMap<>();// 块-阶段-选票数
    // prepare/commit 先于 pre-prepare 到达时暂存，等区块被注册后再释放。
    public final HashSet<PBFTVoteBlockTask> theVoteBlockTasksWAITingPrimary = new HashSet<>();// 提前抵达选票缓存
    // 交易驱动出块模式下交易到达可能连续唤醒 leader；该标记避免同一高度重复发起多个 PBFT proposal。
    private boolean proposalInFlight = false;
    // 同一个 block 的本地 commit/执行只能安排一次，避免 phase 3 迟到投票重复触发 execute continuation。
    private final Set<Integer> commitExecutionScheduledBlockIds = new HashSet<>();
    /**
     * Instantiates a new Node.
     * @param nodeID            the node id
     * @param numConnection     the number of connections a node can have
     * @param regionID            the region
     * @param routingTableName  the routing table name
     * @param consensusAlgoName the consensus algorithm name
     */
    public PBFTEnd(
            int nodeID, int numConnection, int regionID, String routingTableName, String consensusAlgoName, boolean candidateFlag
    ) {
        super(nodeID, numConnection, regionID, routingTableName, consensusAlgoName, candidateFlag);
    }
	/**
	 * 重置回起始状态,不改组网络
	 */
	public void reset(){
		super.reset();
		this.theVoteCount.clear();
		this.theVoteBlockTasksWAITingPrimary.clear();
        this.proposalInFlight = false;
        this.commitExecutionScheduledBlockIds.clear();
	}

    @Override
    protected String consensusTimeBreakdownProtocolLabel() {
        return "PBFT";
    }

    @Override
    protected boolean isBestEffortProposalLeader() {
        return this.nodeID == L;
    }
    /**
     * Mint the genesis block.
     */
    public void genesisBlock() {
        Block genesis = this.consensusAlgo.genesisBlock();
        registerConsensusBlock(genesis);
        // genesis 也走 PBFT 三阶段，让所有统计路径和普通区块保持一致。
        makeFastPath(genesis, 1,null);
        if(Block_Consensus_Mode == "FIXED_INTERVAL"){
            long LeaderRaiseTime = getCurrentTime()+PBFTBlockInterval;
            if(MESSAGESCHEDULEDMODE){
                LeaderRaiseTime = (getCurrentTime()+PBFTBlockInterval) + (CYCLE-((getCurrentTime()+PBFTBlockInterval)%CYCLE));
                 putTaskAbsoluteTime(new LeaderRaisePBFTProposalTask(this,   LeaderRaiseTime), LeaderRaiseTime);
                if((LeaderRaiseTime)%CYCLE != 0){
                    System.out.println("CYCLE ERROR");
                }
                // System.out.println("LeaderRaiseTime:" + (((getCurrentTime()-getCurrentTime()%PBFTBlockInterval+PBFTBlockInterval) + (CYCLE-((getCurrentTime()+PBFTBlockInterval)%CYCLE)))));
            }else{
                putTaskAbsoluteTime(new LeaderRaisePBFTProposalTask(this,   LeaderRaiseTime),LeaderRaiseTime);
            }
        }
    }
    /**
     * raiseProposal.
     * 含有
     * receivedBlock.add(createdBlock);
     */
    private void scheduleLeaderBuildAndRaiseProposal() {
        Set<Transaction> selectedTransactions = selectTransactionsForBlock();
        long proposalStartTime = getCurrentTime();
        // PBFT 交易驱动模式下，build task 一旦安排出去，就视为当前高度已经有一个 proposal 在路上，
        // 避免 build delay 窗口里再次被 nextBlock() 重复排出同高度提案。
        proposalInFlight = true;
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.LEADER_BUILD_BLOCK,
                selectedTransactions.size(),
                0,
                "PBFT leader build block height=" + (((End) this).getBlock().getHeight() + 1)
                        + " node=" + this.getNodeID(),
                () -> raiseProposal(proposalStartTime, selectedTransactions)
        );
    }

    /**
     * leader 构块时延结束后，才真正创建并广播 pre-prepare。
     *
     * 这里把 block.time 固定为 `proposalStartTime`，这样 PBFT 的最终共识时间会自然包含 leader 构块开销。
     */
    private void raiseProposal(long proposalStartTime, Set<Transaction> selectedTransactions){
        if (((End) this).getBlock().getHeight() >= getEffectiveBlockStopHeightLimit()) {
            proposalInFlight = false;
            return;
        }
        long blockSize = Block.calculatePackedBlockSize(selectedTransactions.size());
        PBFTBlock createdBlock = new PBFTBlock((PBFTBlock) this.block, this, proposalStartTime, blockSize, selectedTransactions);
        if(createdBlock.getHeight()%100 == 0){
            System.out.println("Simulation Height:" + createdBlock.getHeight());
			MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
			MemoryUsage heapMemoryUsage;
			heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
			int USED_MEMORY_MB = Math.toIntExact(heapMemoryUsage.getUsed() / 1024 / 1024);
			System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
			if(USED_MEMORY_MB>60000){
				Main.PackageMemoryScanner.scanPackageMemory("TSNBlock");
			}
        }
        registerConsensusBlock(createdBlock);
        // leader 自己创建的 pending block 也要锁交易，否则下一轮出块可能重复选择同一批交易。
        lockTransactionsForBlock(createdBlock);
        // leader 创建区块后进入 pre-prepare 阶段。
        makeFastPath(createdBlock, 1,null);
    }

    /**
     * makeFastPath 进行第X Phase阶段
     * @param dataBlock the dataBlock
     * @param phase the phase number, 1 as pre-prepare, 2 as prepare, 3 as commit
     */
    private void makeFastPath(DataBlock dataBlock, Integer phase, PBFTVoteBlockTask message){
        // phase 1/2/3 分别对应 pre-prepare、prepare、commit。
        switch (phase) {
            case 1:
                // 向其他节点发送Pre-Prepare
				if(this.nodeID == L) {
					// System.out.println("Start Consensus At:"+getCurrentTime());
					if(ENABLE_End_Scheduling)System.out.println("Start Phase:"+phase);
					packetBroadcast(dataBlock, phase, message);
					receivedBlock.add((Block) dataBlock);
					Map<Integer, Integer> tempPhase = new HashMap<>();
					tempPhase.put(2,0);
					tempPhase.put(3,0);
					theVoteCount.put(dataBlock, tempPhase);
				}else {
					// System.out.println("Start Relay Consensus At:"+getCurrentTime());
					packetBroadcast(dataBlock, phase, message);
				}
                break;
            case 2:
                // 向其他节点发送Prepare
                if(ENABLE_End_Scheduling)System.out.println("Start Phase:"+phase+" From:"+message.from.getNodeID()+" To:"+message.to.getNodeID());
                packetBroadcast(dataBlock, phase, message);
                break;
            case 3:
                // 向其他节点发送Commit
                if(ENABLE_End_Scheduling)System.out.println("Start Phase:"+phase+" From:"+message.from.getNodeID()+" To:"+message.to.getNodeID() );
                packetBroadcast(dataBlock, phase, message);
                break;
        }
    }
    private void packetBroadcast(DataBlock dataBlock, Integer phase, PBFTVoteBlockTask message){
        long RaiseTime;
        if(message == null){// pp阶段是没有前置消息
            // 对 leader 自己新建的 proposal，RaiseTime 应锚定在“进入构块阶段的起点”，
            // 这样后续 prepare/commit/finality 的时延统计才能把本地构块耗时一并算进去。
            RaiseTime = dataBlock instanceof Block ? ((Block) dataBlock).getTime() : getCurrentTime();
        }else {
            RaiseTime = message.RaiseTime;
        }
        // 寻找全部其他节点
        List<End> endList = new ArrayList<>(getPeers());
        Collections.sort(endList);
        // System.out.println(endList);
        long EarliestStartTime = getCurrentTime();
        // Set<Long> AssignedEndTimeSlot = new HashSet<>();
        Map<Integer, Integer> TimeMap = new TreeMap<>();// 调度时间的键值对 时间对ID 修改调度顺序
        if(MESSAGESCHEDULEDMODE) {// 调度模式
            // PBFT 专用调度只对 pre-prepare 使用预计算时间表，后续阶段按实际到达时间继续传播。
			if (phase == 1) {
				for (End electNode : endList) {
					if (messageScheduled.get(phase).get(this.nodeID).containsKey(electNode.getNodeID())) {
						// System.out.println("thisnode:" + this.nodeID+ " To:"+electNode.getNodeID()+"Phase:"+phase);
						// System.out.println("phase:" + phase + "this.nodeID:" + this.nodeID + "electNode:"+electNode.getNodeID());
						// System.out.println("messageScheduled:" + messageScheduled.get(phase).get(this.nodeID).get(electNode.getNodeID()));
						if (messageScheduled.get(phase).get(this.nodeID).get(electNode.getNodeID()).containsKey(this.nodeID)) {
							int time = messageScheduled.get(phase).get(this.nodeID).get(electNode.getNodeID()).get(this.nodeID);
							TimeMap.put(electNode.getNodeID(), time);
						}
					}
				}
			}else {
				for (End electNode : endList) {
					TimeMap.put(electNode.getNodeID(), (int) (getCurrentTime() - RaiseTime));
				}
			}
		}else{
			for (End electNode : endList) {
				TimeMap.put(electNode.getNodeID(), (int) (getCurrentTime() - RaiseTime));
			}
		}
		// 将 TreeMap 的 entrySet 转换为 List
		List<Map.Entry<Integer, Integer>> sortedTimeMapEntries = new ArrayList<>(TimeMap.entrySet());
		// 使用 Comparator 按值（时间）升序排序 List
		sortedTimeMapEntries.sort(Comparator.comparingInt(Map.Entry::getValue));
		// 遍历排序后的 List
		for (Map.Entry<Integer, Integer> entry : sortedTimeMapEntries) {
			int ToNodeID = entry.getKey(); // ToNodeID 实际上是 electNodeID
			int OriginScheduledTime = entry.getValue(); // 这是预计发送的时间值
			// System.out.println("ElectNodeID: " + ToNodeID + ", Time: " + time);
			long ScheduledTime = RaiseTime + OriginScheduledTime;
			// if (phase == 1)System.out.println("From:" + nodeID + " To:"+ToNodeID + " ScheduledTime:"+OriginScheduledTime+" CurrentScheduledTime:"+ScheduledTime);
			if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("From:" + nodeID + " To:"+ToNodeID + " ScheduledTime:"+OriginScheduledTime+" CurrentScheduledTime:"+ScheduledTime);
			if(ScheduledTime < EarliestStartTime){
				if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("Warn Time-OverTime SendToNode:" + ToNodeID + "\tscheduledTime:" + ScheduledTime + "\tCurrentTime:" + getCurrentTime() + "\tMessage:" + message);
				addOverTimeTimes();
				if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.flush();
				ScheduledTime = EarliestStartTime;
			}
			SendPBFTMessageTS(ToNodeID, phase, ScheduledTime, dataBlock, RaiseTime);
		}
		if(nodeID==L)System.out.println("Leader BrocastFinished!");
        // if(ENABLE_DEBBUGER_LOG)if(phase==1)DEBUGGER_TEXT_FILE.println("NodeFrom:"+this.nodeID+" NodeTo:"+electNode.getNodeID()+" Phase:"+phase+" Duration:"+getDistance(this,electNode));
    }

    /**
     * replica 收到合法 pre-prepare 后，不再立刻进入 prepare。
     *
     * 这里先模拟“验证 proposal / 校验交易 / 校验证明”的本地处理开销，
     * 处理完成后才真正锁交易、广播 prepare，并释放之前缓存的 prepare/commit 投票。
     */
    private void scheduleReplicaProposalProcessing(PBFTVoteBlockTask message) {
        Block block = message == null ? null : message.getBlock();
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.REPLICA_PROCESS_PROPOSAL,
                block == null ? 0 : block.getTransactionCount(),
                0,
                "PBFT replica process proposal height=" + (block == null ? -1 : block.getHeight())
                        + " node=" + this.getNodeID(),
                () -> finishReplicaProposalProcessing(message)
        );
    }

    private void finishReplicaProposalProcessing(PBFTVoteBlockTask message) {
        if (message == null) {
            return;
        }
        Block block = message.getBlock();
        if (block == null || !receivedBlock.contains(block)) {
            return;
        }
        // pre-prepare 在 replica 真正处理完成后，才把交易锁进本地 pending 集，避免把处理时延偷成 0。
        lockTransactionsForBlock(block);
        if(ENABLE_SCHEDULED_PHASE_Debugger)DEBUGGER_TEXT_FILE.println("Simulation TO:"+this.nodeID+"phase1 end Time :" + (getCurrentTime()-message.RaiseTime));
		if(RPP){
			if(messageScheduled.get(1).containsKey(this.nodeID)){
				makeFastPath(message.getBlock(),1, message);
			}
		}
		makeFastPath(message.getBlock(),2, message);
        releaseWaitingVotesForBlock(block);
    }

    /**
     * PBFT 的 prepare/commit 验票采用独立的 O(1) 本地处理时延。
     *
     * 这条路径只在 phase 2/3 使用，并可通过 `ENABLE_PBFT_VOTE_PROCESSING_SIMULATION`
     * 单独关闭，而不影响构块 / proposal 处理 / commit execute 三个阶段。
     */
    private void scheduleReplicaVoteProcessing(PBFTVoteTask voteTask) {
        if (voteTask == null) {
            return;
        }
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.PBFT_REPLICA_PROCESS_VOTE,
                0,
                0,
                "PBFT replica process vote phase=" + voteTask.getPhase()
                        + " height=" + (((Block) voteTask.getBlock()).getHeight())
                        + " node=" + this.getNodeID(),
                () -> countTheVote(voteTask, voteTask.getPhase())
        );
    }

    private void releaseWaitingVotesForBlock(DataBlock dataBlock) {
        if (dataBlock == null || theVoteBlockTasksWAITingPrimary.isEmpty()) {
            return;
        }
        Iterator<PBFTVoteBlockTask> iterator = theVoteBlockTasksWAITingPrimary.iterator();
        while (iterator.hasNext()) {
            PBFTVoteBlockTask waitingVote = iterator.next();
            if (waitingVote.getBlock() == dataBlock) {
                scheduleReplicaVoteProcessing(waitingVote);
                iterator.remove();
            }
        }
    }

    /**
     * phase 3 达到阈值后，PBFT 不再立刻把块记为本地完成；
     * 而是先模拟执行/提交该块里的交易，再统一进入 finality / TxnPool 清理 / 统计输出。
     */
    private void scheduleReplicaCommitExecution(Block block, long raiseTime) {
        if (block == null || !commitExecutionScheduledBlockIds.add(block.getId())) {
            return;
        }
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.REPLICA_COMMIT_EXECUTE,
                block.getTransactionCount(),
                0,
                "PBFT replica commit execute height=" + block.getHeight()
                        + " node=" + this.getNodeID(),
                () -> finishReplicaCommitExecution(block, raiseTime)
        );
    }

    private void finishReplicaCommitExecution(Block block, long raiseTime) {
        try {
            if (block == null || acceptedBlock.contains(block)) {
                return;
            }
            receiveBlock(block);
            if (this.nodeID == L) {
                proposalInFlight = false;
            }
            if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("共识完成 节点"+this.nodeID+"完成时间："+getCurrentTime());
            recordConsensusFinality(block, getCurrentTime() - raiseTime);
            if(ENABLE_SCHEDULED_PHASE_Debugger)DEBUGGER_TEXT_FILE.println("Simulation TO:"+this.nodeID+"phase3 end Time :" + (getCurrentTime()-raiseTime));
            if(isBestEffortLikeMode()){
                if(this.nodeID == L) {
					long leaderRaiseTime;
					if (MESSAGESCHEDULEDMODE){
						leaderRaiseTime = Math.max((getCurrentTime()/10000+1)*10000,EndAvailableTransmissionTime.get(1));
					}else{
						leaderRaiseTime = getCurrentTime();
					}
					putTaskAbsoluteTime(new LeaderRaisePBFTProposalTask(this,leaderRaiseTime),leaderRaiseTime);
				}
            }
            if (BlockConsensus.get(block) == Math.toIntExact(getCurrentTime() - raiseTime)) {
                System.out.println("ConsensusTime:" + (getCurrentTime() - raiseTime));
            }
        } finally {
            if (block != null) {
                commitExecutionScheduledBlockIds.remove(block.getId());
            }
        }
    }

	private void SendPBFTMessageTS(int ToNodeID, int phase, long ScheduledTime, DataBlock dataBlock, long RaiseTime){
		TCP ThePeerTCP = ((EndRoutingTable)this.getRoutingTable()).TCPs.get(ToNodeID);
		SP ThePeerSP = null;
		SPLabel AllocatedSPLabel = null;
		int SendPort = 0;
		int Payload;
		if (phase == 1) {
			// pre-prepare 携带完整区块，网络 payload 使用动态块大小；调度模式仍以 DATA_SIZE_PP 上限做预算。
			Payload = dataBlock instanceof Block ? proposalPayloadSize((Block) dataBlock) : DATA_SIZE_PP;
		} else if (phase == 2) {
			Payload = DATA_SIZE_P;
		} else if (phase == 3) {
			Payload = DATA_SIZE_C;
		}else {
			throw new IllegalArgumentException("phase 非法 phase：" + phase);
		}
		if(PeerMPTCPMode){
			// 在多条 MPTCP 子流中优先选择当前可发送时间最早的一组端口。
			MPTCP ThePeerMPTCP = ((MPTCP)ThePeerTCP);
			int Priority;
			if (EndAvailableTransmissionTime == null || EndAvailableTransmissionTime.isEmpty()) {
				throw new RuntimeException("EndAvailableTransmissionTime is null or empty");
			}
			{
				// 1. 找出 Map 中的最小值
				// minTime 会是一个 Optional<Long>
				Long minTime = EndAvailableTransmissionTime.values().stream()
						.min(Long::compare)
						.get(); // 因为 Map 不为空，所以可以直接 get()
				// 2. 筛选出所有等于最小值的 Key
				List<Integer> minKeys = EndAvailableTransmissionTime.entrySet().stream()
						.filter(TimeEntry -> TimeEntry.getValue() < minTime + 10)
						.map(Map.Entry::getKey)
						.toList();

				// 3. 从这个 Key 列表中随机选择一个
				if (minKeys.size() == 1) {
					Priority = minKeys.get(0);
				} else {
					// 当有多个最小值 Key 时，随机选择一个
					int randomIndex = (int) (Math.random() * minKeys.size());
					Priority = minKeys.get(randomIndex);
				}
			}

			SendPort = Priority + MPTCP_Start_Port -1;
			//TS->HBW->Basic
			AllocatedSPLabel = ThePeerMPTCP.SPort_RPort2SPLabel.get(SendPort).get(TS_LSP_ReceiverPort);
			if(ThePeerMPTCP.SPUnits.get(AllocatedSPLabel) != null){//有TS走TS,没有用Basic
				ThePeerSP = ThePeerMPTCP.SPUnits.get(AllocatedSPLabel).clone();
			}else{
				AllocatedSPLabel = ThePeerMPTCP.SPort_RPort2SPLabel.get(SendPort).get(Basic_LSP_ReceiverPort);
				ThePeerSP = null;
			}
		}
		// 普通 TCP 分支保留 null SPLabel/PeerSP，sendDataFragment 会固定选择基础物理接口。
		// PBFT 三个 phase 都必须走这里，否则关闭 MPTCP 后会出现“协议仍运行但完全不发消息”。
		PBFTVoteBlockTask messageTask = new PBFTVoteBlockTask(this, (PBFTEnd) NODE_MAP.get(ToNodeID),
				Payload, ((Block)dataBlock), makeVoteProcessDuration, phase, RaiseTime, ThePeerSP, AllocatedSPLabel);
		messageTask.StartTime = ScheduledTime;
		sendDataFragment(ThePeerTCP, AllocatedSPLabel, messageTask, ScheduledTime, SendPort);
	}
    /**
     * countTheVote
     * @param Vote the Vote from peer
     * @param phase the phase number, 1 as pre-prepare, 2 as prepare, 3 as commit
     */
    private void countTheVote(PBFTVoteTask Vote, Integer phase){
        if(phase == 1){
			System.out.println(" Vote.GetBlock():"+Vote.getBlock() + "Node:"+this.nodeID+" Phase:"+phase +"theVoteCount:"+this.theVoteCount+" Vote:"+Vote);
		}
		this.theVoteCount.get(Vote.getBlock()).put(phase, this.theVoteCount.get(Vote.getBlock()).get(phase)+1);//记票加一

        if(ENABLE_DEBBUGER_LOG)if(nodeID == 1)DEBUGGER_TEXT_FILE.println("NodeID:"+nodeID+"phase:"+phase+"VoteCount:"+this.theVoteCount.get(Vote.getBlock()).get(phase));
        if(phase==2){//2
            // prepare 阶段达到阈值后进入 commit。主节点和普通节点的自票计算略有差异。
            if(this.nodeID != 1 && this.theVoteCount.get(Vote.getBlock()).get(phase)==((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2-1)){// 主节点需要2f个
                if(ENABLE_SCHEDULED_PHASE_Debugger)DEBUGGER_TEXT_FILE.println("Simulation TO:"+this.nodeID+"phase2 end Time :" + (getCurrentTime()-Vote.RaiseTime));
                makeFastPath(Vote.getBlock(),phase+1, (PBFTVoteBlockTask)Vote);
            }else if(this.nodeID == 1 && this.theVoteCount.get(Vote.getBlock()).get(phase)==((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)){
                if(ENABLE_SCHEDULED_PHASE_Debugger)DEBUGGER_TEXT_FILE.println("Simulation TO:"+this.nodeID+"phase2 end Time :" + (getCurrentTime()-Vote.RaiseTime));
                makeFastPath(Vote.getBlock(),phase+1, (PBFTVoteBlockTask)Vote);
            }
            return;
        }
        if(phase==3){//2
            // System.out.println("Consensus NodeID:" + nodeID + " Time:" + getCurrentTime());
            // commit 阶段达到 2f 后，本节点认为该块完成共识并进入统一上链统计。
            if(this.theVoteCount.get(Vote.getBlock()).get(phase)==((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)){//theVoteCount足够票数后BlockConsensus计票，BlockConsensus足够后BlockConsensus计时
                // PBFT 没有 HotStuff QC；commit phase 达到 2f 是最接近 QC-ready 的事件。
                // 这里只把 blockId 标成 certified；交易继续留在每个节点的本地池，直到该节点
                // commit/execute 完成后自行移除。
                certifyTransactionsForBlock((Block) Vote.getBlock());
                scheduleReplicaCommitExecution((Block) Vote.getBlock(), Vote.RaiseTime);
            }
        }
    }
    /**
     * Next Block. LeaderNode Raise Next Block Proposal.
     *
     // * @param message the message
     */
    public void nextBlock() {
        // *测试节点* //
        if(DeBug_SET){
            // --- 2. 打印所有内层 Set 的大小 ---
            System.out.println("\n--- Print DebugSetMap Size ---");
            // 遍历第一层 Map (键是 Integer, 值是 Map<Integer, Set<Integer>>)
            for (Map.Entry<Integer, Map<Integer, Set<Integer>>> outerEntry : DebugSetMap.entrySet()) {
                Integer phaseId = outerEntry.getKey(); // 获取阶段ID
                Map<Integer, Set<Integer>> middleMap = outerEntry.getValue(); // 获取第二层 Map

                // 遍历第二层 Map (键是 Integer, 值是 Set<Integer>)
                for (Map.Entry<Integer, Set<Integer>> innerEntry : middleMap.entrySet()) {
                    Integer groupId = innerEntry.getKey(); // 获取分组ID
                    Set<Integer> debugSet = innerEntry.getValue(); // 获取内层 Set

                    // 打印当前 Set 的键（阶段ID, 分组ID）和它的大小
                    System.out.println("Phase ID: " + phaseId + ", Group ID: " + groupId + " -> Set Size: " + debugSet.size());
                    innerEntry.getValue().clear();
                }
            }
        }
		// if(((End)this).getBlock().getHeight()%100==0){
		// 	BLOCK_CONSENSUS_TEXT_FILE.println("SimulatedSendMes NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch );
		// 	for (Map.Entry<Block, Integer> BlockEntry : BlockConsensus.entrySet()) {
		// 		BLOCK_CONSENSUS_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES +  " Height: " + BlockEntry.getKey().getHeight() + "Block Consensus Time: " + BlockEntry.getValue() );
		// 	}
		// 	BLOCK_CONSENSUS_TEXT_FILE.flush();
		// }
        // // 计算对称差集
        // Set<Integer> symmetricDifference = new HashSet<>(DebugSet1);
        // symmetricDifference.addAll(DebugSet1);      // 先合并A和B
        // Set<Integer> intersection = new HashSet<>(DebugSet2);
        // intersection.retainAll(DebugSet2);          // 找出交集
        // symmetricDifference.removeAll(intersection); // 移除交集，保留差异
        //
        // System.out.println("Difference:" + symmetricDifference);
        // PBFT 的继续提案条件与实验停止条件必须一起切到新的统一高度字段 BLOCK_STOP_HEIGHT；
        // 否则关闭“按高度停止”后，这里仍会被旧的高度门槛提前截断。
        if(((End)this).getBlock().getHeight() < getEffectiveBlockStopHeightLimit()){
            if (proposalInFlight) {
                return;
            }
            if(-1 == ((End)this).getBlock().getHeight()){
                System.out.println("Error Consensus");
            }
            int Height = ((End)this).getBlock().getHeight();
            System.out.println("Height:" + ((End)this).getBlock().getHeight());

            long LeaderRaiseTime = getCurrentTime();
            if(Block_Consensus_Mode == "FIXED_INTERVAL"){
                if(LeaderRaiseTime%CYCLE != 0){
                    System.out.println("CYCLE ERROR");
                }
            }

            if(isBestEffortLikeMode() && !shouldStartBestEffortBlock()){
                // 交易驱动模式不再无交易连续出空块：主节点等待交易阈值，或等待 GST-10s 后由兜底任务允许空块。
                return;
            }

            this.scheduleLeaderBuildAndRaiseProposal();

            if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.flush();
            System.out.println("CurrentTime: " + getCurrentTime() + "Next LeaderRaiseTime:" + LeaderRaiseTime);
        }
    }

    /**
     * Receive message.
     *
     * @param message the message
     */
    public void receiveMessage(AbstractMessageTask message) {
        // System.out.println("Recv Message: " + message.hashCode() + " Message：" + message);
        if (!(message instanceof PBFTVoteTask)) {
            // 背景流量等非 PBFT 消息到达共识节点后只消耗网络资源，不进入 PBFT 状态机。
            return;
        }
        PBFTEnd from = (PBFTEnd) message.getFrom();

        //*处理*//
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            if(message.FragmentNo == message.TotalFragment){
                int ScheduledTime = messageScheduled.get(((PBFTVoteBlockTask) message).getPhase()).get(message.getFrom().getNodeID()).get(message.getTo().getNodeID()).
                        get(this.nodeID);
                if(ScheduledTime < (getCurrentTime() - ((PBFTVoteBlockTask) message).RaiseTime)){
                    HOPMEASURE_TEXT_FILE.println(" Warn Time-OverTime Phase:"+ ((PBFTVoteBlockTask) message).getPhase() + "Node:" + this.nodeID + "Received PBFTVoteBlockTask at" + ScheduledTime + "\tCurrentTime:" + getCurrentTime() + "\tMessage:"+message);
                    addOverTimeTimes();
                    DEBUGGER_TEXT_FILE.flush();
                    HOPMEASURE_TEXT_FILE.flush();
                }else{
                    HOPMEASURE_TEXT_FILE.println("Node:" + this.nodeID + "Received PBFTVoteBlockTask at" + ScheduledTime + "CurrentTime Is" + getCurrentTime()%PBFTBLOCKINTERVAL);
                }
            }else{
                HOPMEASURE_TEXT_FILE.println("Node:" + this.nodeID + "Received PBFTVoteBlockTask No" + message.FragmentNo + "CurrentTime Is" + getCurrentTime()%PBFTBLOCKINTERVAL);
            }
        }
        if (message instanceof PBFTVoteTask) {// 接收节点收到新选票
            DataBlock dataBlock = ((PBFTVoteTask) message).getBlock();
            if(message instanceof PBFTVoteBlockTask){
                if(!(receivedBlock.contains(dataBlock))&&((PBFTVoteBlockTask) message).getPhase()==1){// 首次通过pp收到区块
                    receivedBlock.add((Block) dataBlock);
                    // DEBUGGER_TEXT_FILE.println("This.ID:"+this.nodeID+" dataBlock:"+dataBlock);
                    Map<Integer, Integer> tempPhase = new HashMap<>();
                    tempPhase.put(2,0);
                    tempPhase.put(3,0);// TODO 第三阶段还未开始时如果收到第三阶段的票，该怎么办？
                    this.theVoteCount.put(dataBlock, tempPhase);
                    // System.out.println("Vote.GetBlock():"+dataBlock);
                    if (this.consensusAlgo.isReceivedBlockValid((Block) dataBlock, this.block)) {// 合法块
                        scheduleReplicaProposalProcessing((PBFTVoteBlockTask) message);
                        return;
                    }else{// 应该没有 非法块
                        theVoteCount.remove(dataBlock);
                        DEBUGGER_TEXT_FILE.println("ERROR出现非法块" + dataBlock);
                        return;
                    }
                }
                if ((receivedBlock.contains(dataBlock))) {// 收到p,c合法块
                    int phase = ((PBFTVoteTask) message).getPhase();
                    if (phase == 2 || phase == 3) {
					    scheduleReplicaVoteProcessing((PBFTVoteTask) message);
                    }
                }else{// 应该没有 非法块
                    if(this.consensusAlgo.isReceivedBlockValid((Block) dataBlock, this.block)){//合法但是还没收到pp,无法确认
                        // 网络乱序时 prepare/commit 可能先到，先缓存，等 pre-prepare 注册区块后再计票。
                        // DEBUGGER_TEXT_FILE.println("WARN出现未注册非法块:NodeFrom:"+from.nodeID+" NodeTo:"+this.nodeID+" Phase:"+((PBFTVoteBlockTask) message).getPhase()+" Duration:"+((PBFTVoteBlockTask) message).getDuration()+"Recieved");
                        // DEBUGGER_TEXT_FILE.println("WARN出现未注册非法块:" + dataBlock);
                        // DEBUGGER_TEXT_FILE.println("WARN出现未注册非法块:" + receivedBlock);
                        theVoteBlockTasksWAITingPrimary.add((PBFTVoteBlockTask) message);
                    }
                    else{
                        DEBUGGER_TEXT_FILE.println("ERROR出现非法块" + dataBlock);
                    }
                }
            }else if(message instanceof PBFTVoteTxnTask){//TODO 交易接受过程
                // PBFTVoteTxnTask.signNum ++;
                // putTask(PBFTVoteTxnTask);
            }
        }
    }

    /**
     * Do Schedule.
     *
     * @param task the message
     */
    public void doSchedule(AbstractScheduledTask task) {
        super.doSchedule(task);
    }
}
