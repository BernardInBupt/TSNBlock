package TSNBlock.node.node;

import TSNBlock.node.routing.AbstractRoutingTable;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.routing.SimplexLinkLabel;
import TSNBlock.node.structure.Block;
import TSNBlock.node.consensus.AbstractConsensusAlgo;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.*;
import TSNBlock.network.protocol.TCP;
import TSNBlock.network.protocol.MPTCP;
import TSNBlock.node.traffic.TransactionTrafficSender;


import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.function.Predicate;

import static TSNBlock.math.RealTimeCwndChart.updateChart;
import static TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue.DetectNodeID;
import static TSNBlock.node.node.ElectEnd.addOverTimeTimes;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.*;
import static TSNBlock.simulator.Simulator.getSimulatedEnds;
import static TSNBlock.simulator.Timer.*;

public abstract class End extends Node {
    /**
     * 应用层消息调度 Phase - FromNodeID - ToNodeID - Node到达哪个节点的时间，From代表起始，To代表结束 - ScheduledTime
     */
    public final static Map<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>>messageScheduled = new HashMap<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>>();
    // 最近可用传输时间。在该时间采用空闲的传输带宽。
    public final Map<Integer, Long> EndAvailableTransmissionTime = new HashMap<Integer, Long>();// Priority
    public final Map<Integer, SimplexLinkLabel> EndSimplexLinkLabel = new HashMap<Integer, SimplexLinkLabel>();// InterfaceNum-SimplexLinkLabel
    public static Set<AbstractMessageTask> SendedMessages = new HashSet<>();
    public final Map<SPLabel,Queue<TCPMessageTask>> SendingQackQueue = new HashMap<>();
	public final Set<AbstractMessageTask> ReceivedTaskSet = new HashSet<>();

    // /**
    //  * 调度指令是否抵达。MESSAGESCHEDULEDMODE = True代表启动调度。
    //  */
    // protected boolean ScheduledFlag ;

    /**
     * The current block.
     */
    protected Block block;
    public Block getBlock() {
        return block;
    }
    /**
     * Adds a new block to the to chain. If node was minting that task instance is abandoned, and
     * the new block arrival is handled.
     *
     * @param newBlock the new block
     */
    public void addToChain(Block newBlock) {
        // TODO if accept block need chain relay
        // Update the current block
        this.block = newBlock;
    }
    /**
     * received blocks known to node.
     * receivedBlock = orphans + OnChain
     */
    protected final Set<Block> receivedBlock = new HashSet<>();

    /**
     * received blocks known to node.
     * receivedBlock = orphans + OnChain
     */
    protected final Set<Block> acceptedBlock = new HashSet<>();

    /**
     * Orphaned blocks receive to the node,while uncle OnChain do not count in
     * orphans = UncleOnChain + uncleCandidate + uncleOutDate
     */
    protected final Set<Block> orphans = new HashSet<>();
    /**
     * Coin that the Node has been rewarded.
     */
    // TODO verify
    protected float balance;

    /**
     * The {@link Transaction} that is sent.
     */
    public final Set<Transaction> TxnSet = new HashSet<>();

    /**
     * The {@link Transaction} that is sent.
     */
    public final Set<Transaction> TxnPool = new HashSet<>();

    /**
     * 已经 commit 的交易集合。
     * TxnSet 表示“已见过”，committedTxnSet 表示“已经被区块最终提交”，用于避免提交后的交易被旧广播重新放回 TxnPool。
     */
    protected final Set<Transaction> committedTxnSet = new HashSet<>();

    /**
     * 当前被 pending block 锁定的交易集合。
     * 被锁交易仍保留在 TxnPool 中，但 selectTransactionsForBlock 会跳过它们，避免重复打包。
     */
    protected final Set<Transaction> lockedTxnPool = new HashSet<>();

    /**
     * 全局 pending proposal 级交易占用集合。
     *
     * HotStuff/ISSHotStuff 的 leader 是轮换的，而且每个节点都维护自己的本地 TxnPool；
     * 仅靠本地 lockedTxnPool 只能阻止“同一个节点自己重复打包”，挡不住“下一个 leader 在还没收到前一个 proposal 时，
     * 又从自己的本地交易池里选到同一笔交易”。
     *
     * 仿真器是单 JVM 事件驱动，因此可以安全地用静态集合表达“全网已有 pending block 占用这笔交易”。
     */
    protected static final Set<Transaction> globallyLockedTxnPool = new HashSet<>();

    /**
     * 已经被任意节点最终提交过的交易集合。
     * 和 committedTxnSet 的区别是：committedTxnSet 是节点本地视角，globallyCommittedTxnSet 是整个仿真的全局视角。
     */
    protected static final Set<Transaction> globallyCommittedTxnSet = new HashSet<>();

    /**
     * blockId -> 该 pending block 锁定的交易。
     * 使用 blockId 而不是 Block 引用做 key，可以让清理逻辑更简单，也避免不同集合里重复持有块对象。
     */
    protected final Map<Integer, Set<Transaction>> blockLockedTransactions = new HashMap<>();

    /**
     * 全局 pending blockId -> 该 proposal 占用的交易。
     * 只要某笔交易已经进入任意 pending proposal，后续所有 leader 的选交易快照都必须把它排除。
     */
    protected static final Map<Integer, Set<Transaction>> globalBlockLockedTransactions = new HashMap<>();

    /**
     * blockId -> 首次锁定时间。
     * 锁超时采用懒清理：下一次选交易、锁新区块或提交区块时顺手释放过期锁。
     */
    protected final Map<Integer, Long> blockLockTimes = new HashMap<>();

    /**
     * 全局 pending blockId -> 首次占用交易的时间。
     * 继续复用与本地锁相同的超时语义，避免某个 proposal 永远不提交时把交易永久占住。
     */
    protected static final Map<Integer, Long> globalBlockLockTimes = new HashMap<>();

    /**
     * transaction -> 锁住它的 pending block ids。
     * 同一交易可能被多个未提交区块引用，只有 owner 全部释放后才真正从 lockedTxnPool 移除。
     */
    protected final Map<Transaction, Set<Integer>> transactionLockOwners = new HashMap<>();

    /**
     * 全局 transaction -> 占用它的 pending block ids。
     * 这里记录的是“proposal 级 claim”，不是节点本地锁。
     */
    protected static final Map<Transaction, Set<Integer>> globalTransactionLockOwners = new HashMap<>();

