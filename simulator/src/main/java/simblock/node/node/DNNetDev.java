package simblock.node.node;

import simblock.node.routing.NetDevCoreTable;
import simblock.node.task.AbstractMessageTask;
import simblock.node.task.AbstractScheduledTask;
import simblock.node.task.ScheduledNetDevdeOutputQueueTask;

import java.util.*;

import static simblock.node.routing.AbstractRoutingTable.next;
import static simblock.settings.SimulationConfiguration.CYCLE;
import static simblock.settings.SimulationConfiguration.PORTQUEUESIZE;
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
            outputPortQueue[QueueIndex].add(message);
            if(CQFOutputStatus.get(QueueIndex)==false) {
                putTask(new ScheduledNetDevdeOutputQueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
                setCQFOutputStatus(QueueIndex, true);
            }
        }
        else {
            outputPortQueueTwin[QueueIndex].add(message);
            if(CQFOutputStatusTwin.get(QueueIndex)==false) {
                putTask(new ScheduledNetDevdeOutputQueueTask(this, (int) (CYCLE - getCurrentTime()%CYCLE), (CYCLE - getCurrentTime()%CYCLE) + getCurrentTime(), message));
                setCQFOutputStatusTwin(QueueIndex, true);
            }
        }
        // System.out.println("outputPortQueue:" + outputPortQueue[QueueIndex].toString());
    }
    public void doScheduledNetDevdeOutputQueueTask(AbstractScheduledTask task){
        AbstractMessageTask message = ((ScheduledNetDevdeOutputQueueTask) task).messageTask;
        int QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.getSelfNode().getNodeID());

        if(message.from.getNodeID()==3&&message.to.getNodeID()==2) {
            System.out.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
        }
        int length = message.getLength();
        int ReceptionDelay = (int) Math.round((double) length / BandWidth);
        super.sendMessage(message, ReceptionDelay);

        if(CQFOutputStatus.get(QueueIndex)==true){
            // System.out.println("outputPortQueue:" + outputPortQueue[QueueIndex].toString());
            if(outputPortQueue[QueueIndex].remove() != message){
                System.out.println("Error：dequeueMessage disorder:"+message);
            }
            // System.out.println("remove outputPortQueue:" + outputPortQueue[QueueIndex].toString());
            if(outputPortQueue[QueueIndex].isEmpty()==false) {
                AbstractMessageTask NextDequeueMessage = outputPortQueue[QueueIndex].peek();
                putTask(new ScheduledNetDevdeOutputQueueTask(this, ReceptionDelay, ReceptionDelay + getCurrentTime(), NextDequeueMessage));
            }
            else{
                setCQFOutputStatus(QueueIndex, false);
            }
        }else if(CQFOutputStatusTwin.get(QueueIndex)==true){
            // System.out.println("outputPortQueueTwin:" + outputPortQueueTwin[QueueIndex].toString());
            if(outputPortQueueTwin[QueueIndex].remove() != message){
                System.out.println("Error：dequeueMessage disorder:"+message);
            }
            // System.out.println("remove outputPortQueueTwin:" + outputPortQueueTwin[QueueIndex].toString());
            if(outputPortQueueTwin[QueueIndex].isEmpty()==false) {
                AbstractMessageTask NextDequeueMessage = outputPortQueueTwin[QueueIndex].peek();
                putTask(new ScheduledNetDevdeOutputQueueTask(this, ReceptionDelay, ReceptionDelay + getCurrentTime(), NextDequeueMessage));
            }
            else{
                setCQFOutputStatusTwin(QueueIndex, false);
            }
        }else{
            System.out.println("Error: QueueIndex:" + QueueIndex + " not in CQFOutputStatusTwin");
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
