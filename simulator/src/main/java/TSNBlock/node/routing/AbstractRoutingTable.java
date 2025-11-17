/*
 * Copyright 2019 Distributed Systems Group
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package TSNBlock.node.routing;

import java.util.*;

import TSNBlock.node.node.End;
import TSNBlock.node.node.Node;
import TSNBlock.simulator.Simulator;
import TSNBlock.math.FloydWarshallWithPath;
import static TSNBlock.settings.SimulationConfiguration.INF;
import static TSNBlock.simulator.Main.OUT_JSON_FILE;
import static TSNBlock.simulator.Main.ROUTING_TEXT_FILE;
import static TSNBlock.simulator.Timer.getCurrentTime;

/**
 * An abstraction of the a routing table used by a {@link Node}.
 */
public abstract class AbstractRoutingTable {
  public Map<Integer, Map<Integer, InterfaceIn_InterfaceOut>> nodeMacPortMap = new HashMap<>();// ID-InterfacePriority-InterfaceIn_InterfaceOut
  public Map<ID_IDInterface, SimplexLink> ID_IDInterface2SimplexLink = new HashMap<ID_IDInterface, SimplexLink>();// ID to Interface
  // 接入的节点InterfaceIn与提供接入的交换机的InterfaceOut的标识组
  public static class InterfaceIn_InterfaceOut { //
    public int InterfaceIn;
    public int InterfaceOut;
    public InterfaceIn_InterfaceOut(int InterfaceIn, int InterfaceOut) {
      this.InterfaceIn = InterfaceIn;
      this.InterfaceOut = InterfaceOut;
    }
  }
  // (ID, IDInterface)接入的节点id与接入节点Interface的标识组
  public static class ID_IDInterface{ //
    public int ID;
    public int Interface;
    public ID_IDInterface(int ID, int Interface){
      this.ID = ID;
      this.Interface = Interface;
    }

    @Override
    public boolean equals(Object o) {
      // 如果是同一个对象，直接返回 true
      if (this == o) return true;
      // 如果是不同类型的对象，返回 false
      if (o == null || getClass() != o.getClass()) return false;
      ID_IDInterface that = (ID_IDInterface) o;
      // 比较字段
      return ID == that.ID && Interface == that.Interface;
    }

    @Override
    public int hashCode() {
      // 使用字段的哈希码组合生成哈希值
      return Objects.hash(ID, Interface);
    }
    public String toString() {
      return "{" +
              this.ID +
              ":" + this.Interface +
              '}';
    }
  }
  final Node selfNode;
  private int numConnection = 8;
  /**
   * This TO NODE LinkDelay
   * TODO private设计
   */
  private final Set<Node> neighbors = new HashSet<>();
  public final Map<Node, Integer> LinkDelayN2N = new HashMap<>();
  /**
   * STATIC NODE TO NODE LinkDelay
   * 键是nodeId
   */
  public static int[][] distanceGraph;

  public static int[][] next;
  /**
   * Instantiates a new Abstract routing table.
   *
   * @param selfNode the self node
   */
  public AbstractRoutingTable(Node selfNode) {
    this.selfNode = selfNode;
  }

  /**
   * Gets self node.
   *
   * @return the self node
   */
  protected Node getSelfNode() {
    return selfNode;
  }

  /**
   * Sets the number of possible active connections.
   *
   * @param numConnection the n connection
   */
  public void setNumConnection(int numConnection) {
    this.numConnection = numConnection;
  }

  /**
   * Gets the number of possible active connections.
   *
   * @return the connection
   */
  public int getNumConnection() {
    return this.numConnection;
  }



  /**
   * Gets neighbors.
   *
   * @return the neighbors
   */
  public Set<Node> getNeighbors() {
    return neighbors;
  };

  /**
   * Add a neighbor to the list of neighbors.
   *
   * @param newNeighbor the newNeighbor
   * @return the success state of the operation
   */
  public boolean addNeighbor(Node newNeighbor){
    if(!neighbors.contains(newNeighbor)){
      neighbors.add(newNeighbor);
      return true;
    }else{
      return false;
    }
  };
  public void setLinkDelay(Node node, int delay) {
    this.LinkDelayN2N.put(node, delay);
  }

