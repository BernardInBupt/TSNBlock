package simblock.node.node;

import simblock.node.routing.AbstractRoutingTable;
import simblock.node.routing.EndRoutingTable;
import simblock.node.structure.Block;
import simblock.node.task.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static simblock.node.node.End.messageScheduled;
import static simblock.settings.SimulationConfiguration.ENABLE_HOP_MEASURE;
import static simblock.settings.SimulationConfiguration.MESSAGESCHEDULEDMODE;
import static simblock.simulator.Main.ROUTING_TEXT_FILE;
import static simblock.simulator.Timer.getCurrentTime;
import static simblock.simulator.Timer.putTask;

public abstract class Node implements Comparable<Node>{
    /**
     * Unique node ID. Final Variable.
     */
    public final static Map<Integer,Node> NODE_MAP = new HashMap<>();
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
        NODE_MAP.put(nodeID, this);
    }
    /**
     * 标识类
     */
    public String identify() {
        return "Node";
    }
    // 实现 Comparable 接口
    @Override
    public int compareTo(Node other) {
        return Integer.compare(this.nodeID, other.nodeID);
    }
    @Override
    public String toString() {
        return "N:" +
                "ID=" + nodeID;
    }
    /**
     * 重置回起始状态,不改组网络
     */
    public void reset(){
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
    public Set<Node> getNeighbors() {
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
        if(delay > 100000) {
            delay = 100000;
        }
        this.routingTable.addNeighbor(node);
        node.routingTable.addNeighbor(this);
        this.setLinkDelay(node, delay);
        node.setLinkDelay(this, delay);
        ROUTING_TEXT_FILE.print("{");
        ROUTING_TEXT_FILE.print("\"kind\":\"LINK\",");
        ROUTING_TEXT_FILE.print("\"node1-id\":" + this.getNodeID() + ",");
        ROUTING_TEXT_FILE.print("\"node2-id\":" + node.getNodeID() + ",");
        ROUTING_TEXT_FILE.print("\"delay\":" + delay);
        ROUTING_TEXT_FILE.print("},");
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
     * Initializes the Peer Neighbor table.对标joinNetwork，本方法是初始化peer，
     * joinNetwork是生成路由表
     */
    public void joinConsensus() {
        ((EndRoutingTable)this.routingTable).initPeerTable();
    }
    /**
     * Initializes the Routing table.对标joinConsensus，本方法是生成路由表
     * joinConsensus是初始化peer，
     */
    public void joinNetwork() {
        this.routingTable.joinRoutingTable();
    }


    public void sendMessage(AbstractMessageTask message, int duration) {
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            int ScheduleTime = messageScheduled.get(((PBFTVoteBlockTask) message).getPhase()).get(message.getFrom().getNodeID()).get(message.getTo().getNodeID()).
            get(this.nodeID);
            System.out.println(this.nodeID + "NODEID Send,Phase:"+ ((PBFTVoteBlockTask) message).getPhase()+ " From:" +message.getFrom().getNodeID()+" To:"+ message.getTo().getNodeID() + " CurrentTime Is" + getCurrentTime());
        }
        message.goToNextRouteNode();
        int Duration = (message.experienceDuration(false) + duration);
        // System.out.println(this.nodeID + "NODEID Send,Phase:"+ ((PBFTVoteBlockTask) message).getPhase()+ " From:" +message.getFrom().getNodeID()+" To:"+ message.getTo().getNodeID() + " Arrived Time:" + (getCurrentTime()+Duration));
        putTask(message, Duration);
    }
}