    public Map<Integer, Map<SPLabel, Integer>> TCPConnection_SO_SNDBUF;
    /**
     * Gets balance.
     *
     * @return the balance
     */
    public float getBalance() { return this.balance; }
    /**
     * The consensus algorithm used by the node.
     */
    protected AbstractConsensusAlgo consensusAlgo;
    /**
     * The current minting task
     */
    protected AbstractMintingTask mintingTask = null;

    public End(int nodeID, int regionID, String routingTableName, int numConnection, String consensusAlgoName) {
        super(nodeID, regionID, routingTableName, numConnection);
        this.balance = 0;
        try {
            super.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    End.class).newInstance(this);
            this.setNumConnection(numConnection);
        } catch (Exception e) {
            e.printStackTrace();
        }
        int arraySize = 1;
        if(nodeID == L){
            arraySize = 2;
        }
        this.SpareInterfaces = IntStream.rangeClosed(1, arraySize)
                .boxed()
                .collect(Collectors.toCollection(LinkedList::new));
        for(int i = 1; i <= arraySize; i++) {
            EndAvailableTransmissionTime.put(i, 0L);
        }


    }
    /**
     * 标识类
     */
    public String identify() {
        return "End";
    }
    /**
     * 重置回起始状态,不改组网络
     */
    public void reset(){
        super.reset();
		this.EndAvailableTransmissionTime.replaceAll((p, v) -> 0L);
        this.balance = 0;
        this.orphans.clear();
        this.acceptedBlock.clear();
		this.receivedBlock.clear();
		this.ReceivedTaskSet.clear();
        this.block = null;
        this.TxnPool.clear();
        this.TxnSet.clear();
        this.committedTxnSet.clear();
        this.lockedTxnPool.clear();
        this.blockLockedTransactions.clear();
        this.blockLockTimes.clear();
        this.transactionLockOwners.clear();
    }

    /**
     * 清空交易去重/占用的全局静态状态。
     * 每轮实验从头开始时必须一并清空，否则新一轮的 leader 会继续继承上一轮 proposal 的全局交易占用。
     */
    public static void clearGlobalTransactionClaimState() {
        globallyLockedTxnPool.clear();
        globallyCommittedTxnSet.clear();
        globalBlockLockedTransactions.clear();
        globalBlockLockTimes.clear();
        globalTransactionLockOwners.clear();
    }
    // 记录分片接收情况
    public final Map<AbstractMessageTask, Set<Integer>>MTUMessage = new HashMap<>();
    /**
     * 按MTU发送数据
     * TODO Delay
     */
    public void sendDataFragment(TCP TheTCP, SPLabel TheSPLabel, AbstractMessageTask messageTask, long ScheduleTime, int SendPort) {
        //Fragment Data
        int originPayload = messageTask.Payload;
        messageTask.FragmentFlag = true;
        messageTask.TotalFragment = (int) Math.ceil((double) messageTask.Payload / MSS);
        long AllocatedTime = ScheduleTime;
        // 如果安排时间不能传输，则修改调度时间

        // TODO Payload改为final
        if(originPayload > MSS){
            originPayload = originPayload - MSS;
            messageTask.Payload = MSS;
        }else{
            messageTask.Payload = originPayload;
            originPayload = 0;
        }
        // 记录发送量
		SendFragmentByOrder(messageTask, TheTCP, TheSPLabel, AllocatedTime, SendPort);
        AbstractMessageTask OriginMessageTask = messageTask.clone();
        for(int i = 2; i <= messageTask.TotalFragment; i++) {
            AbstractMessageTask messageTaskFragment = OriginMessageTask.clone();
            messageTaskFragment.FragmentSource = messageTask;
            messageTaskFragment.FragmentNo = i;
            if(originPayload > MSS){
                originPayload = originPayload - MSS;
                messageTaskFragment.Payload = MSS;
            }else{
                messageTaskFragment.Payload = originPayload;
                originPayload = 0;
            }
			SendFragmentByOrder(messageTaskFragment, TheTCP, TheSPLabel, AllocatedTime, SendPort);
        }
    }
	public void insistQueueSend(TCPMessageTask messageTask,SPLabel InsistSPLabel){
		if(SendingQackQueue.containsKey(InsistSPLabel)){
			SendingQackQueue.get(InsistSPLabel).add(messageTask);
		}else{
			Queue<TCPMessageTask> NewQueue = new LinkedList<>();
			SendingQackQueue.put(InsistSPLabel, NewQueue);
			SendingQackQueue.get(InsistSPLabel).add(messageTask);
		}
	}
	public long OccupyEndAvailableTransmissionTime_Assign(long AllocatedTime, int Priority, AbstractMessageTask messageTask){
		//顺利发送
		if(getCurrentTime() > AllocatedTime){
			AllocatedTime = getCurrentTime();
            if (messageTask instanceof PBFTVoteTask) {
                // PBFT phase 调度测量只对 PBFTVoteTask 有意义，HotStuff 消息不进入这套 phase 表。
                PBFTVoteTask pbftVoteTask = (PBFTVoteTask) messageTask;
                if (pbftVoteTask.getPhase() != 1) {
				    if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("Warn Time-Travel Phase:"+ pbftVoteTask.getPhase() + "Node:" + this.nodeID + "EndSend  PBFTVoteBlockTask at" + AllocatedTime + "\tCurrentTime:" + getCurrentTime() + "\tMessage:"+messageTask);
                }
				if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.flush();
				if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.flush();
			}
		}
		if(EndAvailableTransmissionTime.get(Priority) > AllocatedTime){
            if (messageTask instanceof PBFTVoteTask) {
                PBFTVoteTask pbftVoteTask = (PBFTVoteTask) messageTask;
                if (pbftVoteTask.getPhase() != 1) {
				    if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("Warn Time-OverTime Phase:"+ pbftVoteTask.getPhase() + "Node:" + this.nodeID + "EndSend  PBFTVoteBlockTask at" + AllocatedTime + "\tCurrentTime:" + getCurrentTime() + "\tMessage:"+messageTask);
                }
				if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.flush();
				if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.flush();
			}
			AllocatedTime = EndAvailableTransmissionTime.get(Priority);
		}
		EndAvailableTransmissionTime.put(Priority, AllocatedTime + EndMTUTransmissionDelay);
		return AllocatedTime;
	}
	public long OccupyEndAvailableTransmissionTime(long AllocatedTime, int Priority){
		//顺利发送
		if(getCurrentTime() > AllocatedTime){//要大于当前时间
			AllocatedTime = getCurrentTime();
		}
		if(EndAvailableTransmissionTime.get(Priority) > AllocatedTime){//要大于可用时间
			AllocatedTime = EndAvailableTransmissionTime.get(Priority);
		}
		EndAvailableTransmissionTime.put(Priority, AllocatedTime + EndMTUTransmissionDelay);
		return AllocatedTime;
	}
	public void SendFragmentByOrder(AbstractMessageTask messageTask,TCP TheTCP, SPLabel TheSPLabel, long AllocatedTime, int SendPort){
		int Priority = TheSPLabel.SenderInterface;
		int TransmissionDelay = EndMTUTransmissionDelay;
		if(((MPTCP)TheTCP).SEND_BytesInFlightAdapt(TheSPLabel, messageTask.Payload, (TCPMessageTask) messageTask)){
			// if(((PBFTVoteBlockTask)messageTask).getPhase()==1&&messageTask.FragmentNo==1){
			// 	System.out.println("Before AllocatedTime:"+AllocatedTime);
			// }
			// if(messageTask.to.getNodeID()==29&&((PBFTVoteBlockTask)messageTask).getPhase()==1){
			// 	System.out.println("PAUSE");
			// }
			// if(messageTask.FragmentNo==1) {
			// 	System.out.println("From:" + messageTask.from.getNodeID() + " To:" + messageTask.to.getNodeID() + "Phase:" + ((PBFTVoteBlockTask)messageTask).getPhase() + " Before AllocatedTime:" + AllocatedTime + " CurrentTime:" + getCurrentTime());
			// }
			// if(((PBFTVoteBlockTask)messageTask).getPhase()==1&&messageTask.FragmentNo==1)
			// 	System.out.println("From:"+messageTask.from.getNodeID() + " To:" + messageTask.to.getNodeID() +" Before AllocatedTime:"+AllocatedTime);
			AllocatedTime = OccupyEndAvailableTransmissionTime_Assign(AllocatedTime, Priority, messageTask);
			// if(messageTask.FragmentNo==1){
			// 	System.out.println("After AllocatedTime:"+AllocatedTime);
			// }

			// if(messageTask.FragmentNo==1)
			// 	System.out.println("After AllocatedTime:"+AllocatedTime);
			sendTCPMessageTask((TCPMessageTask) messageTask, TransmissionDelay, AllocatedTime, true);
		}else{
			if(ENABLE_CRWND_LOG && this.getNodeID() == L && messageTask.getTo().getNodeID() == DetectNodeID){
				End LeaderEnd = (End)this;
				TCP End2TCP = ((EndRoutingTable)LeaderEnd.getRoutingTable()).TCPs.get(DetectNodeID);
				MPTCP End2MPTCP = ((MPTCP)End2TCP);
				Map<Integer, SPLabel> RPort2SPLabel1 = End2MPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port);
				Map<Integer, SPLabel> RPort2SPLabel2 = End2MPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port + 1);
				SPLabel BE_SPLabel = RPort2SPLabel1.get(Basic_LSP_ReceiverPort);
				SPLabel TS_SPLabel = RPort2SPLabel1.get(TS_LSP_ReceiverPort);
				SPLabel HBW_SPLabel = RPort2SPLabel1.get(HBW_LSP_ReceiverPort);
				double TS_CWND = End2MPTCP.TheCCA.subflows.get(TS_SPLabel).cwnd;
				double HBW_CWND = End2MPTCP.TheCCA.subflows.get(HBW_SPLabel).cwnd;
				double TS_RWND = End2MPTCP.MPTCP_BytesInFlight.get(TS_SPLabel);
				double HBW_RWND = End2MPTCP.MPTCP_BytesInFlight.get(HBW_SPLabel);
				System.out.println("HBW CWND:" + HBW_CWND + " TS_CWND:" + TS_CWND );
				System.out.println("HBW RWND:" + HBW_RWND + " TS_RWND:" + TS_RWND );
				System.out.println("ReChange" );
			}

			SPLabel AllocatedSPLabel = ((MPTCP) TheTCP).SPort_RPort2SPLabel.get(SendPort).get(HBW_LSP_ReceiverPort);
			if(((MPTCP) TheTCP).SPUnits.get(AllocatedSPLabel) != null){//再走HBW
				((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
				messageTask.MessageSP = ((MPTCP) TheTCP).SPUnits.get(AllocatedSPLabel).clone();
				if(((MPTCP)TheTCP).SEND_BytesInFlightAdapt(AllocatedSPLabel, messageTask.Payload, (TCPMessageTask) messageTask)){
					AllocatedTime = OccupyEndAvailableTransmissionTime_Assign(AllocatedTime, Priority, messageTask);
					sendTCPMessageTask((TCPMessageTask) messageTask, TransmissionDelay, AllocatedTime, true);
				}else{
					//最后走Basic
					AllocatedSPLabel = ((MPTCP) TheTCP).SPort_RPort2SPLabel.get(SendPort).get(Basic_LSP_ReceiverPort);
					((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
					messageTask.MessageSP = null;
					if(((MPTCP)TheTCP).SEND_BytesInFlightAdapt(AllocatedSPLabel, messageTask.Payload, (TCPMessageTask) messageTask)) {
						AllocatedTime = OccupyEndAvailableTransmissionTime_Assign(AllocatedTime, Priority, messageTask);
						sendTCPMessageTask((TCPMessageTask) messageTask, TransmissionDelay, AllocatedTime, true);
					}else{
						AllocatedSPLabel = ((MPTCP) TheTCP).SPort_RPort2SPLabel.get(SendPort).get(TS_LSP_ReceiverPort);
						((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
						messageTask.MessageSP = ((MPTCP) TheTCP).SPUnits.get(AllocatedSPLabel).clone();
						insistQueueSend((TCPMessageTask) messageTask, AllocatedSPLabel);
					}
				}
			}else{
				//最后走Basic
				AllocatedSPLabel = ((MPTCP) TheTCP).SPort_RPort2SPLabel.get(SendPort).get(Basic_LSP_ReceiverPort);
				((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
				messageTask.MessageSP = null;
				if(((MPTCP)TheTCP).SEND_BytesInFlightAdapt(AllocatedSPLabel, messageTask.Payload, (TCPMessageTask) messageTask)) {
					AllocatedTime = OccupyEndAvailableTransmissionTime_Assign(AllocatedTime, Priority, messageTask);
					sendTCPMessageTask((TCPMessageTask) messageTask, TransmissionDelay, AllocatedTime, true);
				}else{
					AllocatedSPLabel = ((MPTCP) TheTCP).SPort_RPort2SPLabel.get(SendPort).get(TS_LSP_ReceiverPort);
					if(((MPTCP) TheTCP).SPUnits.get(AllocatedSPLabel) != null) {//有TS
						((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
						messageTask.MessageSP = ((MPTCP) TheTCP).SPUnits.get(AllocatedSPLabel).clone();
					}else{
						AllocatedSPLabel = ((MPTCP) TheTCP).SPort_RPort2SPLabel.get(SendPort).get(Basic_LSP_ReceiverPort);
						((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
						messageTask.MessageSP = null;
					}

					insistQueueSend((TCPMessageTask) messageTask, AllocatedSPLabel);
				}
			}
		}
		// if(((PBFTVoteBlockTask)messageTask).FragmentNo == 1){
		// 	System.out.println("Time:"+AllocatedTime);
		// }
	}
    // 发送TCP消息
    public void sendTCPMessageTask(TCPMessageTask messageTask, int TransmissionDelay, long AllocatedTime, boolean RTOFlag){
		if(ENABLE_CRWND_LOG && this.getNodeID() == L && messageTask.getTo().getNodeID() == DetectNodeID){
			End LeaderEnd = (End)this;
			TCP End2TCP = ((EndRoutingTable)LeaderEnd.getRoutingTable()).TCPs.get(DetectNodeID);
			MPTCP End2MPTCP = ((MPTCP)End2TCP);
			Map<Integer, SPLabel> RPort2SPLabel1 = End2MPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port);
			Map<Integer, SPLabel> RPort2SPLabel2 = End2MPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port + 1);
			SPLabel BE_SPLabel = RPort2SPLabel1.get(Basic_LSP_ReceiverPort);
			SPLabel TS_SPLabel = RPort2SPLabel1.get(TS_LSP_ReceiverPort);
			SPLabel HBW_SPLabel = RPort2SPLabel1.get(HBW_LSP_ReceiverPort);
			double TS_CWND = End2MPTCP.TheCCA.subflows.get(TS_SPLabel).cwnd;
			double HBW_CWND = End2MPTCP.TheCCA.subflows.get(HBW_SPLabel).cwnd;
			double TS_RWND = End2MPTCP.MPTCP_BytesInFlight.get(TS_SPLabel);
			double HBW_RWND = End2MPTCP.MPTCP_BytesInFlight.get(HBW_SPLabel);
			System.out.println("HBW CWND:" + HBW_CWND + " TS_CWND:" + TS_CWND );
			System.out.println("HBW RWND:" + HBW_RWND + " TS_RWND:" + TS_RWND );
			updateChart(TS_CWND, HBW_CWND, TS_RWND, HBW_RWND);
		}
        messageTask.EndSendMessage(AllocatedTime, TransmissionDelay, RTOFlag);
        if(ENABLE_HOP_MEASURE && messageTask instanceof PBFTVoteTask){
            // 这里仍是 PBFT 专用 hop measure，HotStuff 的 view 消息只走通用传输流程。
            PBFTVoteTask pbftVoteTask = (PBFTVoteTask) messageTask;
            int ScheduledTime = messageScheduled.get(pbftVoteTask.getPhase()).get(messageTask.getFrom().getNodeID()).get(messageTask.getTo().getNodeID()).
                    get(this.nodeID);
            if(ScheduledTime < (getCurrentTime() - pbftVoteTask.RaiseTime) &&  messageTask.FragmentNo == 1){
                if(pbftVoteTask.getPhase()!=1){
                    HOPMEASURE_TEXT_FILE.println("Warn Time-OverTime Phase:"+ pbftVoteTask.getPhase() + "Node:" + this.nodeID + "EndSend  PBFTVoteBlockTask at" + ScheduledTime + "\tCurrentTime:" + getCurrentTime() + "\tMessage:"+messageTask);
                    addOverTimeTimes();
                    DEBUGGER_TEXT_FILE.flush();
                    HOPMEASURE_TEXT_FILE.flush();
                }
            }else{
                HOPMEASURE_TEXT_FILE.println("EndSend Phase:"+ pbftVoteTask.getPhase()+ " Message:" +messageTask + "EndSend  PBFTVoteBlockTask at" + ScheduledTime + "Send StartTime Is" + messageTask.StartTime + " No:" + messageTask.FragmentNo);
            }
        }
        if(!SendedMessages.contains(messageTask)){
            boolean SendedMessageDebug = false;
			if(SendedMessageDebug)SendedMessages.add(messageTask);
        }else{
            System.out.println("Sended Messages already added");
        }
    }
    /**
     * 按MTU接收数据
     * TODO Delay
     */
    public void receiveDataFragment(AbstractMessageTask messageTask) {
        if(DeBug_SET){
            if(messageTask instanceof PBFTVoteBlockTask && messageTask.from.getNodeID()==1 && ((PBFTVoteBlockTask)messageTask).getPhase() == 1){
                DebugSetMap.get(5).get(messageTask.to.getNodeID()).add(messageTask.FragmentNo);
            }
        }
        if(ENABLE_HOP_MEASURE)
            if(messageTask instanceof PBFTVoteBlockTask)
                HOPMEASURE_TEXT_FILE.println("End Received Phase:"+ ((PBFTVoteBlockTask) messageTask).getPhase()+ " Message:" +messageTask + "Received CurrentTime Is" + getCurrentTime() + " No:" + messageTask.FragmentNo);
        //*TCP回传*//
        if(messageTask instanceof TCPMessageTask){
            ACKMessageTask ackMessageTask = new ACKMessageTask(messageTask.to, messageTask.from, (TCPMessageTask)messageTask);
            // System.out.println("Send ACKMessageTask: " + ackMessageTask.hashCode() + "ToACK：" + messageTask.hashCode());
            ackMessageTask.EndSendMessage(getCurrentTime(), 0);
            // System.out.println("The_RTO_Scheduled Remove: " + messageTask.from.getNodeID()
            //         + " TO:"+messageTask.getTo().getNodeID()+ " NO:"+messageTask.FragmentNo);
            // if(messageTask.from.getNodeID()==1&& messageTask.to.getNodeID()==9){
            //     System.out.println("ACK CurrentTime:"+getCurrentTime()+" TCPMTU_NO:"+messageTask.FragmentNo);
            //     // System.out.println("CurrentTime:"+getCurrentTime()+" TCPStart:"+TheMessageToACK.StartTime+" ACKStart:"+messageTask.StartTime
            //     //         + " From:" + TheMessageToACK.from.getNodeID() + " To:" + TheMessageToACK.to.getNodeID());
            // }
            removeTask(((TCPMessageTask) messageTask).The_RTO_Scheduled);
        }
        if(messageTask instanceof ACKMessageTask){
            TCPMessageTask TheMessageToACK = ((ACKMessageTask)messageTask).TheMessageToACK;
            // if(TheMessageToACK.from.getNodeID()==1&& TheMessageToACK.to.getNodeID()==9){
            //     System.out.println("RECV ACK CurrentTime:"+getCurrentTime()+" TCPMTU_NO:"+TheMessageToACK.FragmentNo);
            //     // System.out.println("CurrentTime:"+getCurrentTime()+" TCPStart:"+TheMessageToACK.StartTime+" ACKStart:"+messageTask.StartTime
            //     //         + " From:" + TheMessageToACK.from.getNodeID() + " To:" + TheMessageToACK.to.getNodeID());
            // }

            MPTCP TheTCPToACK = (MPTCP) TheMessageToACK.connection;
            // System.out.println("Recv ACKMessageTask: " + messageTask.hashCode() + "ToACK：" + TheMessageToACK.hashCode());
            // 窗口调整
            // Congestion Window 拥塞窗口 Send Window
            if(TheMessageToACK.AllocatedSPLabel == null){
                throw new IllegalArgumentException("AllocatedSPLabel is null");
            }
            SPLabel AllocatedSPLabel = TheMessageToACK.AllocatedSPLabel;
            int MeasureRRT = (int) (getCurrentTime() - TheMessageToACK.StartTime);
            // if(TheMessageToACK.getFrom().getNodeID() == 1 && TheMessageToACK.getTo().getNodeID() == 9){
            //     // if(getCurrentTime() > 100000){
            //     //     System.out.println("PAUSE");
            //     // }
            //     if(TheMessageToACK.AllocatedSPLabel.SenderInterface == 2){
            //         TheTCPToACK.TheCCA.onAckEvent(TheMessageToACK.AllocatedSPLabel, MeasureRRT);
            //     }else {
            //         TheTCPToACK.TheCCA.onAckEvent(TheMessageToACK.AllocatedSPLabel, MeasureRRT);
            //     }
            // }else{
            //     TheTCPToACK.TheCCA.onAckEvent(TheMessageToACK.AllocatedSPLabel, MeasureRRT);
            // }
            if(this.getNodeID() == L && TheMessageToACK.getTo().getNodeID() == DetectNodeID && AllocatedSPLabel.RecieverPort == TS_LSP_ReceiverPort){
                TheTCPToACK.TheCCA.onAckEvent(TheMessageToACK.AllocatedSPLabel, MeasureRRT,true);
            }else{
                TheTCPToACK.TheCCA.onAckEvent(TheMessageToACK.AllocatedSPLabel, MeasureRRT,false);
            }
            // BytesInFlight
            // System.out.println("Recv From: " + TheTCPToACK.Sender + " To: " + TheTCPToACK.Receiver + " SPLabel: " + AllocatedSPLabel  +" No:" + TheMessageToACK.FragmentNo + " Phase:" + ((PBFTVoteBlockTask)TheMessageToACK).getPhase());


            TheTCPToACK.ACK_BytesInFlightAdapt(AllocatedSPLabel, TheMessageToACK.Payload, TheMessageToACK);
            if(SendingQackQueue.containsKey(AllocatedSPLabel)&&!SendingQackQueue.get(AllocatedSPLabel).isEmpty()){
                TCPMessageTask TheMessageToSend = SendingQackQueue.get(AllocatedSPLabel).peek();
                MPTCP TheTCP = (MPTCP)TheMessageToSend.connection;
                if(TheTCP.SEND_BytesInFlightAdapt(AllocatedSPLabel, TheMessageToSend.Payload, TheMessageToSend)){
                    //顺利发送
					int Priority = AllocatedSPLabel.SenderInterface;//终端发送端口优先级
					long AllocatedTime = OccupyEndAvailableTransmissionTime(getCurrentTime(), Priority);// 先占有再发送
                    sendTCPMessageTask(TheMessageToSend, EndMTUTransmissionDelay, AllocatedTime, true);
					SendingQackQueue.get(AllocatedSPLabel).remove(TheMessageToSend);
                }else{
                    //CWND不足推迟发送
                    //PASS
                }
            }
            // ACK_BUFWindowControl(TheTCPToACK, TheMessageToACK.AllocatedSPLabel);

            if(ENABLE_CRWND_LOG && this.getNodeID() == L && TheMessageToACK.getTo().getNodeID() == DetectNodeID){
				End LeaderEnd = (End)this;
				TCP End2TCP = ((EndRoutingTable)LeaderEnd.getRoutingTable()).TCPs.get(DetectNodeID);
				MPTCP End2MPTCP = ((MPTCP)End2TCP);
				Map<Integer, SPLabel> RPort2SPLabel1 = End2MPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port);
				Map<Integer, SPLabel> RPort2SPLabel2 = End2MPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port + 1);
				SPLabel BE_SPLabel = RPort2SPLabel1.get(Basic_LSP_ReceiverPort);
				SPLabel TS_SPLabel = RPort2SPLabel1.get(TS_LSP_ReceiverPort);
				SPLabel HBW_SPLabel = RPort2SPLabel1.get(HBW_LSP_ReceiverPort);
				double TS_CWND = End2MPTCP.TheCCA.subflows.get(TS_SPLabel).cwnd;
				double HBW_CWND = End2MPTCP.TheCCA.subflows.get(HBW_SPLabel).cwnd;
				double TS_RWND = End2MPTCP.MPTCP_BytesInFlight.get(TS_SPLabel);
				double HBW_RWND = End2MPTCP.MPTCP_BytesInFlight.get(HBW_SPLabel);
				System.out.println("HBW CWND:" + HBW_CWND + " TS_CWND:" + TS_CWND );
				System.out.println("HBW RWND:" + HBW_RWND + " TS_RWND:" + TS_RWND );
            }
            // SO_SNDBUF 拥塞
            // TODO 拥塞控制
        }
		if(!ReceivedTaskSet.contains(messageTask.FragmentSource)){
			if(!MTUMessage.containsKey(messageTask.FragmentSource)) {
				MTUMessage.put(messageTask.FragmentSource, new HashSet<>());
			}
			MTUMessage.get(messageTask.FragmentSource).add(messageTask.FragmentNo);
			if(MTUMessage.get(messageTask.FragmentSource).size()==messageTask.TotalFragment){
				MTUMessage.remove(messageTask.FragmentSource);
                if (messageTask.FragmentSource instanceof TransactionBroadcastTask) {
                    // 交易广播是区块链业务层消息，但不是 PBFT/HotStuff 共识消息，统一在 End 层入池去重。
                    receiveTransaction(((TransactionBroadcastTask) messageTask.FragmentSource).getTransaction());
                } else {
				    this.receiveMessage(messageTask.FragmentSource);
                }
				ReceivedTaskSet.add(messageTask.FragmentSource);
			}
		}
        //TODO 接收加入传输时延EndMTUTransmissionDelay
    }

    protected boolean hasPackableTransactionForBlock() {
        // BEST_EFFORT 的出块 gate 与真正打包使用同一套过滤条件：已提交和被 pending block 锁定的交易都不可选。
        return !packableTransactionsSnapshot().isEmpty();
    }

    protected int countPackableTransactionsForBlock() {
        // BEST_EFFORT_WAIT 使用该数量判断是否达到 X 笔普通交易阈值。
        return packableTransactionsSnapshot().size();
    }

    /**
     * 带自定义过滤条件的可打包交易计数。
     * ISS-HotStuff 会在这里叠加“本 segment 当前拥有的 bucket”“本 epoch 尚未被其它 segment 提过”等约束，
     * 但底层仍复用 End 层统一的已提交/已锁定过滤规则，避免再复制一套交易池判断。
     */
    protected int countPackableTransactionsForBlock(Predicate<Transaction> predicate) {
        return packableTransactionsSnapshot(predicate).size();
    }

    protected boolean hasPackableTimeSensitiveTransactionForBlock() {
        // TimeSensitive 交易只有在未提交、未锁定时才允许触发立即出块，避免 pending block 中的交易重复触发。
        return packableTransactionsSnapshot().stream().anyMatch(Transaction::isTimeSensitive);
    }

    /**
     * 带自定义过滤条件的 TimeSensitive 检查。
     * ISS-HotStuff 用它把 BEST_EFFORT_WAIT 的“立即触发”范围限制在当前 segment 自己负责的 bucket 内。
     */
    protected boolean hasPackableTimeSensitiveTransactionForBlock(Predicate<Transaction> predicate) {
        return packableTransactionsSnapshot(predicate).stream().anyMatch(Transaction::isTimeSensitive);
    }

    protected Set<Transaction> selectTransactionsForBlock() {
        List<Transaction> selectableTransactions = packableTransactionsSnapshot().stream()
                .sorted(Comparator.comparingInt(Transaction::getId))
                .limit(MAX_TRANSACTIONS_PER_BLOCK)
                .collect(Collectors.toList());
        // LinkedHashSet 保留按交易 id 选择的稳定顺序，方便后续调试和复现实验。
        return new LinkedHashSet<>(selectableTransactions);
    }

    /**
     * 带外部过滤条件的统一打包入口。
     * 普通 HotStuff/PBFT 默认不过滤；ISS-HotStuff 会在 predicate 里追加 bucket ownership 与 epoch 去重规则。
     */
    protected Set<Transaction> selectTransactionsForBlock(Predicate<Transaction> predicate) {
        List<Transaction> selectableTransactions = packableTransactionsSnapshot(predicate).stream()
                .sorted(Comparator.comparingInt(Transaction::getId))
                .limit(MAX_TRANSACTIONS_PER_BLOCK)
                .collect(Collectors.toList());
        return new LinkedHashSet<>(selectableTransactions);
    }

    protected List<Transaction> packableTransactionsSnapshot() {
        return packableTransactionsSnapshot(transaction -> true);
    }

    /**
     * 统一返回“当前可打包交易快照”。
     * 这里先做本地已提交/全局已提交/本地锁/全局锁的基础过滤，再交给上层 predicate 做协议特定的筛选。
     * 这样 ISS 的 rotating bucketization 不需要绕开现有全局锁与提交清理逻辑。
     */
    protected List<Transaction> packableTransactionsSnapshot(Predicate<Transaction> predicate) {
        releaseExpiredTransactionLocks();
        releaseExpiredGlobalTransactionLocks();
        // committedTxnSet 中的交易即使因为旧消息残留在 TxnPool，也不能再被新区块打包。
        TxnPool.removeAll(committedTxnSet);
        // 全局已提交集合进一步兜底：即使本节点还没来得及把某个已提交交易加入 committedTxnSet，也不能再次打包。
        TxnPool.removeAll(globallyCommittedTxnSet);
        return TxnPool.stream()
                .filter(transaction -> !lockedTxnPool.contains(transaction))
                .filter(transaction -> !globallyLockedTxnPool.contains(transaction))
                .filter(predicate)
                .collect(Collectors.toList());
    }

    protected int proposalPayloadSize(Block block) {
        if (block == null) {
            return DATA_SIZE_PP;
        }
        return Math.toIntExact(block.getSize());
    }

    protected void lockTransactionsForProposalChain(Block block) {
        releaseExpiredTransactionLocks();
        releaseExpiredGlobalTransactionLocks();
        Block current = block;
        // HotStuff/ISSHotStuff proposal 可能携带父链，父链里的未提交块也应锁住交易，避免本节点重复打包。
        while (current != null && !acceptedBlock.contains(current)) {
            lockTransactionsForBlockWithoutTimeoutCleanup(current);
            current = current.getParent();
        }
    }

    protected void lockTransactionsForBlock(Block block) {
        releaseExpiredTransactionLocks();
        releaseExpiredGlobalTransactionLocks();
        lockTransactionsForBlockWithoutTimeoutCleanup(block);
    }

    private void lockTransactionsForBlockWithoutTimeoutCleanup(Block block) {
        if (block == null || block.getTransactions().isEmpty()) {
            return;
        }
        int blockId = block.getId();
        Set<Transaction> lockedForBlock = blockLockedTransactions.computeIfAbsent(blockId, ignored -> new HashSet<>());
        for (Transaction transaction : block.getTransactions()) {
            if (transaction == null || committedTxnSet.contains(transaction)) {
                continue;
            }
            // 先记录交易，再锁定；这样先收到区块、后收到交易广播时不会把同一交易重复加入池子。
            TxnSet.add(transaction);
            TxnPool.add(transaction);
            lockedForBlock.add(transaction);
            transactionLockOwners.computeIfAbsent(transaction, ignored -> new HashSet<>()).add(blockId);
            lockedTxnPool.add(transaction);
        }
        if (lockedForBlock.isEmpty()) {
            blockLockedTransactions.remove(blockId);
        } else {
            blockLockTimes.putIfAbsent(blockId, getCurrentTime());
        }
        claimTransactionsGloballyForBlockWithoutTimeoutCleanup(block);
    }

    private void claimTransactionsGloballyForBlockWithoutTimeoutCleanup(Block block) {
        if (block == null || block.getTransactions().isEmpty()) {
            return;
        }
        int blockId = block.getId();
        Set<Transaction> lockedForBlock = globalBlockLockedTransactions.computeIfAbsent(blockId, ignored -> new HashSet<>());
        for (Transaction transaction : block.getTransactions()) {
            if (transaction == null || globallyCommittedTxnSet.contains(transaction)) {
                continue;
            }
            lockedForBlock.add(transaction);
            globalTransactionLockOwners.computeIfAbsent(transaction, ignored -> new HashSet<>()).add(blockId);
            globallyLockedTxnPool.add(transaction);
        }
        if (lockedForBlock.isEmpty()) {
            globalBlockLockedTransactions.remove(blockId);
        } else {
            // leader 首次创建 proposal 时会最先写入；副本后续再看到同一个 blockId 只会命中 putIfAbsent，不会把开始时间往后推。
            globalBlockLockTimes.putIfAbsent(blockId, getCurrentTime());
        }
    }

    protected void commitTransactionsForBlock(Block block) {
        releaseExpiredTransactionLocks();
        releaseExpiredGlobalTransactionLocks();
        if (block == null || block.getTransactions().isEmpty()) {
            return;
        }
        for (Transaction transaction : block.getTransactions()) {
            if (transaction == null) {
                continue;
            }
            // TxnSet 保留“已见”语义；TxnPool/锁结构清理，表示该交易已经被最终提交，不能再次打包。
            committedTxnSet.add(transaction);
            globallyCommittedTxnSet.add(transaction);
            TxnSet.add(transaction);
            TxnPool.remove(transaction);
            lockedTxnPool.remove(transaction);
            Set<Integer> ownerBlockIds = transactionLockOwners.remove(transaction);
            if (ownerBlockIds == null) {
                continue;
            }
            for (Integer ownerBlockId : new HashSet<>(ownerBlockIds)) {
                Set<Transaction> ownerTransactions = blockLockedTransactions.get(ownerBlockId);
                if (ownerTransactions == null) {
                    continue;
                }
                ownerTransactions.remove(transaction);
                if (ownerTransactions.isEmpty()) {
                    blockLockedTransactions.remove(ownerBlockId);
                    blockLockTimes.remove(ownerBlockId);
                }
            }
            Set<Integer> globalOwnerBlockIds = globalTransactionLockOwners.remove(transaction);
            if (globalOwnerBlockIds == null) {
                continue;
            }
            globallyLockedTxnPool.remove(transaction);
            for (Integer ownerBlockId : new HashSet<>(globalOwnerBlockIds)) {
                Set<Transaction> ownerTransactions = globalBlockLockedTransactions.get(ownerBlockId);
                if (ownerTransactions == null) {
                    continue;
                }
                ownerTransactions.remove(transaction);
                if (ownerTransactions.isEmpty()) {
                    globalBlockLockedTransactions.remove(ownerBlockId);
                    globalBlockLockTimes.remove(ownerBlockId);
                }
            }
        }
        blockLockedTransactions.remove(block.getId());
        blockLockTimes.remove(block.getId());
        globalBlockLockedTransactions.remove(block.getId());
        globalBlockLockTimes.remove(block.getId());
    }

    protected void releaseExpiredTransactionLocks() {
        if (blockLockTimes.isEmpty()) {
            return;
        }
        long currentTime = getCurrentTime();
        List<Integer> expiredBlockIds = blockLockTimes.entrySet().stream()
                .filter(entry -> currentTime - entry.getValue() >= TRANSACTION_LOCK_TIMEOUT)
                .map(Map.Entry::getKey)
                .collect(Collectors.toList());
        for (Integer expiredBlockId : expiredBlockIds) {
            unlockTransactionsForBlockId(expiredBlockId);
        }
    }

    protected void releaseExpiredGlobalTransactionLocks() {
        // 全局 proposal claim 不能沿用本地 3s 锁超时直接释放。
        //
        // 原因是 HotStuff 轮换 leader 的 block finality 往往就落在 3~5s 左右；
        // 如果全局 claim 先于真正 commit 被超时释放，下一个 leader 还没收到最终提交，
        // 就会重新从自己的本地 TxnPool 把同一笔交易选出来，形成重复打包。
        //
        // 因此全局 claim 只在两种情况下释放：
        // 1. 交易被任意已提交区块最终确认；
        // 2. 整轮实验 reset，统一清空静态状态。
        //
        // 这里保留 globalBlockLockTimes 元数据，便于后续若要做“显式丢块/回滚后再释放”的更细逻辑时继续扩展。
    }

    private void unlockTransactionsForBlockId(Integer blockId) {
        if (blockId == null) {
            return;
        }
        Set<Transaction> transactions = blockLockedTransactions.remove(blockId);
        blockLockTimes.remove(blockId);
        if (transactions == null || transactions.isEmpty()) {
            return;
        }
        for (Transaction transaction : transactions) {
            Set<Integer> owners = transactionLockOwners.get(transaction);
            if (owners == null) {
                continue;
            }
            owners.remove(blockId);
            // 只有最后一个 pending owner 也释放后，交易才重新变成可选打包交易。
            if (owners.isEmpty()) {
                transactionLockOwners.remove(transaction);
                lockedTxnPool.remove(transaction);
            }
        }
    }

    private void unlockTransactionsGloballyForBlockId(Integer blockId) {
        if (blockId == null) {
            return;
        }
        Set<Transaction> transactions = globalBlockLockedTransactions.remove(blockId);
        globalBlockLockTimes.remove(blockId);
        if (transactions == null || transactions.isEmpty()) {
            return;
        }
        for (Transaction transaction : transactions) {
            Set<Integer> owners = globalTransactionLockOwners.get(transaction);
            if (owners == null) {
                continue;
            }
            owners.remove(blockId);
            if (owners.isEmpty()) {
                globalTransactionLockOwners.remove(transaction);
                globallyLockedTxnPool.remove(transaction);
            }
        }
    }

    public boolean receiveTransaction(Transaction transaction) {
        if (transaction == null) {
            return false;
        }
        if (committedTxnSet.contains(transaction)) {
            TxnSet.add(transaction);
            return false;
        }
        // TxnSet 是“已见交易”集合，TxnPool 是等待后续区块打包的交易池；重复交易只记录一次。
        if (!TxnSet.add(transaction)) {
            return false;
        }
        TxnPool.add(transaction);
        // 交易流默认开启后，BEST_EFFORT/BEST_EFFORT_WAIT leader 可能正等待交易；用 hook 唤醒共识层而不是让 End 了解具体协议。
        onTransactionAccepted(transaction);
        return true;
    }

    protected void onTransactionAccepted(Transaction transaction) {
        // 普通 End 不参与共识出块；ElectEnd 会覆盖这个 hook 来唤醒交易驱动出块的 leader。
    }

    public void broadcastTransaction(Transaction transaction) {
        if (transaction == null) {
            return;
        }
        // 交易只广播给区块链节点列表，不发给 OuterEnd，避免外部逻辑节点参与区块链业务。
        for (End peer : getSimulatedEnds()) {
            if (peer.getNodeID() == this.getNodeID()) {
                continue;
            }
            TransactionTrafficSender.send(this, peer, transaction);
        }
    }

    /**
     * 收到ACK后应用层调整的BUF窗口
     */
    public void ACK_BUFWindowControl(TCP ScheduleTCP ,SPLabel ScheduleSPLabel){
        // this.SO_SNDBUF = this.SO_SNDBUF;
    }
    /**
     * addBalance.
     */
    public void addBalance(float coin) {
        if(coin>0) {
            this.balance += coin;
        }
    }
    /**
     * Gets the consensus algorithm.
     *
     * @return the consensus algorithm. See {@link AbstractConsensusAlgo}
     */
    @SuppressWarnings("unused")
    public AbstractConsensusAlgo getConsensusAlgo() {
        return this.consensusAlgo;
    }
    public void buildContact(End node) {
        ((EndRoutingTable)this.routingTable).addPeer((End)node);
        ((EndRoutingTable)node.routingTable).addPeer((End)this);
    }
    /**
     * Gets the nodes neighbors.
     *
     * @return the neighbors
     */
    public Set<End> getPeers() {
        return this.routingTable.getPeers();
    }
    /**
     * Generates a new minting task and registers it
     */
    public void minting() {
        AbstractMintingTask task = this.consensusAlgo.minting();
        this.mintingTask = task;
        if (task != null) {
            putTask(task);
        }
    }
    /**
     * Logs the provided block to the logfile.
     *
     * @param newBlock the block to be logged
     */
    protected void printAddBlock(Block newBlock) {
        if(!PRINTADDBLOCK)
            return;
        OUT_JSON_FILE.print("{");
        OUT_JSON_FILE.print("\"kind\":\"add-block\",");
        OUT_JSON_FILE.print("\"content\":{");
        OUT_JSON_FILE.print("\"timestamp\":" + getCurrentTime() + ",");
        OUT_JSON_FILE.print("\"node-id\":" + this.getNodeID() + ",");
        OUT_JSON_FILE.print("\"block-id\":" + newBlock.getId());
        OUT_JSON_FILE.print("}");
        OUT_JSON_FILE.print("},");
        OUT_JSON_FILE.flush();
    }
    /**
     * Add orphans.
     *
     * @param orphanBlock the orphan block  作为孤块
     * @param validBlock  the valid block   作为合法块
     */
    //TODO check this out later
    public void addOrphans(Block orphanBlock, Block validBlock) {
        if (orphanBlock != validBlock) {
            // TODO Abandon Design
            // receiveOrphanCount += 1;

            this.orphans.add(orphanBlock);
            this.orphans.remove(validBlock);
            if (validBlock == null || orphanBlock.getHeight() > validBlock.getHeight()) {//
                this.addOrphans(orphanBlock.getParent(), validBlock); // 发现分叉
            } else if (orphanBlock.getHeight() == validBlock.getHeight()) {
                this.addOrphans(orphanBlock.getParent(), validBlock.getParent()); // 发现竞争分叉
            } else {//合法链更长 开始承认合法链
                this.addOrphans(orphanBlock, validBlock.getParent());
            }
        }
    }
    /**
     * Do Schedule.
     *
     * @param task the message
     */
    public void doSchedule(AbstractScheduledTask task) {
        if(task instanceof Scheduled_End_RTT_ReTrans_Detect){
            TCPMessageTask TheTCPMessage = ((Scheduled_End_RTT_ReTrans_Detect)task).TheTCPMessageTask;
			if(TheTCPMessage.ReSendFlag){//不进行二次重传
				return;
			}
            // 暂时只支持 MPTCP
            MPTCP PeerTCP = (MPTCP)TheTCPMessage.connection;
            SPLabel TheSPLabel = TheTCPMessage.AllocatedSPLabel;
            PeerTCP.TheCCA.LossPacketEvent(TheSPLabel);
			// Resend
			TCPMessageTask ReTransMes = (TCPMessageTask)TheTCPMessage.clone();
			ReTransMes.ReSendFlag = true;
			if(PeerTCP.SEND_BytesInFlightAdapt(TheSPLabel, ReTransMes.Payload, ReTransMes)){
				//顺利发送
				int Priority = TheSPLabel.SenderInterface;//终端发送端口优先级
				long AllocatedTime = OccupyEndAvailableTransmissionTime(getCurrentTime(), Priority);// 先占有再发送
				sendTCPMessageTask(ReTransMes, EndMTUTransmissionDelay, AllocatedTime, true);
			}else{
				//CWND不足加剧拥堵
			}

        }
    }
}
