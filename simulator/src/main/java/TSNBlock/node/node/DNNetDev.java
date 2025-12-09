package TSNBlock.node.node;

import TSNBlock.node.routing.NetDevCoreTable;
import TSNBlock.node.task.*;

import java.util.*;

import static TSNBlock.node.node.ElectEnd.AddOverTimeTimes;
import static TSNBlock.node.node.End.messageScheduled;
import static TSNBlock.node.routing.AbstractRoutingTable.next;

import static TSNBlock.node.task.AbstractMessageTask.getNextRouteNodeID;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;
import static TSNBlock.simulator.Main.DebugSetMap;
import static TSNBlock.simulator.Timer.*;
import static TSNBlock.node.routing.AbstractRoutingTable.ID_IDInterface;

public class DNNetDev extends BENetDev {
    public static int MAXCQFQueueLength = 0;
    public static int MAXOutputQueueTime = 0;
    // CQF_Odd_OutputStatus 队列是否在输出
    private Map<Integer, Boolean> CQF_Odd_OutputStatus = new HashMap<Integer, Boolean>();// Output是否已有安排，已有安排就排队 目前只有0会用到
    public void set_CQF_Odd_OutputStatus(int index , boolean Status) {
        this.CQF_Odd_OutputStatus.put(index ,Status);
        if(ENABLE_CQF_QUEUE_DEBUGGERLOG)System.out.println("Status: " + Status + " outputPortLogicQueue: " + outputPortLogicQueue.size());
    }
    private Map<Integer, Boolean> CQF_Even_OutputStatus = new HashMap<Integer, Boolean>();// Output是否已有安排 目前只有0会用到
    public void set_CQF_Even_OutputStatus(int index , boolean Status) {
        this.CQF_Even_OutputStatus.put(index ,Status);
        if(ENABLE_CQF_QUEUE_DEBUGGERLOG)System.out.println("Status: " + Status + " outputPortLogicQueueTwin: " + outputPortLogicQueueTwin.size());
    }
    private Map<Integer, Boolean> Congestion_CQF_Odd_OutputStatus = new HashMap<Integer, Boolean>();// Output是否拥塞 目前只有0会用到
    public void set_Congestion_CQF_Odd_OutputStatus(int index , boolean Status) {
        this.Congestion_CQF_Odd_OutputStatus.put(index ,Status);
    }
    private Map<Integer, Boolean> Congestion_CQF_Even_OutputStatus = new HashMap<Integer, Boolean>();// Output是否拥塞 目前只有0会用到
    public void set_Congestion_CQF_Even_OutputStatus(int index , boolean Status) {
        this.Congestion_CQF_Even_OutputStatus.put(index ,Status);
    }

    // outputPortLogicQueueTwin偶队列
    protected final Queue<AbstractMessageTask>[] outputPortQueueTwin;
    protected final Queue<AbstractMessageTask> outputPortLogicQueueTwin = new LinkedList<AbstractMessageTask>();// 偶队列 由CQF_Even_OutputStatus控制
    public final PriorityQueue<Scheduled_NetDev_de_CQF_QueueTask> PreDeQueueOddTransTasks = new PriorityQueue<>();//已经安排出队的消息，但由于阻塞没能输出成功，于是重新排序输出
    public final PriorityQueue<Scheduled_NetDev_de_CQF_QueueTask> PreDeQueueEvenTransTasks = new PriorityQueue<>();//已经安排出队的消息，但由于阻塞没能输出成功，于是重新排序输出
    public final Set<Integer> SerialStatusOdd = new HashSet<>();// 序列化状态 安排序列化置入，完成后发生移除PortID。
    public final Set<Integer> SerialStatusEven = new HashSet<>();// 序列化状态 安排序列化置入，完成后发生移除PortID。
	/**
	 * 重置回起始状态,不改组网络
	 */
	public void reset(){
		super.reset();
		// 非Twin已经在super清洗了
		for (int i = 0; i < PORTQUEUESIZE; i++) {
			this.outputPortQueueTwin[i].clear();
		}
		for (int i = 0; i < PORTQUEUESIZE; i++) {
			CQF_Odd_OutputStatus.put(i,false);
			CQF_Even_OutputStatus.put(i,false);
		}
		// 非Twin已经在super清洗了
		outputPortLogicQueueTwin.clear();
		PreDeQueueOddTransTasks.clear();
		PreDeQueueEvenTransTasks.clear();
		SerialStatusOdd.clear();
		SerialStatusEven.clear();
	}

