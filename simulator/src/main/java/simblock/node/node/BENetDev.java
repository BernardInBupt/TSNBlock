package simblock.node.node;

import simblock.node.routing.NetDevCoreTable;
import simblock.node.task.AbstractMessageTask;

import java.util.LinkedList;
import java.util.Queue;

import static simblock.settings.SimulationConfiguration.BANDWIDTH;
import static simblock.settings.SimulationConfiguration.INPUTPORTQUEUESIZE;

public class BENetDev extends NetDev {
    private final int BandWidth = BANDWIDTH;
    private boolean procesStatus = false;
    // private final Queue<AbstractMessageTask> [] IntputPortQueue = new LinkedList[]{new LinkedList<AbstractMessageTask>()};
    // private final Queue<AbstractMessageTask> [] OutputPortQueue = new LinkedList[]{new LinkedList<AbstractMessageTask>()};
    // private final LinkedList OUTPUTPORTQUEUE = new LinkedList();
    private final Queue<AbstractMessageTask>[] inputPortQueue;
    public BENetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);

        Queue<AbstractMessageTask>[] tempQueue = (Queue<AbstractMessageTask>[]) new LinkedList<?>[INPUTPORTQUEUESIZE];
        for (int i = 0; i < INPUTPORTQUEUESIZE; i++) {
            tempQueue[i] = new LinkedList<AbstractMessageTask>();
        }
        inputPortQueue = tempQueue;
    }
    public final int MTU = 1500 ;//1500字节 https://info.support.huawei.com/info-finder/encyclopedia/zh/MTU.html
    /**
     * Receive message.
     *
     * @param message the message
     */
    public void receiveMessage(AbstractMessageTask message) {
        int length = message.getLength();
        int SliceNum = (int)Math.ceil((double) length / MTU);
        // 1接收延迟
        double ReceptionDelay = Math.round((double) length / BandWidth);
        // getCurrentTime()
        // 2输入队列延迟
        // Process
        if(inputPortQueue[((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.getSelfNode().getNodeID())].isEmpty()&&procesStatus==false){

        }
        // Queue
        else{

        }
    }
}
