package simblock.node.node;

import simblock.node.routing.NetDevCoreTable;
import simblock.node.structure.PBFTBlock;
import simblock.node.task.*;

import java.util.LinkedList;
import java.util.Queue;

import static simblock.node.routing.AbstractRoutingTable.next;
import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Timer.getCurrentTime;
import static simblock.simulator.Timer.putTask;

public class BENetDev extends NetDev {
    private final int BandWidth = BANDWIDTH;
    private boolean processStatus = false;
    public void setProcessStatus(boolean processStatus) {
        this.processStatus = processStatus;
    }
    // private final Queue<AbstractMessageTask> [] IntputPortQueue = new LinkedList[]{new LinkedList<AbstractMessageTask>()};
    // private final Queue<AbstractMessageTask> [] OutputPortQueue = new LinkedList[]{new LinkedList<AbstractMessageTask>()};
    // private final LinkedList OUTPUTPORTQUEUE = new LinkedList();
    private int inputPortSelIndex = 0;//轮询指针
    public void setInputPortSelIndex() {
        if(inputPortSelIndex < INPUTPORTQUEUESIZE-1){
            inputPortSelIndex ++;
        }
        else{
            inputPortSelIndex = 0;
        }
    }
    private final Queue<AbstractMessageTask>[] inputPortQueue;
    public BENetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);

        Queue<AbstractMessageTask>[] tempQueue = (Queue<AbstractMessageTask>[]) new LinkedList<?>[INPUTPORTQUEUESIZE];
        for (int i = 0; i < INPUTPORTQUEUESIZE; i++) {
            tempQueue[i] = new LinkedList<AbstractMessageTask>();
        }
        inputPortQueue = tempQueue;
    }
    /**
     * 接收的时间
     *
     * @param message the message
     */
    public void receiveMessage(AbstractMessageTask message) {
        // TODO slice
        // int SliceNum = (int)Math.ceil((double) length / MTU);
        // 1接收延迟
        int length = message.getLength();
        int ReceptionDelay = (int) Math.round((double) length / BandWidth);// 不存在撞车collision
        putTask(new ScheduledNetDevEnqueueTask(this, ReceptionDelay, getCurrentTime()+ReceptionDelay, message), ReceptionDelay);

    }
    /**
     * 排队时间
     *
     * @param message the message
     */
    public void scheduledMessage(AbstractMessageTask message) {
        // 输入队列延迟
        // Process
        // System.out.println("Map:" + ((NetDevCoreTable)this.routingTable).nodeMacPortMap.toString());
        // System.out.println("NodeID:" + message.getSelfNode().getNodeID());
        if(processStatus==false && inputPortQueue[((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.getSelfNode().getNodeID())].isEmpty()){
            setProcessStatus(true);
            processMessage(message);
        }
        // Queue
        else{
            inputPortQueue[((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.getSelfNode().getNodeID())].add(message);
        }
    }

    /**
     * scheduledMessage message.处理时间
     *
     * @param message the message
     */
    public void processMessage(AbstractMessageTask message) {
        putTask(new ScheduledNetDevProcessTask(this, NETDEVPROCESSDURATION, getCurrentTime()+NETDEVPROCESSDURATION, message));
    }


    /**
     * Do Schedule.
     *
     * @param task the message
     */
    public void doSchedule(AbstractScheduledTask task) {


        if(task instanceof ScheduledNetDevEnqueueTask){
            AbstractMessageTask message = ((ScheduledNetDevEnqueueTask) task).messageTask;
            if(message.from.getNodeID()==2&&message.to.getNodeID()==1) {
                System.out.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
            }
            scheduledMessage(((ScheduledNetDevEnqueueTask) task).messageTask);
            return;
        }

        if(task instanceof ScheduledNetDevProcessTask){
            AbstractMessageTask message = ((ScheduledNetDevProcessTask) task).messageTask;
            if(message.from.getNodeID()==2&&message.to.getNodeID()==1) {
                System.out.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
            }
            int length = ((ScheduledNetDevProcessTask) task).messageTask.getLength();
            int ReceptionDelay = (int) Math.round((double) length / BandWidth);
            // 没有输出排队
            super.sendMessage(((ScheduledNetDevProcessTask) task).messageTask, ReceptionDelay);
            int index = 0;
            for (index = 0; index < INPUTPORTQUEUESIZE; index++) {
                if(!inputPortQueue[inputPortSelIndex].isEmpty()){
                    processMessage(inputPortQueue[inputPortSelIndex].remove());// 队列为空会异常
                    break;
                }
                setInputPortSelIndex();
            }
            if(index == INPUTPORTQUEUESIZE){
                setProcessStatus(false);
            }
            return;
        }

    }
}


