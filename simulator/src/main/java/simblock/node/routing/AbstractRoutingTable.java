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

package simblock.node.routing;

import java.util.*;

import simblock.node.node.End;
import simblock.node.node.Node;
import simblock.simulator.Simulator;
import simblock.node.FloydWarshallWithPath;


import static simblock.settings.SimulationConfiguration.INF;
import static simblock.simulator.Main.OUT_JSON_FILE;
import static simblock.simulator.Main.ROUTING_TEXT_FILE;
import static simblock.simulator.Timer.getCurrentTime;

/**
 * An abstraction of the a routing table used by a {@link Node}.
 */
public abstract class AbstractRoutingTable {
  private final Node selfEnd;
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
  public static int distanceGraph_Node(Node from, Node to) {
    return distanceGraph[from.getNodeID()-1][to.getNodeID()-1];
  };
  public static int[][] next;
  /**
   * Instantiates a new Abstract routing table.
   *
   * @param selfEnd the self node
   */
  public AbstractRoutingTable(Node selfEnd) {
    this.selfEnd = selfEnd;
  }

  /**
   * Gets self node.
   *
   * @return the self node
   */
  protected Node getSelfNode() {
    return selfEnd;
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
   * @param node the node
   * @return the success state of the operation
   */
  public boolean addNeighbor(Node node){
    if(!neighbors.contains(node)){
      neighbors.add(node);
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
      if(Objects.equals(node.identify(), "NetDev")){
        // DEBUGGER_TEXT_FILE.println("NetDev");
        for(Node neighbor : node.getNeighbors()) {
          distanceGraph[node.getNodeID()-1][neighbor.getNodeID()-1] = node.getRoutingTable().LinkDelayN2N.get(neighbor);
        }
        ((NetDevCoreTable)node.getRoutingTable()).initNodeMacPortMap();
      }
      else if(Objects.equals(node.identify(), "End")){
        // DEBUGGER_TEXT_FILE.println("End");
        for(Node neighbor : node.getNeighbors()) {
          distanceGraph[node.getNodeID()-1][neighbor.getNodeID()-1] = node.getRoutingTable().LinkDelayN2N.get(neighbor);
        }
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
