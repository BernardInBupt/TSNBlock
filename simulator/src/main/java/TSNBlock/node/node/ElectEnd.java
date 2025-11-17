package TSNBlock.node.node;
import TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue;
import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.*;
import TSNBlock.node.consensus.AbstractConsensusAlgo;
import TSNBlock.node.routing.AbstractRoutingTable;
import TSNBlock.node.task.*;

import java.util.*;

import static TSNBlock.math.RealTimeCwndChart.updateChart;
import static TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue.BlockPreTime;
import static TSNBlock.node.routing.AbstractRoutingTable.getDistance;
import static TSNBlock.node.task.LeaderRaisePBFTProposalTask.PBFTBlockInterval;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.DebugSetMap;
import static TSNBlock.simulator.Timer.*;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;

// 流程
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
public class ElectEnd extends End {
    public static final Map<Block, Map<ElectEnd, Long>>NodeConsensus = new HashMap<>();// 区块-节点-共识时间
    public static final Map<Block, Long>BlockConsensus = new HashMap<>();// 区块-共识时间  先存共识节点数，再存共识时间
    public static final Integer makeVoteProcessDuration = MAKEVOTEPROCESSDURATION;// 发送选票的传输时延
    public static final Integer ProcessVoteTradeOff = PROCESSVOTETRADEOFF;// 验证选票的时间
    public final Map<DataBlock, Map<Integer,Integer>>theVoteCount = new HashMap<>();// 块-阶段-选票数
    public final HashSet<PBFTVoteBlockTask> theVoteBlockTasksWAITingPrimary = new HashSet<>();// 提前抵达选票缓存
    public static long OverTimeTimes = 0;
    public final boolean CandidateFlag;
    /**
     * Instantiates a new Node.
     * @param nodeID            the node id
     * @param numConnection     the number of connections a node can have
     * @param regionID            the region
     * @param routingTableName  the routing table name
     * @param consensusAlgoName the consensus algorithm name
     */
    public ElectEnd(
            int nodeID, int numConnection, int regionID, String routingTableName, String consensusAlgoName, boolean CandidateFlag
    ) {

        super(nodeID, regionID, routingTableName, numConnection, consensusAlgoName);

        this.CandidateFlag = CandidateFlag;
        try {
            this.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    End.class).newInstance(this);
            this.consensusAlgo = (AbstractConsensusAlgo) Class.forName(consensusAlgoName).getConstructor(
                    End.class).newInstance(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    /**
     * Mint the genesis block.
     */
    public void genesisBlock() {
        Block genesis = this.consensusAlgo.genesisBlock();
        if(genesis instanceof Block){
            NodeConsensus.put((Block)genesis, new HashMap<>());
            BlockConsensus.put((Block)genesis, 0L);
        }

        // End LeaderEnd = (End)this;
        // TCP End2TCP = ((EndRoutingTable)LeaderEnd.getRoutingTable()).TCPs.get(9);
        // MPTCP End2MPTCP = ((MPTCP)End2TCP);
        // Map<Integer, SPLabel> RPort2SPLabel = End2MPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port);
        // SPLabel TS_SPLabel = RPort2SPLabel.get(TS_LSP_ReceiverPort);
        // SPLabel HBW_SPLabel = RPort2SPLabel.get(HBW_LSP_ReceiverPort);
        // double TS_CWND = End2MPTCP.TheCCA.subflows.get(TS_SPLabel).cwnd;
        // double HBW_CWND = End2MPTCP.TheCCA.subflows.get(HBW_SPLabel).cwnd;
        // updateChart(TS_CWND, HBW_CWND, 0 , 0);

        makeFastPath(genesis, 1,null);
        if(Block_Consensus_Mode == "FIXED_INTERVAL"){
            long LeaderRaiseTime = getCurrentTime()+PBFTBlockInterval;
            if(MESSAGESCHEDULEDMODE){
                LeaderRaiseTime = (getCurrentTime()+PBFTBlockInterval) + (CYCLE-((getCurrentTime()+PBFTBlockInterval)%CYCLE));
                 putTaskAbsoluteTime(new LeaderRaisePBFTProposalTask(this, 0, getCurrentTime(), LeaderRaiseTime), LeaderRaiseTime);
                if((LeaderRaiseTime)%CYCLE != 0){
                    System.out.println("CYCLE ERROR");
                }
                // System.out.println("LeaderRaiseTime:" + (((getCurrentTime()-getCurrentTime()%PBFTBlockInterval+PBFTBlockInterval) + (CYCLE-((getCurrentTime()+PBFTBlockInterval)%CYCLE)))));
            }else{
                putTaskAbsoluteTime(new LeaderRaisePBFTProposalTask(this, 0, getCurrentTime(), LeaderRaiseTime),LeaderRaiseTime);
            }
        }
    }
    /**
     * Receive block.
     * Recive(raise) Accept(mid) AddToChain(node) Arrive(log)
     * @param block the block
     */
    public void receiveBlock(Block block) {
        if(true == acceptedBlock.contains(block)){// 再次收到区块
            DEBUGGER_TEXT_FILE.println("Error Why Tell Me TWICE");
            return;
        }
        acceptedBlock.add(block);
        // 合法块
        if (this.consensusAlgo.isReceivedBlockValid(block, this.block)) {
            // 创世块
            if (this.block == null) {
                acceptBlock(block);
                return;
            }
            // 旧区块不要(保护)
            if(this.block.getHeight() >= block.getHeight()) {
                addOrphans(block,this.block);
                return;
            }
            // 收到不同链的长链则丢弃自己的区块，接受新链，
            if (!this.block.IsValidWhereDifferentParent(block)) {
                // If orphan mark orphan
                this.addOrphans(this.block, block);
                acceptBlock(block);
            }
            else{// 同链的新区块接受
                acceptBlock(block);
            }
            return;
        }
    }
    /**
     * 上链并记录传播时间acceptBlock a block.
     * @param block the block
     */
    private void acceptBlock(Block block){
        // Else add to canonical chain
        super.addToChain(block);//上链
        printAddBlock(block);//记录区块
        // arrivePBFTBlock(block, this);//记录区块抵达节点的传播时间
    }

    /**
     * raiseProposal.
     * 含有
     * receivedBlock.add(createdBlock);
     */
    private void raiseProposal(){
        PBFTBlock createdBlock = new PBFTBlock((PBFTBlock) this.block, this, getCurrentTime(), 160L, this.TxnPool);
        if(createdBlock.getHeight()%100 == 0){
            System.out.println("Simulation Height:" + createdBlock.getHeight());
        }
        if(createdBlock instanceof Block){
            NodeConsensus.put((Block)createdBlock, new HashMap<>());
            BlockConsensus.put((Block)createdBlock, 0L);
        }
        // End LeaderEnd = (End)this;
        // TCP End2TCP = ((EndRoutingTable)LeaderEnd.getRoutingTable()).TCPs.get(9);
        // MPTCP End2MPTCP = ((MPTCP)End2TCP);
        // Map<Integer, SPLabel> RPort2SPLabel = End2MPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port);
        // SPLabel TS_SPLabel = RPort2SPLabel.get(TS_LSP_ReceiverPort);
        // SPLabel HBW_SPLabel = RPort2SPLabel.get(HBW_LSP_ReceiverPort);
        // double TS_CWND = End2MPTCP.TheCCA.subflows.get(TS_SPLabel).cwnd;
        // double HBW_CWND = End2MPTCP.TheCCA.subflows.get(HBW_SPLabel).cwnd;
        // updateChart(TS_CWND, HBW_CWND);
        makeFastPath(createdBlock, 1,null);
    }

    /**
     * makeFastPath 进行第X Phase阶段
     * @param dataBlock the dataBlock
     * @param phase the phase number, 1 as pre-prepare, 2 as prepare, 3 as commit
     */
    private void makeFastPath(DataBlock dataBlock, Integer phase, PBFTVoteBlockTask message){
        // Else add to canonical chain
        switch (phase) {
            case 1:
                // 向其他节点发送Pre-Prepare
                if(ENABLE_End_Scheduling)System.out.println("Start Phase:"+phase);
                packetBroadcast(dataBlock, phase, message);
                receivedBlock.add((Block) dataBlock);
                Map<Integer, Integer> tempPhase = new HashMap<>();
                tempPhase.put(2,0);
                tempPhase.put(3,0);
                theVoteCount.put(dataBlock, tempPhase);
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
            RaiseTime = getCurrentTime();
        }else {
            RaiseTime = message.RaiseTime;
        }
        // 寻找全部其他节点
        List<End> endList = new ArrayList<>(getPeers());
        Collections.sort(endList);
        // System.out.println(endList);
        int SendShift = 0;
        long EarliestStartTime = getCurrentTime() + ProcessVoteTradeOff;
        Set<Long> AssignedEndTimeSlot = new HashSet<>();
        Map<Integer, Integer> TimeMap = new TreeMap<>();// 调度时间的键值对 时间对ID 修改调度顺序
        if(MESSAGESCHEDULEDMODE){// 调度模式
            for (End electNode:endList) {
                if(messageScheduled.get(phase).get(this.nodeID).containsKey(electNode.getNodeID())){
                    // System.out.println("phase:" + phase + "this.nodeID:" + this.nodeID + "electNode:"+electNode.getNodeID());
                    int time = messageScheduled.get(phase).get(this.nodeID).get(electNode.getNodeID()).get(this.nodeID);
                    TimeMap.put(electNode.getNodeID(), time);
                }else{
                    System.out.println("Error WithoutScheduled:"+electNode.getNodeID());
                }
            }
        }
        if(MESSAGESCHEDULEDMODE){// 调度模式
            // 将 TreeMap 的 entrySet 转换为 List
            List<Map.Entry<Integer, Integer>> sortedTimeMapEntries = new ArrayList<>(TimeMap.entrySet());
            // 使用 Comparator 按值（时间）升序排序 List
            sortedTimeMapEntries.sort(Comparator.comparingInt(Map.Entry::getValue));
            // 遍历排序后的 List
            for (Map.Entry<Integer, Integer> entry : sortedTimeMapEntries) {
                int ToNodeID = entry.getKey(); // ToNodeID 实际上是 electNodeID
                int time = entry.getValue(); // 这是时间值
                // System.out.println("ElectNodeID: " + ToNodeID + ", Time: " + time);
                long ScheduledTime = RaiseTime + messageScheduled.get(phase).get(this.nodeID).get(ToNodeID).get(this.nodeID);
                if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("From:" + nodeID + " To:"+ToNodeID + " ScheduledTime:"+messageScheduled.get(phase).get(this.nodeID).get(ToNodeID).get(this.nodeID)+" ScheduledTime:"+ScheduledTime);
                if(ScheduledTime < EarliestStartTime){
                    if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("Warn Time-OverTime SendToNode:" + ToNodeID + "\tscheduledTime:" + ScheduledTime + "\tCurrentTime:" + getCurrentTime() + "\tMessage:" + message);
                    AddOverTimeTimes() ;
                    HOPMEASURE_TEXT_FILE.flush();
                    ScheduledTime = EarliestStartTime;
                }
                while(AssignedEndTimeSlot.contains(ScheduledTime + SendShift)){
                    SendShift++;//1微秒的发送处理延迟
                }
                TCP ThePeerTCP = ((EndRoutingTable)this.getRoutingTable()).TCPs.get(ToNodeID);
                SP ThePeerSP = null;
                SPLabel AllocatedSPLabel = null;
                // if(this.getNodeID() == 2){
                //     SPLabel AllocatedSPLabel2 = null;
                // }
                if(PeerMPTCPMode){
                    MPTCP ThePeerMPTCP = ((MPTCP)ThePeerTCP);
                    int Priority;
                    if (EndAvailableTransmissionTime == null || EndAvailableTransmissionTime.isEmpty()) {
                        throw new RuntimeException("EndAvailableTransmissionTime is null or empty");
                    }{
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
                        // if(this.getNodeID() == 1 && ToNodeID == 9){
                        //     System.out.println("Priority:" + Priority);
                        // }
                    }

                    int SendPort = Priority + MPTCP_Start_Port -1;
                    AllocatedSPLabel = ThePeerMPTCP.SPort_RPort2SPLabel.get(SendPort).get(HBW_LSP_ReceiverPort);
                    if(ThePeerMPTCP.SPUnits.get(AllocatedSPLabel) != null){
                        ThePeerSP = ThePeerMPTCP.SPUnits.get(AllocatedSPLabel).clone();
                    }else{
                        AllocatedSPLabel = ThePeerMPTCP.SPort_RPort2SPLabel.get(SendPort).get(Basic_LSP_ReceiverPort);
                    }

                }else {
                    // TODO 现在必须使用MPTCP
                    ThePeerSP = null;
                }
                int Payload;

                if (phase == 1) {
                    Payload = DATA_SIZE_PP;
                } else if (phase == 2) {
                    Payload = DATA_SIZE_P;
                } else if (phase == 3) {
                    Payload = DATA_SIZE_C;
                }else {
                    throw new IllegalArgumentException("phase 非法 phase：" + phase);
                }
                PBFTVoteBlockTask messageTask = new PBFTVoteBlockTask(this, (ElectEnd) NODE_MAP.get(ToNodeID), Payload, ((Block)dataBlock), makeVoteProcessDuration, phase, RaiseTime, ThePeerSP, AllocatedSPLabel);
                AssignedEndTimeSlot.add(ScheduledTime + SendShift);
                messageTask.StartTime = ScheduledTime + SendShift;
                // if(ScheduledTime - getCurrentTime() > 6000){
                //     System.out.println("Warn ScheduledTime - getCurrentTime():"+(ScheduledTime - getCurrentTime()));
                // }
                // System.out.println(" Phase:" + phase + "From:"+ this.nodeID + " To:" + electNode.getNodeID());
                // System.out.println("Send From: " + ThePeerTCP.Sender + " To: " + ThePeerTCP.Receiver  + " SPLabel: " + AllocatedSPLabel);
                sendDataFragment(ThePeerTCP, AllocatedSPLabel, messageTask, ScheduledTime + SendShift);
            }
            if(nodeID==L)System.out.println("Leader BrocastFinished!");
        }
        // if(ENABLE_DEBBUGER_LOG)if(phase==1)DEBUGGER_TEXT_FILE.println("NodeFrom:"+this.nodeID+" NodeTo:"+electNode.getNodeID()+" Phase:"+phase+" Duration:"+getDistance(this,electNode));
    }
    /**
     * countTheVote
     * @param Vote the Vote from peer
     * @param phase the phase number, 1 as pre-prepare, 2 as prepare, 3 as commit
     */
    private void countTheVote(PBFTVoteTask Vote, Integer phase){
        // System.out.println("Node:"+this.nodeID+" Phase:"+phase);
        // System.out.println("theVoteCount:"+this.theVoteCount+" Vote:"+Vote);
        // System.out.println(" Vote.GetBlock():"+Vote.getBlock());
        theVoteCount.get(Vote.getBlock()).put(phase, theVoteCount.get(Vote.getBlock()).get(phase)+1);//记票加一
        if(ENABLE_DEBBUGER_LOG)if(nodeID == 1)DEBUGGER_TEXT_FILE.println("NodeID:"+nodeID+"phase:"+phase+"VoteCount:"+theVoteCount.get(Vote.getBlock()).get(phase));
        if(phase==2){//2
            if(this.nodeID != 1 && theVoteCount.get(Vote.getBlock()).get(phase)==((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2-1)){// 主节点需要2f个
                if(ENABLE_SCHEDULED_PHASE_Debugger)DEBUGGER_TEXT_FILE.println("Simulation TO:"+this.nodeID+"phase2 end Time :" + (getCurrentTime()-Vote.RaiseTime));
                makeFastPath(Vote.getBlock(),phase+1, (PBFTVoteBlockTask)Vote);
            }else if(this.nodeID == 1 && theVoteCount.get(Vote.getBlock()).get(phase)==((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)){
                if(ENABLE_SCHEDULED_PHASE_Debugger)DEBUGGER_TEXT_FILE.println("Simulation TO:"+this.nodeID+"phase2 end Time :" + (getCurrentTime()-Vote.RaiseTime));
                makeFastPath(Vote.getBlock(),phase+1, (PBFTVoteBlockTask)Vote);
            }
            return;
        }
        if(phase==3){//2
            // System.out.println("Consensus NodeID:" + nodeID + " Time:" + getCurrentTime());
            if(theVoteCount.get(Vote.getBlock()).get(phase)==((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)){//theVoteCount足够票数后BlockConsensus计票，BlockConsensus足够后BlockConsensus计时
                receiveBlock((Block)Vote.getBlock());
                // BLOCK_CONSENSUS_TEXT_FILE.println("共识完成 节点"+this.nodeID+"完成时间："+getCurrentTime()%PBFTBLOCKINTERVAL);
                if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("共识完成 节点"+this.nodeID+"完成时间："+getCurrentTime());
                // 节点共识时间(一个节点完成共识的时间)
                NodeConsensus.get((Block)Vote.getBlock()).put(this, getCurrentTime() - Vote.RaiseTime);
                if(ENABLE_SCHEDULED_PHASE_Debugger)DEBUGGER_TEXT_FILE.println("Simulation TO:"+this.nodeID+"phase3 end Time :" + (getCurrentTime()-Vote.RaiseTime));
                if(Block_Consensus_Mode == "BEST_EFFORT"){
                    if(this.nodeID == L){
                        nextBlock();
                    }
                }
                // 区块共识时间(全网区块达成最终一致性的时间)
                // 全局函数 // TODO 待重构
                if(BlockConsensus.get((Block)Vote.getBlock()) < ((int)Math.floor(((NUM_OF_NODES-1)/3.0))+1) -1){// -1是因为后加
                    BlockConsensus.put((Block)Vote.getBlock() , (BlockConsensus.get((Block)Vote.getBlock())+1));// 计数
                }else {
                    if (BlockConsensus.get((Block) Vote.getBlock()) == ((int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) + 1) - 1) {// -1是因为后加。记录
                        // 检查调度是否准确
                        if (ENABLE_SCHEDULED_PHASE_Debugger) {
                            // Experiment the effect of input  and output Queue Delay
                            if (BlockPreTime - (getCurrentTime() - Vote.RaiseTime) > 5 * 1000) {
                                System.out.println("BlockPreTime:" + BlockPreTime + "(getCurrentTime() - LeaderRaiseTime)" + (getCurrentTime() - Vote.RaiseTime));
                                System.out.println("OVERTIME");
                                BlockPreTime = -1;
                                SMR3SchedulingNoQueue.ScheduleMain((int) PBFTBLOCKINTERVAL, false);
                            }
                            if (BlockPreTime - (getCurrentTime() - Vote.RaiseTime) < 0) {
                                System.out.println("BlockPreTime:" + BlockPreTime + "(getCurrentTime() - LeaderRaiseTime)" + (getCurrentTime() - Vote.RaiseTime));
                                BlockPreTime = -1;
                                SMR3SchedulingNoQueue.ScheduleMain((int) PBFTBLOCKINTERVAL, false);
                            }
                        }
                        long ConsensusTime = (getCurrentTime() - Vote.RaiseTime);
                        System.out.println("ConsensusTime:" + ConsensusTime);
                        BlockConsensus.put((Block) Vote.getBlock(), (long) ConsensusTime);
                    }
                }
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
        // // 计算对称差集
        // Set<Integer> symmetricDifference = new HashSet<>(DebugSet1);
        // symmetricDifference.addAll(DebugSet1);      // 先合并A和B
        // Set<Integer> intersection = new HashSet<>(DebugSet2);
        // intersection.retainAll(DebugSet2);          // 找出交集
        // symmetricDifference.removeAll(intersection); // 移除交集，保留差异
        //
        // System.out.println("Difference:" + symmetricDifference);
        if(((End)this).getBlock().getHeight() < END_BLOCK_HEIGHT){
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

            this.raiseProposal();
            this.TxnPool.clear();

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
        ElectEnd from = (ElectEnd) message.getFrom();

        //*处理*//
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            if(message.FragmentNo == message.TotalFragment){
                int ScheduledTime = messageScheduled.get(((PBFTVoteBlockTask) message).getPhase()).get(message.getFrom().getNodeID()).get(message.getTo().getNodeID()).
                        get(this.nodeID);
                if(ScheduledTime < (getCurrentTime() - ((PBFTVoteBlockTask) message).RaiseTime)){
                    HOPMEASURE_TEXT_FILE.println(" Warn Time-OverTime Phase:"+ ((PBFTVoteBlockTask) message).getPhase() + "Node:" + this.nodeID + "Received PBFTVoteBlockTask at" + ScheduledTime + "\tCurrentTime:" + getCurrentTime() + "\tMessage:"+message);
                    AddOverTimeTimes() ;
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
                if(!(receivedBlock.contains(dataBlock))&&((PBFTVoteBlockTask) message).getPhase()==1){// 首次收到区块
                    receivedBlock.add((Block) dataBlock);
                    // DEBUGGER_TEXT_FILE.println("This.ID:"+this.nodeID+" dataBlock:"+dataBlock);
                    Map<Integer, Integer> tempPhase = new HashMap<>();
                    tempPhase.put(2,0);
                    tempPhase.put(3,0);// TODO 第三阶段还未开始时如果收到第三阶段的票，该怎么办？
                    theVoteCount.put(dataBlock, tempPhase);
                    if (this.consensusAlgo.isReceivedBlockValid((Block) dataBlock, this.block)) {// 合法块
                        if(ENABLE_SCHEDULED_PHASE_Debugger)DEBUGGER_TEXT_FILE.println("Simulation TO:"+this.nodeID+"phase1 end Time :" + (getCurrentTime()-((PBFTVoteBlockTask) message).RaiseTime));
                        makeFastPath(((PBFTVoteBlockTask) message).getBlock(),2, (PBFTVoteBlockTask)message);
                    }else{// 应该没有合法块
                        theVoteCount.remove(dataBlock);
                        DEBUGGER_TEXT_FILE.println("ERROR出现非法块" + dataBlock);
                    }
                    // 释放提前收到的投票
                    if(!theVoteBlockTasksWAITingPrimary.isEmpty()){
                        for(PBFTVoteTask messageWAITing:theVoteBlockTasksWAITingPrimary){
                            countTheVote(messageWAITing, messageWAITing.getPhase());
                            // DEBUGGER_TEXT_FILE.println("WARN释放提前收到的投票:" + messageWAITing);
                        }
                        theVoteBlockTasksWAITingPrimary.clear();
                    }
                    return;
                }
                if ((receivedBlock.contains(dataBlock))) {// 合法块
                    //为什么会有多个pre-prepare
                    countTheVote((PBFTVoteTask)message, ((PBFTVoteTask)message).getPhase());
                }else{// 应该没有合法块
                    if(this.consensusAlgo.isReceivedBlockValid((Block) dataBlock, this.block)){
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
        // if(task instanceof LeaderRaisePBFTProposalTask){// 改用nextBlock
        //     LeaderRaiseTime = getCurrentTime();
        //     if(Block_Consensus_Mode == "FIXED_INTERVAL"){
        //         if(LeaderRaiseTime%CYCLE != 0){
        //             System.out.println("CYCLE ERROR");
        //         }
        //     }
        //     // if(LeaderRaiseTime % PBFTBLOCKINTERVAL!= 0 && MESSAGESCHEDULEDMODE){
        //     //     System.out.println("Error LeaderRaiseTime:"+LeaderRaiseTime+" WARN :LeaderRaiseTime exceed");
        //     //     SMR3Scheduling.main((int) PBFTBLOCKINTERVAL);
        //     // }
        //     PBFTBlock createdBlock = new PBFTBlock((PBFTBlock) this.block, this, getCurrentTime(), 160L, this.TxnPool);
        //     if(createdBlock.getHeight()%100 == 0){
        //         System.out.println("Simulation Height:" + createdBlock.getHeight());
        //     }
        //     this.raiseProposal(createdBlock);
        //     this.TxnPool.clear();
        // }
    }

    public static void AddOverTimeTimes(){
        ElectEnd.OverTimeTimes ++ ;
    }

}
