package simblock.node.node;

import simblock.node.routing.NetDevCoreTable;
import simblock.node.task.*;
import simblock.simulator.Simulator;

import java.util.*;

import static simblock.math.QueueingLengthPrediction.QUEUEMESSAGESCHEDULED;
import static simblock.node.routing.AbstractRoutingTable.next;
import static simblock.node.task.AbstractMessageTask.getNextRouteNodeID;

import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Main.DEBUGGER_TEXT_FILE;
import static simblock.simulator.Timer.getCurrentTime;
import static simblock.simulator.Timer.putTask;

public class DNNetDev extends BENetDev {
    public static int MAXCQFQueueLength = 0;
    public static int MAXOutputQueueTime = 0;
    private Map<Integer, Boolean> CQFOutputStatus = new HashMap<Integer, Boolean>();
    public void setCQFOutputStatus(int index ,boolean Status) {
        this.CQFOutputStatus.put(index ,Status);
    }
    private Map<Integer, Boolean> CQFOutputStatusTwin = new HashMap<Integer, Boolean>();
    public void setCQFOutputStatusTwin(int index ,boolean Status) {
        this.CQFOutputStatusTwin.put(index ,Status);
    }
    protected final Queue<AbstractMessageTask>[] outputPortQueueTwin;
    protected final Queue<AbstractMessageTask>outputPortLogicQueueTwin = new LinkedList<AbstractMessageTask>();;
    