    public DNNetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
        @SuppressWarnings("unchecked")
        Queue<AbstractMessageTask>[] tempQueue = (Queue<AbstractMessageTask>[]) new LinkedList<?>[PORTQUEUESIZE];
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            tempQueue[i] = new LinkedList<AbstractMessageTask>();
        }
        outputPortQueueTwin = tempQueue;
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            CQF_Odd_OutputStatus.put(i,false);
            CQF_Even_OutputStatus.put(i,false);
            Congestion_CQF_Odd_OutputStatus.put(i,false);
            Congestion_CQF_Even_OutputStatus.put(i,false);
        }
    }

    /**
     * en_Output -> Pre_en_Output -> en_CQF -> S_de_CQF
     * -> do_S_de_CQF(Regulation delay) -> do_S_de_Output
     * -> (Next) -> S_de_CQF -> do_S_de_CQF  -> do_S_de_Output
     * @param message the message
     */
    // en_Output
    @Override
    public void en_Output_QueueMessage(AbstractMessageTask message) {
//        if(message.from.getNodeID()==2 && message.to.getNodeID()==1){
//            System.out.println("Reception: "+ this.getNodeID() +" No:" + message.FragmentNo);
//        }

        // if(message.getFrom().getNodeID() == 1 && message.getTo().getNodeID() == 2)
        //     System.out.println("Output From: " + message.getFrom().getNodeID() + " To: " + message.getTo().getNodeID() + "No:" + message.FragmentNo);
        Pre_enOutputQueueMessage(message);
        // 进入CQF输出队列
        en_CQF_QueueMessage(message);
    }
    // en_CQF
    public void en_CQF_QueueMessage(AbstractMessageTask message) {
        // System.out.println("EnCQF scheduledTime:" + getCurrentTime() + "Source:" + message.FragmentSource);
        if(DeBug_SET){
            if(message.from.getNodeID()==1 && ((PBFTVoteBlockTask)message).getPhase() == 1){
                DebugSetMap.get(1).get(message.to.getNodeID()).add(message.FragmentNo);
            }
        }
        boolean oddCycleStatus = ((getCurrentTime()/CYCLE)%2 == 0);// 当前周期为奇周期吗？
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            HOPMEASURE_TEXT_FILE.println(this.nodeID + "NODEID, Process Message:"+ message + " NO：" + message.FragmentNo + " EnCQF CurrentTime Is" + getCurrentTime() + " oddCycleStatus:"+oddCycleStatus);
        }
        if(QUEUENETDEVMODE == "PRIVATE"){
            // int QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.sendNode.getNodeID());
            // if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message EnOutputQueue:"+ message + "CurrentTime:" + getCurrentTime());
            // if (oddCycleStatus) {
            //     //congestion
            //     if(ENABLE_OUTPUTPORT_CONGESTION && outputPortQueue[QueueIndex].size() >= PORTQUEUELENGTHLIMIT){
            //         if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION outputPortQueue:"+ outputPortQueue[QueueIndex].size());
            //         reTransmission(message);
            //         return;
            //     }
            //
            //     outputPortQueue[QueueIndex].add(message);
            //     if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("ENoutputPortQueue:"+ message + " message Index:" + QueueIndex);
            //     // 如果没有设置出队触发，就设置出队触发器，否则只记录最大队长用于调试
            //     if(CQF_Odd_OutputStatus.get(QueueIndex)==false) {
            //         // 关键语句
            //         putTask(new Scheduled_NetDev_de_Output_QueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
            //         if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("Header Arrived dequeueMessage：" + message + " message Index:" + QueueIndex);
            //         set_CQF_Odd_OutputStatus(QueueIndex, true);
            //     }
            //     if(outputPortQueue[QueueIndex].size()>MAXCQFQueueLength){
            //         if(outputPortQueue[QueueIndex].size()>PORTQUEUELENGTHLIMIT){
            //             MAXCQFQueueLength = outputPortQueue[QueueIndex].size();
            //         }
            //         MAXCQFQueueLength = outputPortQueue[QueueIndex].size();
            //     }
            // }
            // else {
            //     //congestion
            //     if(ENABLE_OUTPUTPORT_CONGESTION && outputPortQueueTwin[QueueIndex].size() >= PORTQUEUELENGTHLIMIT){
            //         if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION outputPortQueue:"+ outputPortQueueTwin[QueueIndex].size());
            //         reTransmission(message);
            //         return;
            //     }
            //     // dequeue
            //     outputPortQueueTwin[QueueIndex].add(message);
            //     if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("ENoutputPortQueueTwin:"+ message + " message Index:" + QueueIndex);
            //     // 如果没有设置出队触发，就设置出队触发器，否则只记录最大队长用于调试
            //     if(CQF_Even_OutputStatus.get(QueueIndex)==false) {
            //         // 关键语句
            //         putTask(new Scheduled_NetDev_de_Output_QueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
            //         if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("Header Arrived dequeueMessageTwin："+message + " message Index:" + QueueIndex);
            //         set_CQF_Even_OutputStatus(QueueIndex, true);
            //     }
            //     if(outputPortQueueTwin[QueueIndex].size()>MAXCQFQueueLength){
            //         if(outputPortQueueTwin[QueueIndex].size()>PORTQUEUELENGTHLIMIT){
            //             MAXCQFQueueLength = outputPortQueueTwin[QueueIndex].size();
            //         }
            //         MAXCQFQueueLength = outputPortQueueTwin[QueueIndex].size();
            //     }
            // }
        }
        else if(QUEUENETDEVMODE == "SINGLE"){
            if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message EnOutputQueue:"+ message + "CurrentTime:" + getCurrentTime());
            if (oddCycleStatus) {
                //congestion
                if(ENABLE_OUTPUTPORT_CONGESTION && outputPortLogicQueue.size() >= PORTQUEUELENGTHLIMIT){
                    if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION outputPortQueue:"+ outputPortLogicQueue.size());
                    reTransmission(message);
                    return;
                }
                if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("ENoutputPortQueue:"+ message);
                // 如果没有设置出队触发，就设置出队触发器，否则只记录最大队长用于调试
                if(CQF_Odd_OutputStatus.get(0)==false) {
                    // 关键语句
                    putTask(new Scheduled_NetDev_de_CQF_QueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), !oddCycleStatus ,message, false));// 奇数收偶数传
                    if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("Header Arrived dequeueMessage：" + message);
                    set_CQF_Odd_OutputStatus(0, true);
                    if(ENABLE_CQF_QUEUE_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("En Fire scheduledTime:" + getCurrentTime());
                }else{
                    outputPortLogicQueue.add(message);
                    if(ENABLE_CQF_QUEUE_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("En scheduledTime:" + getCurrentTime());
                }
                if(outputPortLogicQueueTwin.size()>MAXCQFQueueLength){
                    if(outputPortLogicQueue.size()>PORTQUEUELENGTHLIMIT){
                        MAXCQFQueueLength = outputPortLogicQueue.size();
                    }
                    MAXCQFQueueLength = outputPortLogicQueue.size();
                }
                if(ENABLE_CQF_QUEUE_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("EnOddQueue:" + outputPortLogicQueue.size());
            }
            else {
                //congestion
                if(ENABLE_OUTPUTPORT_CONGESTION && outputPortLogicQueueTwin.size() >= PORTQUEUELENGTHLIMIT){
                    if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION outputPortQueue:"+ outputPortLogicQueueTwin.size());
                    reTransmission(message);
                    return;
                }
                if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("ENoutputPortQueue:"+ message);
                // 如果没有设置出队触发，就设置出队触发器，否则只记录最大队长用于调试
                if(CQF_Even_OutputStatus.get(0)==false) {
                    // 关键语句
                    putTask(new Scheduled_NetDev_de_CQF_QueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), !oddCycleStatus ,message ,false));
                    if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("Header Arrived dequeueMessage：" + message);
                    set_CQF_Even_OutputStatus(0, true);
                    if(ENABLE_CQF_QUEUE_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("En Fire scheduledTime Even:" + getCurrentTime());
                 }else{
                    outputPortLogicQueueTwin.add(message);
                    if(ENABLE_CQF_QUEUE_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("En scheduledTime Even:" + getCurrentTime());
                }
                if(outputPortLogicQueueTwin.size()>MAXCQFQueueLength){
                    if(outputPortLogicQueueTwin.size()>PORTQUEUELENGTHLIMIT){
                        MAXCQFQueueLength = outputPortLogicQueueTwin.size();
                    }
                    MAXCQFQueueLength = outputPortLogicQueueTwin.size();
                }
                if(ENABLE_CQF_QUEUE_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("EnEvenQueue:" + outputPortLogicQueueTwin.size());
            }
        }
    }

    // do_S_de_CQF 其实是空函数
    public void doScheduledNetDevdeCQFQueueTask(Scheduled_NetDev_de_CQF_QueueTask task){
        // int QueueIntoPortDelay = 0; // 假设CQF队列就是Output队列
        // putTask((new Scheduled_NetDev_de_Output_QueueTask(this, TransmissionDelay, scheduledTime, message)))
        doScheduledNetDevdeOutputQueueTask(task);
        // TODO  Private Mode
        // boolean oddCycleStatus = ((getCurrentTime()/CYCLE)%2 == 0);
        // AbstractMessageTask message = ((Scheduled_NetDev_de_Output_QueueTask) task).messageTask;
        // if(QUEUENETDEVMODE == "PRIVATE"){
        //     int QueueIndex;
        //     int length = message.getLength();
        //     int TransmissionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);
        //     if(TransmissionDelay < NETDEVOUTPUTDELAY){
        //         TransmissionDelay = NETDEVOUTPUTDELAY;
        //     }
        //     if(TransmissionDelay < NETDEVOUTPUTDELAY){
        //         if(TORRENTNETDEVMODE){
        //             if(getCurrentTime()%CYCLE <=100){
        //                 TransmissionDelay = 3*NETDEVPROCESSDURATION;
        //             }
        //             else{
        //                 if(getCurrentTime()%CYCLE <=300){
        //                     TransmissionDelay = 3*NETDEVPROCESSDURATION;
        //                 }
        //                 else{
        //                     if(getCurrentTime()%CYCLE <1000){
        //                         TransmissionDelay = 2*NETDEVPROCESSDURATION;
        //                     }
        //                     else{
        //                         if(getCurrentTime()%CYCLE <2000){
        //                             TransmissionDelay = (int) (1.5*NETDEVPROCESSDURATION);
        //                         }
        //                         else{
        //                             TransmissionDelay = NETDEVPROCESSDURATION;
        //                         }
        //                     }
        //                 }
        //             }
        //             if(NUM_OF_NODES < 40){
        //                 TransmissionDelay = NETDEVPROCESSDURATION;
        //             }
        //         }
        //     }
        //
        //     if(getCurrentTime()%CYCLE > MAXOutputQueueTime){
        //         MAXOutputQueueTime = (int) (getCurrentTime()%CYCLE);
        //     }
        //     QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.sendNode.getNodeID());// 先记录上游节点的转发端口，再发送
        //     if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("Node:" + this.nodeID + "QueueIndex:" + QueueIndex + "message DeOutputQueue:"+ message + "CurrentTime:" + getCurrentTime());
        //     super.sendMessage(message, TransmissionDelay);
        //     AbstractMessageTask removeMessage;
        //     if(CQFOutputStatus.get(QueueIndex)==true&&(!oddCycleStatus)){
        //         System.out.println("DeOutPut:" + Arrays.toString(this.outputPortQueue));
        //         System.out.println("CurrentTime:" + getCurrentTime());
        //         if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("DEoutputPortQueue:" + outputPortQueue[QueueIndex] + "Queue Index:" + QueueIndex);
        //         removeMessage = outputPortQueue[QueueIndex].poll();
        //         if(removeMessage != message){
        //             DEBUGGER_TEXT_FILE.println("Error：dequeueMessage disorder:" + message + " Remove Message:" + removeMessage );
        //         }
        //         if(outputPortQueue[QueueIndex].isEmpty()==false) {
        //             AbstractMessageTask NextDequeueMessage = outputPortQueue[QueueIndex].peek();
        //             if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("intend to remove outputPortQueue:" + outputPortQueue[QueueIndex] + "Queue Index:" + QueueIndex +" dequeueMessage:"+NextDequeueMessage );
        //             putTask(new Scheduled_NetDev_de_Output_QueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
        //         }
        //         else{
        //             setCQFOutputStatus(QueueIndex, false);
        //         }
        //     }else if(CQFOutputStatusTwin.get(QueueIndex)==true&&(oddCycleStatus)){
        //         System.out.println("doScheduledNetDevdeOutputQueueTask:" + Arrays.toString(this.outputPortQueueTwin));
        //         if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("DEoutputPortQueueTwin:" + outputPortQueueTwin[QueueIndex] + "Queue Index:" + QueueIndex );
        //         removeMessage = outputPortQueueTwin[QueueIndex].poll();
        //         if(removeMessage != message){
        //             DEBUGGER_TEXT_FILE.println("Error：dequeueMessageTwin disorder:" + message + " Remove Message:" + removeMessage);
        //         }
        //         if(outputPortQueueTwin[QueueIndex].isEmpty()==false) {
        //             AbstractMessageTask NextDequeueMessage = outputPortQueueTwin[QueueIndex].peek();
        //             if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("intend to remove outputPortQueueTwin:" + outputPortQueueTwin[QueueIndex] + "Queue Index:" + QueueIndex +" dequeueMessage:"+NextDequeueMessage );
        //             putTask(new Scheduled_NetDev_de_Output_QueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
        //         }
        //         else{
        //             setCQFOutputStatusTwin(QueueIndex, false);// 可能发生冒险了
        //         }
        //     }else{
        //         DEBUGGER_TEXT_FILE.println("Error: QueueIndex:" + QueueIndex + " not in CQFOutput");
        //     }
        // }
        // else if(QUEUENETDEVMODE == "SINGLE"){
        //     int length = message.getLength();
        //     int TransmissionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);
        //     if(TransmissionDelay < NETDEVOUTPUTDELAY){
        //         TransmissionDelay = NETDEVOUTPUTDELAY;
        //     }
        //
        //     if(getCurrentTime()%CYCLE > MAXOutputQueueTime){
        //         MAXOutputQueueTime = (int) (getCurrentTime()%CYCLE);
        //     }
        //     if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("Node:" + this.nodeID +  + "message DeOutputQueue:"+ message + "CurrentTime:" + getCurrentTime());
        //     if(CQFOutputStatus.get(0)==true&&(!oddCycleStatus)){
        //         System.out.println("DeOutPut:" + Arrays.toString(this.outputPortQueue));
        //         System.out.println("CurrentTime:" + getCurrentTime());
        //         if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("DEoutputPortQueue:" + outputPortQueue[QueueIndex] + "Queue Index:" + QueueIndex);
        //         removeMessage = outputPortQueue[QueueIndex].poll();
        //         if(removeMessage != message){
        //             DEBUGGER_TEXT_FILE.println("Error：dequeueMessage disorder:" + message + " Remove Message:" + removeMessage );
        //         }
        //         if(outputPortQueue[QueueIndex].isEmpty()==false) {
        //             AbstractMessageTask NextDequeueMessage = outputPortQueue[QueueIndex].peek();
        //             if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("intend to remove outputPortQueue:" + outputPortQueue[QueueIndex] + "Queue Index:" + QueueIndex +" dequeueMessage:"+NextDequeueMessage );
        //             putTask(new Scheduled_NetDev_de_Output_QueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
        //         }
        //         else{
        //             setCQFOutputStatus(QueueIndex, false);
        //         }
        //     }else if(CQFOutputStatusTwin.get(QueueIndex)==true&&(oddCycleStatus)){
        //         System.out.println("doScheduledNetDevdeOutputQueueTask:" + Arrays.toString(this.outputPortQueueTwin));
        //         if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("DEoutputPortQueueTwin:" + outputPortQueueTwin[QueueIndex] + "Queue Index:" + QueueIndex );
        //         removeMessage = outputPortQueueTwin[QueueIndex].poll();
        //         if(removeMessage != message){
        //             DEBUGGER_TEXT_FILE.println("Error：dequeueMessageTwin disorder:" + message + " Remove Message:" + removeMessage);
        //         }
        //         if(outputPortQueueTwin[QueueIndex].isEmpty()==false) {
        //             AbstractMessageTask NextDequeueMessage = outputPortQueueTwin[QueueIndex].peek();
        //             if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("intend to remove outputPortQueueTwin:" + outputPortQueueTwin[QueueIndex] + "Queue Index:" + QueueIndex +" dequeueMessage:"+NextDequeueMessage );
        //             putTask(new Scheduled_NetDev_de_Output_QueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
        //         }
        //         else{
        //             setCQFOutputStatusTwin(QueueIndex, false);// 可能发生冒险了
        //         }
        //     }else{
        //         DEBUGGER_TEXT_FILE.println("Error: QueueIndex:" + QueueIndex + " not in CQFOutput");
        //     }
        // }

    }
    // do_S_de_Output
    @Override
    public void doScheduledNetDevdeOutputQueueTask(AbstractScheduledTask task){
        AbstractMessageTask message = ((Scheduled_NetDev_de_CQF_QueueTask) task).messageTask;
        if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message DeOutputQueue:"+ message + "CurrentTime:" + getCurrentTime());
        if(DeBug_SET){
            if(message.from.getNodeID()==1 && ((PBFTVoteBlockTask)message).getPhase() == 1){
                DebugSetMap.get(3).get(message.to.getNodeID()).add(message.FragmentNo);
            }
        }
        boolean oddCycleTransFlag = ((Scheduled_NetDev_de_CQF_QueueTask) task).OddCycleTransFlag;
        boolean oddCycleStatus = ((getCurrentTime()/CYCLE)%2 == 0);
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            HOPMEASURE_TEXT_FILE.println(this.nodeID + "NODEID, Process Message:"+ message + " NO：" + message.FragmentNo + " DeOUTPUT CurrentTime Is" + getCurrentTime() + " oddCycleStatus:"+oddCycleStatus + " To:" + message.to.getNodeID());
        }
        if(ENABLE_DEBBUGER_LOG)if(message.from.getNodeID()==2&&message.to.getNodeID()==1) {
            DEBUGGER_TEXT_FILE.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
        }
        int TransmissionDelay;
        if(NODE_MAP.get(getNextRouteNodeID(message.getSelfNode().getNodeID(), message.to.getNodeID())).identify() == "End"){
            TransmissionDelay = EndMTUTransmissionDelay;
        }else{
            TransmissionDelay = NetDevMTUTransmissionDelay;
        }
        // if ( ((Scheduled_NetDev_de_CQF_QueueTask) task).PreemtingFlag == true){
        //     System.out.println("StopCongestion:" + task.scheduledTime);
        // }
        // System.out.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1)
        // + "From" + message.getFrom().getNodeID()+ "To" + message.getTo().getNodeID());
        if(oddCycleStatus){// 奇数周期
            // System.out.println("EvenQueue:" + outputPortLogicQueueTwin.size());
            if(oddCycleTransFlag == oddCycleStatus){// 奇数周期的数据包合法发送
                if(CQF_Even_OutputStatus.get(0)==true){//奇数周期的数据包合法发送
                    if(Congestion_CQF_Even_OutputStatus.get(0)==true){// 重置拥塞状态，为下一周期拥塞做准备
                        set_Congestion_CQF_Even_OutputStatus(0,false);
                        // System.out.println("EndCongestion Odd:" + task.scheduledTime);
                    }
                    // 传输时延
                    sendMessage(message, oddCycleStatus);
                    // outputPortLogicQueue.remove(message);
                    // System.out.println("DeOutPut:" + this.outputPortLogicQueue.toString());
                    // System.out.println("CurrentTime:" + getCurrentTime());
                    // 下一个处理的数据包
                    scheduleOutputPortStatus(PreDeQueueOddTransTasks, outputPortLogicQueueTwin, oddCycleStatus);
                }
                else{
                    System.out.println("DNNet Error");
                }
            }
            else{// 偶数周期的数据包触发拥塞
                if(CQF_Odd_OutputStatus.get(0)==true){
                    if(Congestion_CQF_Odd_OutputStatus.get(0)==false){// 偶数周期的数据包拥塞，触发拥塞机制
                        // 传输周期如果收到拥塞数据包，就启动拥塞触发机制
                        // TODO putTaskAbsoluteTime
                        putTask(new Scheduled_NetDev_de_CQF_QueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), oddCycleTransFlag, message, true));
                        set_Congestion_CQF_Odd_OutputStatus(0,true);
                        // System.out.println("Congestion Even:" + task.scheduledTime);
                    }
                    else{
                        // System.out.println("En PreDeQueueOddTransTasks");
                        PreDeQueueEvenTransTasks.add((Scheduled_NetDev_de_CQF_QueueTask) task);
                    }
                }
                else{
                    System.out.println("DNNet Error");
                }
            }
        }
        else {// 偶数周期
            // System.out.println("OddQueue:" + outputPortLogicQueue.size());
            if(oddCycleTransFlag == oddCycleStatus){// 偶数周期的数据包合法发送
                if(CQF_Odd_OutputStatus.get(0)==true){//偶数周期的数据包合法发送
                    if(Congestion_CQF_Odd_OutputStatus.get(0)==true){
                        set_Congestion_CQF_Odd_OutputStatus(0,false);
                        System.out.println("EndCongestion Even:" + task.scheduledTime);
                    }
                    // 传输时延
                    sendMessage(message, oddCycleStatus);
                    // outputPortLogicQueueTwin.remove(message);
                    // System.out.println("DeOutPut:" + this.outputPortLogicQueueTwin.toString());
                    // System.out.println("CurrentTime:" + getCurrentTime());
                    // 下一个处理的数据包
                    scheduleOutputPortStatus(PreDeQueueEvenTransTasks, outputPortLogicQueue, oddCycleStatus);
                }
                else{
                    System.out.println("DNNet Error");
                }
            }
            else{// 奇数周期的数据包触发拥塞
                if(CQF_Even_OutputStatus.get(0)==true){// 偶队列奇数出
                    if(Congestion_CQF_Even_OutputStatus.get(0)==false){// 奇数周期的数据包拥塞，触发拥塞机制:触发拥塞，不进行出队// 1,0
                        // 传输周期如果收到拥塞数据包，就启动拥塞触发机制
                        putTask(new Scheduled_NetDev_de_CQF_QueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), oddCycleTransFlag, message, true));
                        set_Congestion_CQF_Even_OutputStatus(0,true);
                        // System.out.println("Congestion Odd:" + task.scheduledTime);
                    }
                    else{// 1,1
                        // System.out.println("En PreDeQueueOddTransTasks");
                        PreDeQueueOddTransTasks.add((Scheduled_NetDev_de_CQF_QueueTask) task);
                    }
                }
                else{// 0,*
                    System.out.println("DNNet Error");
                }
            }
        }
    }

    /**
     * Do Schedule.
     *
     * @param task the message
     */
    public void doSchedule(AbstractScheduledTask task) {
        // 输入队列入队
        if(task instanceof Scheduled_NetDev_en_Input_QueueTask){
            doScheduledNetDevenInputQueueTask((Scheduled_NetDev_en_Input_QueueTask)task);
            return;
        }

        // 输入队列出队，CQF队列入队。之间隔着处理时延
        if(task instanceof Scheduled_NetDev_ProcessTask){
            doScheduledNetDevProcessTask(task);
            return;
        }

        // CQF队列出队，输出队列入队。之间隔着没有间隔 假设背板带宽充足
        if(task instanceof Scheduled_NetDev_de_CQF_QueueTask){
            doScheduledNetDevdeCQFQueueTask((Scheduled_NetDev_de_CQF_QueueTask) task);
            return;
        }

        //* doScheduledNetDevdeCQFQueueTask(){deOutputQueue()};
        // 输出队列出队
        // if(task instanceof Scheduled_NetDev_de_Output_QueueTask){
        //     doScheduledNetDevdeOutputQueueTask(task);
        //     return;
        // }
    }
    /**
     * 调度抢占 Preempting
     *
     * @param message the message
     */
    public AbstractMessageTask scheduleOutputPortMessage(AbstractMessageTask message) {
        AbstractMessageTask scheduleMessage = message;
        int index;
        for (index = 0; index < PORTQUEUESIZE; index++) {
            if(!outputPortQueue[outputPortSelIndex].isEmpty()){
                scheduleMessage = outputPortQueue[outputPortSelIndex].remove();// 队列为空会异常
                break;
            }
            setOutputPortSelIndex();
        }
        return scheduleMessage;
    }
    /**
     * 调度抢占 Preempting
     *
     * @param congestionQueue PreDeQueueOddTransTasks 假设为奇数拥塞
     * @param LogicQueue outputPortLogicQueueTwin 假设为偶数队列
     * @param oddCycleStatus == oddCycleTransFlag 当前执行时间是什么奇偶周期？ 假设为奇数
     */
    public void scheduleOutputPortStatus(PriorityQueue<Scheduled_NetDev_de_CQF_QueueTask> congestionQueue, Queue<AbstractMessageTask> LogicQueue, boolean oddCycleStatus) {
        // 先出拥塞包
        Set<Scheduled_NetDev_de_CQF_QueueTask> DeQueueTasks = new HashSet<>();
        Set<Integer> SerialStatus;// 序列化状态 安排序列化置入，完成后发生移除PortID。
        if(oddCycleStatus){
            SerialStatus = SerialStatusEven;
        }else {
            SerialStatus = SerialStatusOdd;
        }

        for(Scheduled_NetDev_de_CQF_QueueTask scheduleTask:congestionQueue){
            AbstractMessageTask scheduleMessage = scheduleTask.messageTask;
            int nextNodeID = getNextRouteNodeID(this.nodeID, scheduleMessage.to.nodeID);
            int PortID= ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(nextNodeID).get(1).InterfaceOut;
            if(!SerialStatus.contains(PortID)){// 阻塞状态值，只要该端口可用就放行
                // 移除PortID后，AvailableTransmissionTime就更新了 见SendMessage
                SerialStatus.add(PortID);
                long ScheduleTime = NetDevAvailableTransmissionTime.get(PortID);
                if(ScheduleTime < getCurrentTime()){
                    ScheduleTime = getCurrentTime();
                }
                boolean ScheduleOddFlag = ((ScheduleTime/CYCLE)%2 == 0); // 调度时间奇偶性
                if(ScheduleOddFlag != oddCycleStatus){
                    ScheduleTime = (CYCLE - ScheduleTime%CYCLE) + ScheduleTime;// 下一个周期
                }
                if(ENABLE_CQF_QUEUE_DEBUGGERLOG)HOPMEASURE_TEXT_FILE.println("oddCycleStatus: " + oddCycleStatus + "PortID: " + PortID + " ScheduleTime: " + ScheduleTime);
                putTaskAbsoluteTime((new Scheduled_NetDev_de_CQF_QueueTask(this, -1, ScheduleTime, oddCycleStatus ,scheduleMessage, false)),
                        ScheduleTime);
                DeQueueTasks.add(scheduleTask);
            }
            // 端口连接数
            Set<ID_IDInterface> InterfacesUsed = new HashSet<>(((NetDevCoreTable)this.routingTable).ID_IDInterface2SimplexLink.keySet());
            // 所有端口都在发送，不需要再检查
            if(SerialStatus.size()==InterfacesUsed.size()){
                break;
            }

        }
        for(Scheduled_NetDev_de_CQF_QueueTask DeQueueTask:DeQueueTasks){
            congestionQueue.remove(DeQueueTask);
        }
        // 再出正常流
        Set<AbstractMessageTask> DeQueueMessages = new HashSet<>();
        for(AbstractMessageTask scheduleMessage:LogicQueue){
            int nextNodeID = getNextRouteNodeID(this.nodeID, scheduleMessage.to.nodeID);
            int PortID= ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(nextNodeID).get(1).InterfaceOut;
            if(!SerialStatus.contains(PortID)){// 阻塞状态值，只要该端口可用就放行
                // 移除PortID后，AvailableTransmissionTime就更新了 见sendMessage
                SerialStatus.add(PortID);
                long ScheduleTime = NetDevAvailableTransmissionTime.get(PortID);
                if(ScheduleTime < getCurrentTime()){
                    ScheduleTime = getCurrentTime();
                }
                boolean ScheduleOddFlag = ((ScheduleTime/CYCLE)%2 == 0); // 调度时间奇偶性
                if(ScheduleOddFlag != oddCycleStatus){
                    ScheduleTime = (CYCLE - ScheduleTime%CYCLE) + ScheduleTime;// 下一个周期
                }
                if(ENABLE_CQF_QUEUE_DEBUGGERLOG)System.out.println("oddCycleStatus: " + oddCycleStatus + "PortID: " + PortID + " ScheduleTime: " + ScheduleTime);
                putTaskAbsoluteTime((new Scheduled_NetDev_de_CQF_QueueTask(this, -1, ScheduleTime, oddCycleStatus ,scheduleMessage, false)),
                        ScheduleTime);
                DeQueueMessages.add(scheduleMessage);
            }
            // 端口连接数
            Set<ID_IDInterface> InterfacesUsed = new HashSet<>(((NetDevCoreTable)this.routingTable).ID_IDInterface2SimplexLink.keySet());
            // 所有端口都在发送，不需要再检查
            if(SerialStatus.size()==InterfacesUsed.size()){
                break;
            }
        }
        for(AbstractMessageTask DeQueueMessage:DeQueueMessages){
            LogicQueue.remove(DeQueueMessage);
        }

        if(SerialStatus.isEmpty()){
            if(oddCycleStatus){// 奇数周期偶数出
                set_CQF_Even_OutputStatus(0, false);
            }else{
                set_CQF_Odd_OutputStatus(0, false);
            }
        }
        if(ENABLE_CQF_QUEUE_DEBUGGERLOG){
            if(oddCycleStatus){// 奇数周期偶数出
                System.out.println("DeEvenQueue:" + outputPortLogicQueueTwin.size() + " At " + getCurrentTime());
            }else{
                System.out.println("DeOddQueue:" + outputPortLogicQueue.size() + " At " + getCurrentTime());
            }
            if(DeQueueTasks.size()==0&&DeQueueMessages.size()==0){
                System.out.println("SerialStatus:" + SerialStatus + " At " + getCurrentTime());
            }
        }

        // else{// 没有后续流，要停止发送，设置链流为false 有一点冗余，且冒险
        //     Neighbors.removeAll(SerialStatus);      // 全集移除交集
        //     for(Integer neighborPortIDStop : Neighbors) {
        //         set_CQF_Even_OutputStatus(neighborPortIDStop, false);
        //     }
        // }
    }
    // OddQueueFlag 是否为奇数队列
    public static boolean CheckCQFQueue(Queue<AbstractMessageTask> LogicQueue){
        return LogicQueue.size() == 0;
    }
    public void sendMessage(AbstractMessageTask message, boolean oddCycleStatus) {
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            int ScheduledTime = messageScheduled.get(((PBFTVoteBlockTask) message).getPhase()).get(message.getFrom().getNodeID()).get(message.getTo().getNodeID()).
                    get(this.nodeID);
            if(ScheduledTime < (getCurrentTime() - ((PBFTVoteBlockTask) message).RaiseTime)){
                if(((PBFTVoteBlockTask) message).getPhase()==2){
                    HOPMEASURE_TEXT_FILE.println(" Warn Time-OverTime Phase:"+ ((PBFTVoteBlockTask) message).getPhase() + "Node:" + this.nodeID + "Send PBFTVoteBlockTask at" + ScheduledTime + "\tCurrentTime:" + getCurrentTime() + "\tMessage:"+message);
                    AddOverTimeTimes() ;
                    DEBUGGER_TEXT_FILE.flush();
                    HOPMEASURE_TEXT_FILE.flush();
                }
            }
            HOPMEASURE_TEXT_FILE.println(this.nodeID + "NODEID,Message:"+ message + " NO：" + message.FragmentNo + " Received CurrentTime Is" + getCurrentTime() + " Schedule:" + ScheduledTime);

        }
        int nextNodeID = getNextRouteNodeID(this.nodeID, message.to.nodeID);
        int TransmissionDelay = (int) ((double)message.getLength()/BANDWIDTH);
        if(message.FragmentFlag == true){
            if(NODE_MAP.get(nextNodeID).identify() == "End"){// 发送给终端数据
                TransmissionDelay = EndMTUTransmissionDelay;
            }else{// 发送给网络设备数据
                TransmissionDelay = NetDevMTUTransmissionDelay;
            }
        }
        long ScheduleTime = getCurrentTime();
        int PortID = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(nextNodeID).get(1).InterfaceOut;
        if(oddCycleStatus){
            SerialStatusEven.remove(PortID);
        }else{
            SerialStatusOdd.remove(PortID);
        }
        if(ENABLE_CQF_QUEUE_DEBUGGERLOG)System.out.println("Sending PortID:" + PortID + " At " + getCurrentTime());
        if(NetDevAvailableTransmissionTime.get(PortID) > ScheduleTime){
            ScheduleTime = NetDevAvailableTransmissionTime.get(PortID);
            NetDevAvailableTransmissionTime.put(PortID, NetDevAvailableTransmissionTime.get(PortID) + TransmissionDelay);
        }else{
            NetDevAvailableTransmissionTime.put(PortID, ScheduleTime  + TransmissionDelay);
        }
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            if(message.FragmentNo == message.TotalFragment){
                int scheduletime = messageScheduled.get(((PBFTVoteBlockTask) message).getPhase()).get(message.getFrom().getNodeID()).get(message.getTo().getNodeID()).
                        get(this.nodeID);
                HOPMEASURE_TEXT_FILE.println(this.nodeID + "NODEID,Message:"+ message + "NO:" + message.FragmentNo + " Send CurrentTime Is" + getCurrentTime() + " Schedule:" + scheduletime);
            }else{
                HOPMEASURE_TEXT_FILE.println(this.nodeID + "NODEID,Message:"+ message + "NO:" + message.FragmentNo + "Send CurrentTime Is" + getCurrentTime() + " No:" + message.FragmentNo);
            }
        }
        message.goToNextRouteNode();// 转发
        putScheduledMesTask(message, ScheduleTime, TransmissionDelay);
        // if(message instanceof PBFTVoteBlockTask){
        //     if(((PBFTVoteBlockTask)message).getBlock().getHeight()==0){
        //         System.out.println("Sending Message:" + message.toString() + " Node:"+nodeID+" Time:"+getCurrentTime());
        //     }
        // }
        if(DeBug_SET){
            if(message.from.getNodeID()==1 && ((PBFTVoteBlockTask)message).getPhase() == 1){
                DebugSetMap.get(4).get(message.to.getNodeID()).add(message.FragmentNo);
            }
        }
    }
}
