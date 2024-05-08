package simblock.node.node;

import simblock.node.routing.AbstractRoutingTable;
import simblock.node.task.*;

import java.util.ArrayList;
import java.util.Objects;

public abstract class Node {
    /**
     * Unique node ID. Final Variable.
     */
    protected final int nodeID;
    /**
     * Region assigned to the node.
     */
    protected final int regionID;

    /**
     * A nodes routing table.
     * current = inbound + outbound
     */
    protected AbstractRoutingTable routingTable;
    public Node(int nodeID, int regionID, String routingTableName, int numConnection) {
        this.nodeID = nodeID;
        this.regionID = regionID;
    }
    public String identify() {
        return "Node";
    }
    /**
     * Gets the node id.
     *
     * @return the node id
     */
    public int getNodeID() {
        return this.nodeID;
    }

    /**
     * Gets the region ID assigned to a node.
     *
     * @return the region
     */
    public int getRegionID() {
        return this.regionID;
    }

    /**
     * Gets routing table.
     *
     * @return the routing table
     */
    public AbstractRoutingTable getRoutingTable() {
        return this.routingTable;
    }
    /**
     * Receive message.
     *
     * @param message the message
     */
    public void receiveMessage(AbstractMessageTask message) {

    }
    /**
     * Do Schedule.
     *
     * @param task the message
     */
    public void doSchedule(AbstractScheduledTask task) {
    }
    /**
     * Gets the number of connections a node can have.
     *
     * @return the number of connection
     */
    @SuppressWarnings("unused")
    public int getNumConnection() {
        return this.routingTable.getNumConnection();
    }

    /**
     * Sets the number of connections a node can have.
     *
     * @param numConnection the n connection
     */
    public void setNumConnection(int numConnection) {
        this.routingTable.setNumConnection(numConnection);
    }

    /**
     * Gets the nodes neighbors.
     *
     * @return the neighbors
     */
    public ArrayList<Node> getNeighbors() {
        return this.routingTable.getNeighbors();
    }

    /**
     * Adds the node as a neighbor.
     *
     * @param node the node to be added as a neighbor
     * @return the success state of the operation
     */
    @SuppressWarnings("UnusedReturnValue")
    public boolean addNeighbor(Node node) {
        return this.routingTable.addNeighbor(node);
    }
    public void setLinkDelay(Node node, int delay) {
        this.routingTable.setLinkDelay(node, delay);
    }
    /**
     * Removes the neighbor form the node.
     *
     * @param node the node to be removed as a neighbor
     * @return the success state of the operation
     */
    @SuppressWarnings("unused")
    public boolean removeNeighbor(Node node) {
        return this.routingTable.removeNeighbor(node);
    }

    /**
     * TODO 原文是Neighbor而编程是相邻节点
     * Adds the node as a neighbor.
     * buildConnection
     * addNeighbor
     * SetLinkDelay
     * @param node the node to be added as a neighbor
     // * @return the success state of the operation
     */
    @SuppressWarnings("UnusedReturnValue")
    public void buildConnection(Node node, int delay) {
        if(Objects.equals(this.identify(), "End")&&Objects.equals(node.identify(), "End")){
            this.routingTable.addNeighbor(node);
            node.routingTable.addNeighbor(this);
            System.out.println("End Link End withoutHop");
        }
        this.setLinkDelay(node, delay);
        node.setLinkDelay(this, delay);
    }

    /**
     * Removes the neighbor form the node.
     *
     * @param node the node to be removed as a neighbor
     * @return the success state of the operation
     */
    @SuppressWarnings("unused")
    public boolean removeLink(Node node) {
        return this.routingTable.removeNeighbor(node);
    }

    /**
     * Initializes the routing table.
     */
    public void joinNetwork() {
        this.routingTable.initTable();
    }


}

