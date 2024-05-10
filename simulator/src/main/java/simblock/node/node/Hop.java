package simblock.node.node;

import simblock.node.routing.AbstractRoutingTable;

public abstract class Hop extends Node {
    public Hop(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
        try {
            super.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    Hop.class).newInstance(this);
            this.setNumConnection(numConnection);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    public String identify() {
        return "Hop";
    }
}