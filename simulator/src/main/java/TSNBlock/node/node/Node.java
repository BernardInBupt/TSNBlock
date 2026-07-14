package TSNBlock.node.node;

import TSNBlock.node.routing.*;
import TSNBlock.node.task.*;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;
import java.util.Set;

import static TSNBlock.settings.SimulationConfiguration.ENABLE_NETWORK_CONNECTION_LOG;
import static TSNBlock.settings.SimulationConfiguration.MPTCP_Start_Port;
import static TSNBlock.simulator.Main.ROUTING_TEXT_FILE;
import static TSNBlock.simulator.Timer.putTask;
import static TSNBlock.node.routing.AbstractRoutingTable.ID_IDInterface;
import static TSNBlock.node.routing.AbstractRoutingTable.InterfaceIn_InterfaceOut;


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
     * 空闲的Interface.
     */
	public LinkedList<Integer> SpareInterfaces;
    /**
     * Interface to SimplexLink.
     */
    public Map<Integer, SimplexLink> InterfaceLinks = new HashMap<Integer, SimplexLink>();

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
    // public boolean addNeighbor(Node node) {
    //     return this.routingTable.addNeighbor(node);
    // }
    // TODO Construct SimplexLink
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
    public void buildLink(Node node, int delay, int MTUTranDelay) {
        if(delay > 100000) {
            delay = 100000;
        }
        buidPhysicsLinkAndConfirNeighbor(this, node, delay, MTUTranDelay);

        ROUTING_TEXT_FILE.print("{");
        ROUTING_TEXT_FILE.print("\"kind\":\"LINK\",");
        ROUTING_TEXT_FILE.print("\"node1-id\":" + this.getNodeID() + ",");
        ROUTING_TEXT_FILE.print("\"node2-id\":" + node.getNodeID() + ",");
        ROUTING_TEXT_FILE.print("\"delay\":" + delay);
        ROUTING_TEXT_FILE.print("},");
    }
    /**
     * Add a neighbor to the list of neighbors.
     *
     * @param
     * @return the success state of the operation
     */
    public void buidPhysicsLinkAndConfirNeighbor(Node NeighborA, Node NeighborB, int delay, int MTUTransDelay){
        // nodeMacPortMap.put(node.getNodeID(), index);

        if(this.routingTable.addNeighbor(NeighborB)&&NeighborB.routingTable.addNeighbor(NeighborA)){
            if (NeighborA.SpareInterfaces.isEmpty() && NeighborB.SpareInterfaces.isEmpty()) {
                // 抛出一个运行时异常，通常用于表示程序中的逻辑错误
                // 应该还有端口没接
                throw new IllegalStateException("Interfaces list is empty. Cannot proceed with operation.");
            }else{

                if(NeighborA.identify() == "End"){// A是End
                    int PortIndexShift = 0;
                    for(int InterfaceNum:NeighborA.SpareInterfaces){
                        if (ENABLE_NETWORK_CONNECTION_LOG) {
                            System.out.println("End ID:" + NeighborA.getNodeID() + ":" + NeighborA.SpareInterfaces.size());
                            System.out.println("NetDev Spare:" + NeighborB.SpareInterfaces.size());
                        }
                        SimplexLink A_SimplexLink = Allocate_A_PhysicLink(NeighborA, NeighborB, delay, MTUTransDelay, InterfaceNum,
                                PortIndexShift+1,PortIndexShift+1);
                        SimplexLinkLabel newSimplexLinkLabel = new SimplexLinkLabel(
                                MPTCP_Start_Port+PortIndexShift, MPTCP_Start_Port+PortIndexShift, InterfaceNum, A_SimplexLink);
                        ((End)NeighborA).EndSimplexLinkLabel.put(InterfaceNum, newSimplexLinkLabel);
                        PortIndexShift++;
                    }
                    NeighborA.SpareInterfaces.clear();
                }else if (NeighborB.identify() == "End"){// B是End
                    Node tempNode = NeighborA;
                    NeighborA = NeighborB;
                    NeighborB = tempNode;
                    int PortIndexShift = 0;
                    for(int InterfaceNum:NeighborA.SpareInterfaces){
                        if (ENABLE_NETWORK_CONNECTION_LOG) {
                            System.out.println("End ID:" + NeighborA.getNodeID() + ":" + NeighborA.SpareInterfaces.size());
                            System.out.println("NetDev Spare:" + NeighborB.SpareInterfaces.size());
                        }
                        SimplexLink A_SimplexLink = Allocate_A_PhysicLink(NeighborA, NeighborB, delay, MTUTransDelay, InterfaceNum,
                                PortIndexShift+1,PortIndexShift+1);
                        SimplexLinkLabel newSimplexLinkLabel = new SimplexLinkLabel(
                                MPTCP_Start_Port+PortIndexShift, MPTCP_Start_Port+PortIndexShift, InterfaceNum, A_SimplexLink);
                        ((End)NeighborA).EndSimplexLinkLabel.put(InterfaceNum, newSimplexLinkLabel);
                        PortIndexShift++;
                    }
                    NeighborA.SpareInterfaces.clear();
                }else{// 交换机互联
                    int InterfaceNum = NeighborA.SpareInterfaces.remove();// A_InterfaceNum
                    Allocate_A_PhysicLink(NeighborA, NeighborB, delay, MTUTransDelay, InterfaceNum, 1, 1);
                }
            }
        }else{
            // throw new IllegalStateException("Error Neighbors.");
            // Pass
        }
        NeighborA.setLinkDelay(NeighborB, delay);
        NeighborB.setLinkDelay(NeighborA, delay);
    };
    /**
     * buidPhysicsLinkAndConfirNeighbor中的重构函数，主要创建B_SimplexLink，并配置Interface.
     * @param NeighborA 发起节点
     * @param NeighborB 接收节点
     * @param delay 传播时延
     * @param MTUTransDelay MTU数据包的传输时延（依据带宽计算）
     * @param InterfaceNum MTU数据包的传输时延（依据带宽计算）
     */
    public SimplexLink Allocate_A_PhysicLink(Node NeighborA, Node NeighborB, int delay, int MTUTransDelay, int InterfaceNum,
                                             int NeighborA_Priority, int NeighborB_Priority){
        int B_InterfaceNum = NeighborB.SpareInterfaces.remove();
        SimplexLink A_SimplexLink = new SimplexLink(NeighborA, NeighborB, InterfaceNum, B_InterfaceNum, delay, MTUTransDelay);
        SimplexLink B_SimplexLink = new SimplexLink(NeighborB, NeighborA, B_InterfaceNum, InterfaceNum, delay, MTUTransDelay);

        InterfaceIn_InterfaceOut NeighborA_IN = new InterfaceIn_InterfaceOut(B_InterfaceNum, InterfaceNum);
        if(NeighborA.routingTable.nodeMacPortMap.containsKey(NeighborB.getNodeID())){
            NeighborA.routingTable.nodeMacPortMap.get(NeighborB.getNodeID()).put(NeighborA_Priority, NeighborA_IN);
        }else{
            Map<Integer, InterfaceIn_InterfaceOut> NeighborA_InterfaceIn_InterfaceOut = new HashMap<>();
            NeighborA_InterfaceIn_InterfaceOut.put(NeighborA_Priority, NeighborA_IN);
            NeighborA.routingTable.nodeMacPortMap.put(NeighborB.getNodeID(), NeighborA_InterfaceIn_InterfaceOut);
        }
        NeighborA.routingTable.ID_IDInterface2SimplexLink.put(new ID_IDInterface(NeighborB.getNodeID(), B_InterfaceNum), A_SimplexLink);

        InterfaceIn_InterfaceOut NeighborB_IN = new InterfaceIn_InterfaceOut(InterfaceNum, B_InterfaceNum);
        if(NeighborB.routingTable.nodeMacPortMap.containsKey(NeighborA.getNodeID())){
            NeighborB.routingTable.nodeMacPortMap.get(NeighborA.getNodeID()).put(NeighborB_Priority, NeighborB_IN);
        }else{
            Map<Integer, InterfaceIn_InterfaceOut> NeighborB_InterfaceIn_InterfaceOut = new HashMap<>();
            NeighborB_InterfaceIn_InterfaceOut.put(NeighborB_Priority, NeighborB_IN);
            NeighborB.routingTable.nodeMacPortMap.put(NeighborA.getNodeID(), NeighborB_InterfaceIn_InterfaceOut);
        }
        NeighborB.routingTable.ID_IDInterface2SimplexLink.put(new ID_IDInterface(NeighborA.getNodeID(), InterfaceNum), B_SimplexLink);
        return A_SimplexLink;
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



}

