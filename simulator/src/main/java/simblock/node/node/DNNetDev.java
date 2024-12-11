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
    }
    /**
     * CQF版本：排队时间
     *
     * @param message the message
     */
    public void enOutputQueueMessage(AbstractMessageTask message) {
        Pre_enOutputQueueMessage(message);
        // 进入输出队列
        boolean oddCycleStatus = ((getCurrentTime()/CYCLE)%2 == 0);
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
            if(CQFOutputStatus.get(QueueIndex)==false) {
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
            if(CQFOutputStatusTwin.get(QueueIndex)==false) {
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

    public void doScheduledNetDevdeOutputQueueTask(AbstractScheduledTask task){
        boolean oddCycleStatus = ((getCurrentTime()/CYCLE)%2 == 0);
        AbstractMessageTask message = ((ScheduledNetDevdeOutputQueueTask) task).messageTask;
        int QueueIndex;
        int length = message.getLength();
        int TransmissionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);
        if(TransmissionDelay < NETDEVOUTPUTDELAY){
            TransmissionDelay = NETDEVOUTPUTDELAY;
        }
        if(KNOWNDNNETDEVMODE){
            Node node = NODE_MAP.get(getNextRouteNodeID(message.getSelfNode().getNodeID(),message.getTo().getNodeID()));
            if(Objects.equals(node.identify(), "NetDev")){
                if (message.getSelfNode().getNodeID()!=this.nodeID){
                    System.out.println("EEror");
                }
                int NextQueueIndex = ((NetDevCoreTable)node.routingTable).nodeMacPortMap.get(this.nodeID);
                if(((DNNetDev)node).inputPortQueue[NextQueueIndex].size() >= PORTQUEUELENGTHLIMIT*0.8){
                    ((DNNetDev)node).inputPortQueue[NextQueueIndex].add(new DNNetDevPreemptTask(message.getFrom(), message.getTo(), message));
                    TransmissionDelay = 10;
                }
            }
        }
        if(TransmissionDelay < NETDEVOUTPUTDELAY){
            if(TORRENTNETDEVMODE){
                if(getCurrentTime()%CYCLE <=100){
                    TransmissionDelay = 3*NETDEVPROCESSDURATION;
                }
                else{
                    if(getCurrentTime()%CYCLE <=300){
                        TransmissionDelay = 3*NETDEVPROCESSDURATION;
                    }
                    else{
                        if(getCurrentTime()%CYCLE <1000){
                            TransmissionDelay = 2*NETDEVPROCESSDURATION;
                        }
                        else{
                            if(getCurrentTime()%CYCLE <2000){
                                TransmissionDelay = (int) (1.5*NETDEVPROCESSDURATION);
                            }
                            else{
                                TransmissionDelay = NETDEVPROCESSDURATION;
                            }
                        }
                    }
                }
                if(NUM_OF_NODES < 40){
                    TransmissionDelay = NETDEVPROCESSDURATION;
                }
            }
        }

        if(getCurrentTime()%CYCLE > MAXOutputQueueTime){
            MAXOutputQueueTime = (int) (getCurrentTime()%CYCLE);
        }
        QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.sendNode.getNodeID());// 先记录上游节点的转发端口，再发送
        if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("Node:" + this.nodeID + "QueueIndex:" + QueueIndex + "message DeOutputQueue:"+ message + "CurrentTime:" + getCurrentTime());
        super.sendMessage(message, TransmissionDelay);
        AbstractMessageTask removeMessage = message;
        if(CQFOutputStatus.get(QueueIndex)==true&&(!oddCycleStatus)){
            if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("DEoutputPortQueue:" + outputPortQueue[QueueIndex] + "Queue Index:" + QueueIndex);
            removeMessage = outputPortQueue[QueueIndex].poll();
            if(removeMessage != message){
                DEBUGGER_TEXT_FILE.println("Error：dequeueMessage disorder:" + message + " Remove Message:" + removeMessage );
            }
            if(outputPortQueue[QueueIndex].isEmpty()==false) {
                AbstractMessageTask NextDequeueMessage = outputPortQueue[QueueIndex].peek();
                if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("intend to remove outputPortQueue:" + outputPortQueue[QueueIndex] + "Queue Index:" + QueueIndex +" dequeueMessage:"+NextDequeueMessage );
                putTask(new ScheduledNetDevdeOutputQueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
            }
            else{
                setCQFOutputStatus(QueueIndex, false);
            }
        }else if(CQFOutputStatusTwin.get(QueueIndex)==true&&(oddCycleStatus)){
            if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("DEoutputPortQueueTwin:" + outputPortQueueTwin[QueueIndex] + "Queue Index:" + QueueIndex );
            removeMessage = outputPortQueueTwin[QueueIndex].poll();
            if(removeMessage != message){
                DEBUGGER_TEXT_FILE.println("Error：dequeueMessageTwin disorder:" + message + " Remove Message:" + removeMessage);
            }
            if(outputPortQueueTwin[QueueIndex].isEmpty()==false) {
                AbstractMessageTask NextDequeueMessage = outputPortQueueTwin[QueueIndex].peek();
                if(ENABLE_CQF_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("intend to remove outputPortQueueTwin:" + outputPortQueueTwin[QueueIndex] + "Queue Index:" + QueueIndex +" dequeueMessage:"+NextDequeueMessage );
                putTask(new ScheduledNetDevdeOutputQueueTask(this, TransmissionDelay, TransmissionDelay + getCurrentTime(), NextDequeueMessage));
            }
            else{
                setCQFOutputStatusTwin(QueueIndex, false);// 可能发生冒险了
            }
        }else{
            DEBUGGER_TEXT_FILE.println("Error: QueueIndex:" + QueueIndex + " not in CQFOutput");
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
