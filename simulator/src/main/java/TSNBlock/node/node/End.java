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


import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static TSNBlock.math.RealTimeCwndChart.updateChart;
import static TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue.DetectNodeID;
import static TSNBlock.node.node.ElectEnd.addOverTimeTimes;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.*;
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
				this.receiveMessage(messageTask.FragmentSource);
				ReceivedTaskSet.add(messageTask.FragmentSource);
			}
		}
        //TODO 接收加入传输时延EndMTUTransmissionDelay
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
