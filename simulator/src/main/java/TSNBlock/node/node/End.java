package TSNBlock.node.node;

import TSNBlock.node.routing.AbstractRoutingTable;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.routing.SimplexLinkLabel;
import TSNBlock.node.structure.Block;
import TSNBlock.node.consensus.AbstractConsensusAlgo;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.*;
import TSNBlock.simulator.ISSProcessingRatioDiagnosisCollector;
import TSNBlock.network.protocol.TCP;
import TSNBlock.network.protocol.MPTCP;
import TSNBlock.node.traffic.TransactionTrafficSender;
import TSNBlock.simulator.ConsensusTimeBreakdownCollector;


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
    /**
     * 已完整接收并完成业务层交付的消息完成时间。
     *
     * 这里与 ReceivedTaskSet 配套使用：
     * - ReceivedTaskSet 负责 O(1) 判重；
     * - receivedTaskCompletionTimes 负责按完成时间回收旧 marker。
     *
     * 之前 ISS 长跑 OOM 的一个直接原因是：ACK / proposal / vote / retransmission task
     * 被 ReceivedTaskSet 永久强引用，哪怕它们早已完成接收，也一直无法被 GC。
     * 这个有序表让我们可以保留“短时间内不要重复交付同一消息”的语义，
     * 同时避免把整轮实验的网络任务全都留在堆里。
     */
    protected final LinkedHashMap<AbstractMessageTask, Long> receivedTaskCompletionTimes = new LinkedHashMap<>();
    /**
     * 下一次允许执行“已完成消息去重窗口清理”的仿真时间。
     * 采用懒清理而不是给每条消息单独建定时任务，避免再次制造任务风暴。
     */
    protected long nextReceivedTaskCleanupTime = 0L;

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
        this.receivedTaskCompletionTimes.clear();
        this.nextReceivedTaskCleanupTime = 0L;
        this.block = null;
        this.MTUMessage.clear();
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
     * 懒清理已完成消息的去重 marker。
     *
     * 终端层需要在一个短窗口内记住“这条消息已经完整交付过”，防止分片重传或重复到达导致业务层重复处理；
     * 但这个记忆窗口不能无限长，否则每个 ACK / vote / proposal / retransmission task
     * 都会被永久强引用，ISS 100 节点长跑很快就会 OOM。
     *
     * 这里使用按完成时间有序的 LinkedHashMap：
     * - 只清理 TTL 之前的旧条目，不影响最近的去重语义；
     * - 由于 entrySet 是按插入顺序遍历的，遇到第一条“仍在 TTL 内”的记录就可以提前停止。
     */
    protected void cleanupExpiredReceivedTaskMarkersIfNeeded() {
        long currentTime = getCurrentTime();
        if (currentTime < this.nextReceivedTaskCleanupTime && !this.receivedTaskCompletionTimes.isEmpty()) {
            return;
        }
        long expireBefore = currentTime - RECEIVED_TASK_DEDUP_TTL;
        Iterator<Map.Entry<AbstractMessageTask, Long>> iterator =
                this.receivedTaskCompletionTimes.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<AbstractMessageTask, Long> entry = iterator.next();
            if (entry.getValue() > expireBefore) {
                break;
            }
            this.ReceivedTaskSet.remove(entry.getKey());
            iterator.remove();
        }
        this.nextReceivedTaskCleanupTime = currentTime + Math.max(1L, RECEIVED_TASK_DEDUP_TTL / 4L);
    }

    /**
     * 记录“某条消息已经完整接收并成功交付过”。
     * 后续短时间内若又收到同一 FragmentSource 的重传分片，会在 ReceivedTaskSet 中直接被挡掉。
     */
    protected void rememberReceivedTaskCompletion(AbstractMessageTask fragmentSource) {
        this.ReceivedTaskSet.add(fragmentSource);
        this.receivedTaskCompletionTimes.put(fragmentSource, getCurrentTime());
    }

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

	/**
	 * 解析一个分片应占用的发送端物理接口。
	 *
	 * MPTCP 的 SPLabel 已经明确记录了子流接口；普通 TCP 没有子流标签，因此固定选择
	 * 当前节点编号最小的基础接口。这里不能按“最早空闲接口”动态切换，否则即使关闭
	 * MPTCP，普通 TCP 仍会在多个接口之间分流，实际语义仍然等价于隐式多路径。
	 */
	private int resolveTcpSenderInterface(SPLabel spLabel) {
		if (spLabel != null) {
			return spLabel.SenderInterface;
		}
		return EndAvailableTransmissionTime.keySet().stream()
				.min(Integer::compareTo)
				.orElseThrow(() -> new IllegalStateException("节点没有可用的基础发送接口：" + nodeID));
	}

	public void SendFragmentByOrder(AbstractMessageTask messageTask,TCP TheTCP, SPLabel TheSPLabel, long AllocatedTime, int SendPort){
		int Priority = resolveTcpSenderInterface(TheSPLabel);
		int TransmissionDelay = EndMTUTransmissionDelay;
		TCPMessageTask tcpMessageTask = (TCPMessageTask) messageTask;
		if(TheTCP.tryReserveSendWindow(TheSPLabel, messageTask.Payload, tcpMessageTask)){
			AllocatedTime = OccupyEndAvailableTransmissionTime_Assign(AllocatedTime, Priority, messageTask);
			sendTCPMessageTask(tcpMessageTask, TransmissionDelay, AllocatedTime, true);
		}else{
			// 普通 TCP 只有一条路径，窗口不足时只能等待 ACK；不能套用 MPTCP 的子流回退。
			// 当前默认关闭窗口约束，因此正常实验不会进入该队列。
			if (!(TheTCP instanceof MPTCP)) {
				insistQueueSend(tcpMessageTask, null);
				return;
			}

			MPTCP peerMptcp = (MPTCP) TheTCP;
			if(ENABLE_CRWND_LOG && this.getNodeID() == L && messageTask.getTo().getNodeID() == DetectNodeID){
				End LeaderEnd = (End)this;
				TCP End2TCP = ((EndRoutingTable)LeaderEnd.getRoutingTable()).TCPs.get(DetectNodeID);
				MPTCP End2MPTCP = (MPTCP) End2TCP;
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

			SPLabel AllocatedSPLabel = peerMptcp.SPort_RPort2SPLabel.get(SendPort).get(HBW_LSP_ReceiverPort);
			if(peerMptcp.SPUnits.get(AllocatedSPLabel) != null){//再走HBW
				((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
				messageTask.MessageSP = peerMptcp.SPUnits.get(AllocatedSPLabel).clone();
				if(peerMptcp.tryReserveSendWindow(AllocatedSPLabel, messageTask.Payload, tcpMessageTask)){
					AllocatedTime = OccupyEndAvailableTransmissionTime_Assign(AllocatedTime, Priority, messageTask);
					sendTCPMessageTask((TCPMessageTask) messageTask, TransmissionDelay, AllocatedTime, true);
				}else{
					//最后走Basic
					AllocatedSPLabel = peerMptcp.SPort_RPort2SPLabel.get(SendPort).get(Basic_LSP_ReceiverPort);
					((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
					messageTask.MessageSP = null;
					if(peerMptcp.tryReserveSendWindow(AllocatedSPLabel, messageTask.Payload, tcpMessageTask)) {
						AllocatedTime = OccupyEndAvailableTransmissionTime_Assign(AllocatedTime, Priority, messageTask);
						sendTCPMessageTask((TCPMessageTask) messageTask, TransmissionDelay, AllocatedTime, true);
					}else{
						AllocatedSPLabel = peerMptcp.SPort_RPort2SPLabel.get(SendPort).get(TS_LSP_ReceiverPort);
						((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
						messageTask.MessageSP = peerMptcp.SPUnits.get(AllocatedSPLabel).clone();
						insistQueueSend((TCPMessageTask) messageTask, AllocatedSPLabel);
					}
				}
			}else{
				//最后走Basic
				AllocatedSPLabel = peerMptcp.SPort_RPort2SPLabel.get(SendPort).get(Basic_LSP_ReceiverPort);
				((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
				messageTask.MessageSP = null;
				if(peerMptcp.tryReserveSendWindow(AllocatedSPLabel, messageTask.Payload, tcpMessageTask)) {
					AllocatedTime = OccupyEndAvailableTransmissionTime_Assign(AllocatedTime, Priority, messageTask);
					sendTCPMessageTask((TCPMessageTask) messageTask, TransmissionDelay, AllocatedTime, true);
				}else{
					AllocatedSPLabel = peerMptcp.SPort_RPort2SPLabel.get(SendPort).get(TS_LSP_ReceiverPort);
					if(peerMptcp.SPUnits.get(AllocatedSPLabel) != null) {//有TS
						((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
						messageTask.MessageSP = peerMptcp.SPUnits.get(AllocatedSPLabel).clone();
					}else{
						AllocatedSPLabel = peerMptcp.SPort_RPort2SPLabel.get(SendPort).get(Basic_LSP_ReceiverPort);
						((TCPMessageTask) messageTask).AllocatedSPLabel = AllocatedSPLabel;
						messageTask.MessageSP = null;
					}

					insistQueueSend((TCPMessageTask) messageTask, AllocatedSPLabel);
				}
			}
		}
	}
    // 发送TCP消息
    public void sendTCPMessageTask(TCPMessageTask messageTask, int TransmissionDelay, long AllocatedTime, boolean RTOFlag){
		if(ENABLE_CRWND_LOG && messageTask.connection instanceof MPTCP
				&& this.getNodeID() == L && messageTask.getTo().getNodeID() == DetectNodeID){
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
        // 这里是“真实发送端占用”的最底层公共钩子：
        // - sendDataFragment(...) 最终每个分片都会走到这里；
        // - 若发生 RTO 重传，重传分片也会再次走到这里；
        // - collector 内部会进一步过滤，只保留用户当前关心的共识广播消息。
        //
        // 因此这条记录天然符合“发送端占用”口径：
        // 它统计的是“该次发送尝试真正拿到发送时隙并开始发送，到发送端完成该分片发送”的时长，
        // 而不是消息多久后在接收端到达。
        ConsensusTimeBreakdownCollector.recordFragmentBroadcastIfNeeded(
                messageTask,
                AllocatedTime,
                TransmissionDelay
        );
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
        // 每次处理到达分片时顺手清理一次过期去重 marker。
        // 这样无需额外定时任务，就能让旧 ACK/proposal/vote 在长跑时逐步释放。
        cleanupExpiredReceivedTaskMarkersIfNeeded();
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

			TCP TheTCPToACK = TheMessageToACK.connection;
			// 普通 TCP 不使用 MPTCP 子流标签，因此 AllocatedSPLabel 允许为空。
			// ACK 始终负责取消 RTO；只有开启发送窗口约束时，下面的公共接口才会更新
			// CWND/RWND/BytesInFlight。这样“关闭窗口”不会意外关闭可靠传输机制。
			SPLabel AllocatedSPLabel = TheMessageToACK.AllocatedSPLabel;
			int MeasureRRT = (int) (getCurrentTime() - TheMessageToACK.StartTime);
			boolean timeSensitivePath = AllocatedSPLabel != null
					&& this.getNodeID() == L
					&& TheMessageToACK.getTo().getNodeID() == DetectNodeID
					&& AllocatedSPLabel.RecieverPort == TS_LSP_ReceiverPort;
			TheTCPToACK.onAckReceived(AllocatedSPLabel, MeasureRRT, timeSensitivePath);
			TheTCPToACK.releaseSendWindow(AllocatedSPLabel, TheMessageToACK.Payload, TheMessageToACK);
			if(SendingQackQueue.containsKey(AllocatedSPLabel)&&!SendingQackQueue.get(AllocatedSPLabel).isEmpty()){
				TCPMessageTask TheMessageToSend = SendingQackQueue.get(AllocatedSPLabel).peek();
				TCP TheTCP = TheMessageToSend.connection;
				if(TheTCP.tryReserveSendWindow(AllocatedSPLabel, TheMessageToSend.Payload, TheMessageToSend)){
					//顺利发送
					int Priority = resolveTcpSenderInterface(AllocatedSPLabel);//终端发送端口优先级
					long AllocatedTime = OccupyEndAvailableTransmissionTime(getCurrentTime(), Priority);// 先占有再发送
					sendTCPMessageTask(TheMessageToSend, EndMTUTransmissionDelay, AllocatedTime, true);
					SendingQackQueue.get(AllocatedSPLabel).remove(TheMessageToSend);
                }else{
                    //CWND不足推迟发送
                    //PASS
                }
            }
            // ACK_BUFWindowControl(TheTCPToACK, TheMessageToACK.AllocatedSPLabel);

			if(ENABLE_CRWND_LOG && TheTCPToACK instanceof MPTCP
					&& this.getNodeID() == L && TheMessageToACK.getTo().getNodeID() == DetectNodeID){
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
                if (messageTask.FragmentSource instanceof TransactionBatchBroadcastTask) {
                    // 批量交易广播到达后，仍然逐笔走 receiveTransaction(...)：
                    // 1. 这样不会绕开现有的 TxnSet / TxnPool 去重和入池逻辑；
                    // 2. ISSHotStuff 的 RAW_ARRIVAL 记账、epoch gate 唤醒也能继续复用；
                    // 3. 我们只改变“网络上一次发多少笔”，不改变“共识层如何逐笔观察交易到达”。
                    for (Transaction transaction :
                            ((TransactionBatchBroadcastTask) messageTask.FragmentSource).getTransactions()) {
                        receiveTransaction(transaction);
                    }
                } else if (messageTask.FragmentSource instanceof TransactionBroadcastTask) {
                    // 交易广播是区块链业务层消息，但不是 PBFT/HotStuff 共识消息，统一在 End 层入池去重。
                    receiveTransaction(((TransactionBroadcastTask) messageTask.FragmentSource).getTransaction());
                } else {
				    this.receiveMessage(messageTask.FragmentSource);
                }
                rememberReceivedTaskCompletion(messageTask.FragmentSource);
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
            // 这条 hook 的语义是：
            // “该交易并不是通过正常 receiveTransaction() 首次看到，而是因为某个 proposal / proposal-chain
            // 被本节点观察到，才被动导入本地 TxnPool。”
            //
            // 默认 End 不关心这个来源差异；ISSHotStuff 会覆盖它，用来区分：
            // 1. 真正通过交易流到达、应计入 epoch gate 的交易；
            // 2. 仅因为别的 leader proposal 被导入本地池、但不应计入 gate 的交易。
            onTransactionImportedByProposal(block, transaction);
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
            // collector 内部按 transactionId 全局去重：任意副本第一次 finality 时扣减 backlog，
            // 后续其它副本提交同一交易不会重复增加 CommittedTransactionCount。
            ISSProcessingRatioDiagnosisCollector.recordTransactionCommitted(transaction.getId(), getCurrentTime());
            // TxnSet 保留“已见”语义；TxnPool/锁结构清理，表示该交易已经被最终提交，不能再次打包。
            committedTxnSet.add(transaction);
            globallyCommittedTxnSet.add(transaction);
            TxnSet.add(transaction);
            TxnPool.remove(transaction);
            // 子类若额外维护“当前待处理交易来源”之类的台账，需要在本地 finality 时一起清掉。
            onTransactionCommittedLocally(transaction);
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
        if (committedTxnSet.contains(transaction) || globallyCommittedTxnSet.contains(transaction)) {
            TxnSet.add(transaction);
            // 即使该交易已经提交，子类仍可能需要知道：
            // “本次事件来自正常交易广播路径，而不是 proposal 导入路径”。
            onTransactionObservedFromReceivePath(transaction);
            return false;
        }
        // TxnSet 是“已见交易”集合，TxnPool 是等待后续区块打包的交易池；重复交易只记录一次。
        if (!TxnSet.add(transaction)) {
            // 对 ISSHotStuff 来说，这里非常关键：
            // 交易可能先被某个 proposal 被动导入 TxnPool，后续才真正通过正常广播到达本节点。
            // 虽然这时 TxnSet.add() 会失败，但来源必须从 “PROPOSAL_IMPORTED” 升级成 “RAW_ARRIVAL”。
            onTransactionObservedFromReceivePath(transaction);
            return false;
        }
        TxnPool.add(transaction);
        onTransactionObservedFromReceivePath(transaction);
        // 交易流默认开启后，BEST_EFFORT/BEST_EFFORT_WAIT leader 可能正等待交易；用 hook 唤醒共识层而不是让 End 了解具体协议。
        onTransactionAccepted(transaction);
        return true;
    }

    /**
     * 正常交易广播路径上的观测 hook。
     *
     * 它和 onTransactionAccepted(...) 的区别是：
     * - onTransactionAccepted 只在 TxnSet.add() 成功、也就是“第一次通过正常接收路径入池”时触发；
     * - 这里即使交易已经先被 proposal 导入、导致 TxnSet.add() 失败，也仍会触发。
     *
     * 这样像 ISSHotStuff 这类需要区分“真实交易到达”与“proposal 被动导入”的协议，
     * 才能在交易后到达时把来源从 imported 升级成 raw arrival。
     */
    protected void onTransactionObservedFromReceivePath(Transaction transaction) {
        // 普通 End 不需要区分交易来源。
    }

    /**
     * proposal / proposal-chain 把交易被动导入本地 TxnPool 时触发的 hook。
     *
     * 默认 End 不需要感知这个来源；ISSHotStuff 会覆盖它，维护“raw arrival / proposal imported”
     * 两类来源的本地记账。
     */
    protected void onTransactionImportedByProposal(Block sourceBlock, Transaction transaction) {
        // 普通 End 不需要区分交易来源。
    }

    /**
     * 本地 finality 后的清理 hook。
     *
     * 默认 End 只清理通用的 TxnPool / lock 结构；子类若维护额外台账，可在这里同步删除。
     */
    protected void onTransactionCommittedLocally(Transaction transaction) {
        // 普通 End 不维护额外台账。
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
     * 批量广播一组已经在 ingress 本地累计好的交易。
     *
     * 这里保持和 broadcastTransaction(...) 一样的“只发给区块链 End，不发给 OuterEnd”语义，
     * 差别只在于：
     * - 单笔接口：一条交易 -> 对每个 peer 发送一条业务层消息；
     * - 批量接口：一个窗口内的多条交易 -> 对每个 peer 只发送一条业务层消息。
     *
     * 这样批量化只发生在发送粒度，不改变接收侧的节点集合或拓扑语义。
     */
    public void broadcastTransactionBatch(Collection<Transaction> transactions) {
        if (transactions == null || transactions.isEmpty()) {
            return;
        }
        for (End peer : getSimulatedEnds()) {
            if (peer.getNodeID() == this.getNodeID()) {
                continue;
            }
            TransactionTrafficSender.sendBatch(this, peer, transactions);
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
			TCP PeerTCP = TheTCPMessage.connection;
			SPLabel TheSPLabel = TheTCPMessage.AllocatedSPLabel;
			// 普通 TCP 与 MPTCP 共用丢包入口；窗口约束关闭时不会收缩 CWND，
			// 但本次 RTO 重传仍会真实占用发送接口和网络链路。
			PeerTCP.onPacketLoss(TheSPLabel);
			// Resend
			TCPMessageTask ReTransMes = (TCPMessageTask)TheTCPMessage.clone();
			ReTransMes.ReSendFlag = true;
			if(PeerTCP.tryReserveSendWindow(TheSPLabel, ReTransMes.Payload, ReTransMes)){
				//顺利发送
				int Priority = resolveTcpSenderInterface(TheSPLabel);//终端发送端口优先级
				long AllocatedTime = OccupyEndAvailableTransmissionTime(getCurrentTime(), Priority);// 先占有再发送
				sendTCPMessageTask(ReTransMes, EndMTUTransmissionDelay, AllocatedTime, true);
			}else{
				//CWND不足加剧拥堵
			}

        }
    }
}
