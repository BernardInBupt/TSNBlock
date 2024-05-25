package simblock.node.node;

import simblock.node.routing.NetDevCoreTable;
import simblock.node.task.AbstractMessageTask;
import simblock.node.task.AbstractScheduledTask;
import simblock.node.task.ScheduledNetDevdeOutputQueueTask;

import java.util.*;

import static simblock.node.routing.AbstractRoutingTable.next;
import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Main.DEBUGGER_TEXT_FILE;
import static simblock.simulator.Timer.getCurrentTime;
import static simblock.simulator.Timer.putTask;

public class DNNetDev extends BENetDev {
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
     * CQF版本：排队时间
     *
     * @param message the message
     */
    public void enOutputQueueMessage(AbstractMessageTask message) {
        // 进入输出队列
        boolean oddCycleStatus = ((getCurrentTime()/CYCLE)%2 == 0);
        int QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.getSelfNode().getNodeID());
        if (oddCycleStatus) {
            //congestion
            if(ENABLE_OUTPUTPORT_CONGESTION && outputPortQueue[QueueIndex].size() >= PORTQUEUELENGTHLIMIT){
                if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION outputPortQueue:"+ outputPortQueue[QueueIndex].size());
                reTransmission(message);
                return;
            }
            else{
                outputPortQueue[QueueIndex].add(message);
                if(this.getNodeID() == 31 && QueueIndex == 0)
                    DEBUGGER_TEXT_FILE.println("ENoutputPortQueue:"+ message + "message Index:" + QueueIndex);

            }
            // dequeue
            if(CQFOutputStatus.get(QueueIndex)==false) {
                outputPortQueue[QueueIndex].remove(message);
                putTask(new ScheduledNetDevdeOutputQueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
                if(this.getNodeID() == 31 && QueueIndex == 0) {
                    DEBUGGER_TEXT_FILE.println("Header Arrived：" + message + "message Index:" + QueueIndex);
                    DEBUGGER_TEXT_FILE.println("dequeueMessage:" + message + "message Index:" + QueueIndex);
                }
                setCQFOutputStatus(QueueIndex, true);
            }
        }
        else {
            //congestion
            if(ENABLE_OUTPUTPORT_CONGESTION && outputPortQueueTwin[QueueIndex].size() >= PORTQUEUELENGTHLIMIT){
                if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION outputPortQueue:"+ outputPortQueueTwin[QueueIndex].size());
                reTransmission(message);
                return;
            }
            else{
                outputPortQueueTwin[QueueIndex].add(message);
                if(this.getNodeID() == 31 && QueueIndex == 0)
                    DEBUGGER_TEXT_FILE.println("ENoutputPortQueueTwin:"+ message + "message Index:" + QueueIndex);
            }
            // dequeue
            if(CQFOutputStatusTwin.get(QueueIndex)==false) {
                outputPortQueueTwin[QueueIndex].remove(message);
                putTask(new ScheduledNetDevdeOutputQueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
                if(this.getNodeID() == 31 && QueueIndex == 0){
                    DEBUGGER_TEXT_FILE.println("Header Arrived："+message + "message Index:" + QueueIndex);
                    DEBUGGER_TEXT_FILE.println("dequeueMessageTwin:"+message + "message Index:" + QueueIndex);
                }
                setCQFOutputStatusTwin(QueueIndex, true);
            }
        }
        // DEBUGGER_TEXT_FILE.println("outputPortQueue:" + outputPortQueue[QueueIndex].toString());
    }
    public void doScheduledNetDevdeOutputQueueTask(AbstractScheduledTask task){
        // AbstractMessageTask message = ((ScheduledNetDevdeOutputQueueTask) task).messageTask;
        // int QueueIndex;
        // int length = message.getLength();
        // int ReceptionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);
        // if(this.getNodeID()!=(next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1)){
        //     DEBUGGER_TEXT_FILE.println("NODEID:" + this.getNodeID());
        //     DEBUGGER_TEXT_FILE.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
        //     DEBUGGER_TEXT_FILE.println("DeQueue message:" + message);
        //     return;
        //     // QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.getSelfNode().getNodeID());
        // }
        // else{
        //     QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.getSelfNode().getNodeID());
        //
        //     if(message.from.getNodeID()==3&&message.to.getNodeID()==2) {
        //         DEBUGGER_TEXT_FILE.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
        //     }
        //     super.sendMessage(message, ReceptionDelay);
        //     if(this.getNodeID() == 31 && QueueIndex == 0)
        //         DEBUGGER_TEXT_FILE.println("sendMessage:" + message);
        // }
        // AbstractMessageTask removeMessage = message;
        // if(CQFOutputStatus.get(QueueIndex)==true){
        //     if(this.getNodeID() == 31 && QueueIndex == 0)
        //         DEBUGGER_TEXT_FILE.println("DEoutputPortQueue:" + outputPortQueue[QueueIndex] + "Queue Index:" + QueueIndex );
        //     // removeMessage = outputPortQueue[QueueIndex].poll();
        //     if(outputPortQueue[QueueIndex].poll() != message){
        //         if(this.getNodeID() == 31 && QueueIndex == 0)
        //             DEBUGGER_TEXT_FILE.println("Error：dequeueMessage disorder:" + message+"Remove Message:"+removeMessage );
        //     }
        //     if(outputPortQueue[QueueIndex].isEmpty()==false) {
        //         AbstractMessageTask NextDequeueMessage = outputPortQueue[QueueIndex].peek();
        //         if(this.getNodeID() == 31 && QueueIndex == 0)
        //             DEBUGGER_TEXT_FILE.println("intend to remove outputPortQueue:" + outputPortQueue[QueueIndex] + "Queue Index:" + QueueIndex +"dequeueMessage:"+NextDequeueMessage );
        //         putTask(new ScheduledNetDevdeOutputQueueTask(this, ReceptionDelay, ReceptionDelay + getCurrentTime(), NextDequeueMessage));
        //     }
        //     else{
        //         setCQFOutputStatus(QueueIndex, false);
        //     }
        // }else if(CQFOutputStatusTwin.get(QueueIndex)==true){
        //     if(this.getNodeID() == 31 && QueueIndex == 0)
        //         DEBUGGER_TEXT_FILE.println("DEoutputPortQueueTwin:" + outputPortQueueTwin[QueueIndex] + "Queue Index:" + QueueIndex );
        //     // removeMessage = outputPortQueue[QueueIndex].poll();
        //     if(outputPortQueue[QueueIndex].poll() != message){
        //         if(this.getNodeID() == 31 && QueueIndex == 0)
        //             DEBUGGER_TEXT_FILE.println("Error：dequeueMessageTwin disorder:"+message+"Remove Message:"+removeMessage );
        //     }
        //     if(outputPortQueueTwin[QueueIndex].isEmpty()==false) {
        //         AbstractMessageTask NextDequeueMessage = outputPortQueueTwin[QueueIndex].peek();
        //         if(this.getNodeID() == 31 && QueueIndex == 0)
        //             DEBUGGER_TEXT_FILE.println("intend to remove outputPortQueueTwin:" + outputPortQueueTwin[QueueIndex] + "Queue Index:" + QueueIndex +"dequeueMessage:"+NextDequeueMessage );
        //         putTask(new ScheduledNetDevdeOutputQueueTask(this, ReceptionDelay, ReceptionDelay + getCurrentTime(), NextDequeueMessage));
        //     }
        //     else{
        //         setCQFOutputStatusTwin(QueueIndex, false);// 可能发生冒险了
        //     }
        // }else{
        //     DEBUGGER_TEXT_FILE.println("Error: QueueIndex:" + QueueIndex + " not in CQFOutput");
        // }
        AbstractMessageTask message = ((ScheduledNetDevdeOutputQueueTask) task).messageTask;
        int QueueIndex;
        int length = message.getLength();
        int ReceptionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);
        if(this.getNodeID()!=(next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1)){
            DEBUGGER_TEXT_FILE.println("NODEID:" + this.getNodeID());
            DEBUGGER_TEXT_FILE.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
            DEBUGGER_TEXT_FILE.println("DeQueue message:" + message);
            return;
        }
        QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.getSelfNode().getNodeID());
        super.sendMessage(message, ReceptionDelay);
        DEBUGGER_TEXT_FILE.println("sendMessage:" + message);

        if(CQFOutputStatus.get(QueueIndex)==true){
            if(outputPortQueue[QueueIndex].isEmpty()==false) {
                AbstractMessageTask NextDequeueMessage = outputPortQueue[QueueIndex].remove();
                DEBUGGER_TEXT_FILE.println("DeQueue message:" + message);
                putTask(new ScheduledNetDevdeOutputQueueTask(this, ReceptionDelay, ReceptionDelay + getCurrentTime(), NextDequeueMessage));
            }
            else{
                setCQFOutputStatus(QueueIndex, false);
            }
        }else if(CQFOutputStatusTwin.get(QueueIndex)==true){
            if(outputPortQueueTwin[QueueIndex].isEmpty()==false) {
                AbstractMessageTask NextDequeueMessage = outputPortQueueTwin[QueueIndex].remove();
                DEBUGGER_TEXT_FILE.println("DeQueue message:" + message);
                putTask(new ScheduledNetDevdeOutputQueueTask(this, ReceptionDelay, ReceptionDelay + getCurrentTime(), NextDequeueMessage));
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
