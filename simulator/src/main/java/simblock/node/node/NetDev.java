package simblock.node.node;

import simblock.node.routing.AbstractRoutingTable;

public abstract class NetDev extends Node {
    public NetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
        try {
            super.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    NetDev.class).newInstance(this);
            this.setNumConnection(numConnection);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    /**
     * 标识类
     */
    public String identify() {
        return "NetDev";
    }
    /**
     * 重置回起始状态,不改组网络
     */
    public void reset(){
        super.reset();
    }
}