  /**
   * Remove the provided node from the connections from the provided node.
   *
   * @param node the node to be disconnected from the self node.
   * @return the success state of the operation
   */
  public boolean removeNeighbor(Node node) {
    if (neighbors.contains(node)) {
      neighbors.remove(node);
      return true;
    }
    return false;
  }


  //TODO add example
  void printAddLink(Node endNode) {
    OUT_JSON_FILE.print("{");
    OUT_JSON_FILE.print("\"kind\":\"add-link\",");
    OUT_JSON_FILE.print("\"content\":{");
    OUT_JSON_FILE.print("\"timestamp\":" + getCurrentTime() + ",");
    OUT_JSON_FILE.print("\"begin-node-id\":" + getSelfNode().getNodeID() + ",");
    OUT_JSON_FILE.print("\"end-node-id\":" + endNode.getNodeID());
    OUT_JSON_FILE.print("}");
    OUT_JSON_FILE.print("},");
    OUT_JSON_FILE.flush();
  }

  //TODO add example
  void printRemoveLink(Node endNode) {
    OUT_JSON_FILE.print("{");
    OUT_JSON_FILE.print("\"kind\":\"remove-link\",");
    OUT_JSON_FILE.print("\"content\":{");
    OUT_JSON_FILE.print("\"timestamp\":" + getCurrentTime() + ",");
    OUT_JSON_FILE.print("\"begin-node-id\":" + getSelfNode().getNodeID() + ",");
    OUT_JSON_FILE.print("\"end-node-id\":" + endNode.getNodeID());
    OUT_JSON_FILE.print("}");
    OUT_JSON_FILE.print("},");
    OUT_JSON_FILE.flush();
  }

  public abstract Set<End>  getPeers();
  public static int getDistance(Node from, Node to) {
    // long latency = getLatency(this.from.getRegionID(), this.to.getRegionID());
    // Add 10 milliseconds here, why?
    // NodeID 以1开始
    return distanceGraph[from.getNodeID()-1][to.getNodeID()-1];
  }
  public static int getDistance(int prevNextDevID, int nextNextDevID ) {
    // long latency = getLatency(this.from.getRegionID(), this.to.getRegionID());
    // Add 10 milliseconds here, why?
    // NodeID 以1开始
    return distanceGraph[prevNextDevID-1][nextNextDevID-1];
  }
  // 得到下一跳节点的ID
  public static int getIdOfNext(int from, int to) {
    return next[from - 1][to - 1] + 1;
  }
  /**
   * Create distanceGraph,next.
   */
  public static void createRoutingTable(int size) {
    // 初始化距离矩阵和路径矩阵
    distanceGraph = new int[size][size];
    next = new int[size][size];
    for (int i = 0; i < size; i++) {
      for (int j = 0; j < size; j++) {
        distanceGraph[i][j] = INF;
        next[i][j] = -1;
      }
    }
  }
  /**
   * build  distanceGraph,next.
   */
  public static void initRoutingTable() {
    int size = Simulator.getSimulatedNodes().size();
    createRoutingTable(size);
    for(Node node : Simulator.getSimulatedNodes()) {
      for(Node neighbor : node.getNeighbors()) {
        // System.out.println("A:"+node.getNodeID() +"B:"+ neighbor.getNodeID() + NODE_MAP.get(neighbor.getNodeID()));
        distanceGraph[node.getNodeID()-1][neighbor.getNodeID()-1] = node.getRoutingTable().LinkDelayN2N.get(neighbor);
      }
    }
    for (int i = 0; i < size; i++) {
      for (int j = 0; j < size; j++) {
        if (distanceGraph[i][j] != INF && i != j) {
          next[i][j] = j;
        }
      }
    }
    FloydWarshallWithPath.floydWarshallWithPath(distanceGraph, size, next, ROUTING_TEXT_FILE);
  }

  public void joinRoutingTable() {
  }
}
