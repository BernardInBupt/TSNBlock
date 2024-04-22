package simblock.node.node;

import simblock.node.block.Block;
import simblock.node.consensus.AbstractConsensusAlgo;
import simblock.node.routing.AbstractRoutingTable;
import simblock.node.task.*;

import java.util.ArrayList;
import java.util.Random;

import static simblock.settings.SimulationConfiguration.CBR_FAILURE_RATE_FOR_CHURN_NODE;
import static simblock.settings.SimulationConfiguration.CBR_FAILURE_RATE_FOR_CONTROL_NODE;
import static simblock.simulator.Main.*;
import static simblock.simulator.Timer.putTask;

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
        try {
            this.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    Node.class).newInstance(this);
            this.setNumConnection(numConnection);
        } catch (Exception e) {
            e.printStackTrace();
        }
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
     * Initializes the routing table.
     */
    public void joinNetwork() {
        this.routingTable.initTable();
    }
}

