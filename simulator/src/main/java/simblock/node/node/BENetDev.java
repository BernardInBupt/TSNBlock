package simblock.node.node;

import simblock.node.task.AbstractMessageTask;

public class BENetDev extends NetDev {
    public BENetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
    }
    /**
     * Receive message.
     *
     * @param message the message
     */
    public void receiveMessage(AbstractMessageTask message) {

    }
}
