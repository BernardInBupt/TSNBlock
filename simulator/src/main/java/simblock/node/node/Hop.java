package simblock.node.node;

public abstract class Hop extends Node {
    public Hop(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
    }
}