    public DNNetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
        Queue<AbstractMessageTask>[] tempQueue = (Queue<AbstractMessageTask>[]) new LinkedList<?>[PORTQUEUESIZE];
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            tempQueue[i] = new LinkedList<AbstractMessageTask>();
        }
        outputPortQueueTwin = tempQueue;
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            CQFOutputStatus.put(i,false);
            CQFOutputStatusTwin.put(i,false);
        }
    }
    /**
     * 重置回起始状态,不改组网络
     */
    public void reset(){
        super.reset();
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            this.outputPortQueueTwin[i].clear();
        }
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            CQFOutputStatus.put(i,false);
            CQFOutputStatusTwin.put(i,false);
        }
        outputPortLogicQueueTwin.clear();
    }
    /**
     * outputPortQueue 奇队列
     * outputPortQueueTwin 偶队列
     * @param message the message
     */
    @Override
    public void enOutputQueueMessage(AbstractMessageTask message) {
        Pre_enOutputQueueMessage(message);
        // 进入CQF输出队列
        enCQFQueueMessage(message);
    }
    public void enCQFQueueMessage(AbstractMessageTask message) {
        boolean oddCycleStatus = ((getCurrentTime()/CYCLE)%2 == 0);
        if(QUEUENETDEVMODE == "PRIVATE"){
            int QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.sendNode.getNodeID());
            if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message EnOutputQueue:"+ message + "CurrentTime:" + getCurrentTime());
            if (oddCycleStatus) {
                //congestion
                if(ENABLE_OUTPUTPORT_CONGESTION && outputPortQueue[QueueIndex].size() >= PORTQUEUELENGTHLIMIT){
                    if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION outputPortQueue:"+ outputPortQueue[QueueIndex].size());
                    reTransmission(message);
                    return;
                }

                outputPortQueue[QueueIndex].add(message);
                if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("ENoutputPortQueue:"+ message + " message Index:" + QueueIndex);
                // 如果没有设置出队触发，就设置出队触发器，否则只记录最大队长用于调试
                if(CQFOutputStatus.get(QueueIndex)==false) {
                    // 关键语句
                    putTask(new ScheduledNetDevdeOutputQueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
                    if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("Header Arrived dequeueMessage：" + message + " message Index:" + QueueIndex);
                    setCQFOutputStatus(QueueIndex, true);
                }
                if(outputPortQueue[QueueIndex].size()>MAXCQFQueueLength){
                    if(outputPortQueue[QueueIndex].size()>PORTQUEUELENGTHLIMIT){
                        MAXCQFQueueLength = outputPortQueue[QueueIndex].size();
                    }
                    MAXCQFQueueLength = outputPortQueue[QueueIndex].size();
                }
            }
            else {
                //congestion
                if(ENABLE_OUTPUTPORT_CONGESTION && outputPortQueueTwin[QueueIndex].size() >= PORTQUEUELENGTHLIMIT){
                    if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION outputPortQueue:"+ outputPortQueueTwin[QueueIndex].size());
                    reTransmission(message);
                    return;
                }
                // dequeue
                outputPortQueueTwin[QueueIndex].add(message);
                if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("ENoutputPortQueueTwin:"+ message + " message Index:" + QueueIndex);
                // 如果没有设置出队触发，就设置出队触发器，否则只记录最大队长用于调试
                if(CQFOutputStatusTwin.get(QueueIndex)==false) {
                    // 关键语句
                    putTask(new ScheduledNetDevdeOutputQueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
                    if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("Header Arrived dequeueMessageTwin："+message + " message Index:" + QueueIndex);
                    setCQFOutputStatusTwin(QueueIndex, true);
                }
                if(outputPortQueueTwin[QueueIndex].size()>MAXCQFQueueLength){
                    if(outputPortQueueTwin[QueueIndex].size()>PORTQUEUELENGTHLIMIT){
                        MAXCQFQueueLength = outputPortQueueTwin[QueueIndex].size();
                    }
                    MAXCQFQueueLength = outputPortQueueTwin[QueueIndex].size();
                }
            }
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
                if(CQFOutputStatus.get(0)==false) {
                    // 关键语句
                    putTask(new ScheduledNetDevdeCQFQueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
                    if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("Header Arrived dequeueMessage：" + message);
                    setCQFOutputStatus(0, true);
                }else{
                    outputPortLogicQueue.add(message);
                }
                if(outputPortLogicQueueTwin.size()>MAXCQFQueueLength){
                    if(outputPortLogicQueue.size()>PORTQUEUELENGTHLIMIT){
                        MAXCQFQueueLength = outputPortLogicQueue.size();
                    }
                    MAXCQFQueueLength = outputPortLogicQueue.size();
                }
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
                if(CQFOutputStatusTwin.get(0)==false) {
                    // 关键语句
                    putTask(new ScheduledNetDevdeCQFQueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
                    if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("Header Arrived dequeueMessage：" + message);
                    setCQFOutputStatusTwin(0, true);
                }else{
                    outputPortLogicQueueTwin.add(message);
                }
                if(outputPortLogicQueueTwin.size()>MAXCQFQueueLength){
                    if(outputPortLogicQueueTwin.size()>PORTQUEUELENGTHLIMIT){
                        MAXCQFQueueLength = outputPortLogicQueueTwin.size();
                    }
                    MAXCQFQueueLength = outputPortLogicQueueTwin.size();
                }
            }
        }
    }
    public void doScheduledNetDevdeCQFQueueTask(AbstractScheduledTask task){
        doScheduledNetDevdeOutputQueueTask(task);// 假设背板带宽无限
        // TODO  Private Mode
        // boolean oddCycleStatus = ((getCurrentTime()/CYCLE)%2 == 0);
        // AbstractMessageTask message = ((ScheduledNetDevdeOutputQueueTask) task).messageTask;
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
        //             putTask(new ScheduledNetDevdeOutputQueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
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
        //             putTask(new ScheduledNetDevdeOutputQueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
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
        //             putTask(new ScheduledNetDevdeOutputQueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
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
        //             putTask(new ScheduledNetDevdeOutputQueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
        //         }
        //         else{
        //             setCQFOutputStatusTwin(QueueIndex, false);// 可能发生冒险了
        //         }
        //     }else{
        //         DEBUGGER_TEXT_FILE.println("Error: QueueIndex:" + QueueIndex + " not in CQFOutput");
        //     }
        // }

    }

    @Override
    public void deOutputQueue(AbstractMessageTask message){
        if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message deOutputQueue:"+ message + "CurrentTime:" + getCurrentTime());
        // 第一次处理要链式处理，以关闭出队轮询
        int length = message.getLength();
        int TransmissionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);
        long scheduledTime = getCurrentTime() + TransmissionDelay;
        putTask((new ScheduledNetDevdeCQFQueueTask(this, TransmissionDelay, scheduledTime, message)));
    }
    public void doScheduledNetDevdeOutputQueueTask(AbstractScheduledTask task){
        AbstractMessageTask message = ((ScheduledNetDevdeCQFQueueTask) task).messageTask;
        boolean oddCycleStatus = ((getCurrentTime()/CYCLE)%2 == 0);
        if(ENABLE_DEBBUGER_LOG)if(message.from.getNodeID()==2&&message.to.getNodeID()==1) {
            DEBUGGER_TEXT_FILE.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
        }
        int length = message.getLength();

        // 传输时延
        int TransmissionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);
        super.sendMessage(message, TransmissionDelay);
        // System.out.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1)
        // + "From" + message.getFrom().getNodeID()+ "To" + message.getTo().getNodeID());

        if(CQFOutputStatus.get(0)==true&&(!oddCycleStatus)){
            // System.out.println("DeOutPut:" + this.outputPortLogicQueue.toString());
            // System.out.println("CurrentTime:" + getCurrentTime());
            AbstractMessageTask scheduleMessage = outputPortLogicQueue.poll();// 下一个处理的数据包
            if(scheduleMessage==null){
                setCQFOutputStatus(0, false);
            }
            else{
                deOutputQueue(scheduleMessage);
            }

        }else if(CQFOutputStatusTwin.get(0)==true&&(oddCycleStatus)){
            // System.out.println("DeOutPut:" + this.outputPortLogicQueueTwin.toString());
            // System.out.println("CurrentTime:" + getCurrentTime());
            AbstractMessageTask scheduleMessage = outputPortLogicQueueTwin.poll();// 下一个处理的数据包
            if(scheduleMessage==null){
                setCQFOutputStatusTwin(0, false);
            }
            else{
                deOutputQueue(scheduleMessage);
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
        if(task instanceof ScheduledNetDevenInputQueueTask){
            doScheduledNetDevenInputQueueTask((ScheduledNetDevenInputQueueTask)task);
            // AbstractMessageTask message = ((ScheduledNetDevenInputQueueTask) task).messageTask;
            // if(message.from.getNodeID()==2&&message.to.getNodeID()==1) {
            //     DEBUGGER_TEXT_FILE.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
            // }
            // enInputQueueMessage(((ScheduledNetDevenInputQueueTask) task).messageTask);
            return;
        }

        // 输入队列出队，CQF队列入队。之间隔着处理时延
        if(task instanceof ScheduledNetDevProcessTask){
            doScheduledNetDevProcessTask(task);
            // enOutputQueueMessage(((ScheduledNetDevProcessTask) task).messageTask);
            // AbstractMessageTask scheduleMessage = scheduleMessage(null);
            // if(scheduleMessage==null){
            //     setProcessStatus(false);
            // }
            // else{
            //     processMessage(scheduleMessage);
            // }
            return;
        }

        // CQF队列出队，输出队列入队。之间隔着没有间隔 假设背板带宽充足
        if(task instanceof ScheduledNetDevdeCQFQueueTask){
            doScheduledNetDevdeCQFQueueTask(task);
            return;
        }

        //* deOutputQueue();
        // 输出队列出队
        if(task instanceof ScheduledNetDevdeOutputQueueTask){
            doScheduledNetDevdeOutputQueueTask(task);
            return;
        }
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
}
