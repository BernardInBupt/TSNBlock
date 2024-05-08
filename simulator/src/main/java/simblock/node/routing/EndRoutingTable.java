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

import simblock.node.node.End;
import simblock.node.node.Node;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static simblock.simulator.Main.OUT_JSON_FILE;
import static simblock.simulator.Timer.getCurrentTime;

/**
 * An abstraction of the a routing table used by a {@link Node}.
 */
public abstract class EndRoutingTable extends AbstractRoutingTable {
  /**
   * Instantiates a new Abstract routing table.
   *
   * @param selfEnd the self node
   */
  public EndRoutingTable(End selfEnd) {
      super(selfEnd);
  }

  /**
   * Gets neighbors.
   *
   * @return the neighbors
   */
  public abstract ArrayList<End> getPeers();

  /**
   * Add a neighbor to the list of neighbors.
   *
   * @param node the node
   * @return the success state of the operation
   */
  public abstract boolean addPeer(End node);

  /**
   * Remove the neighbor from the list of neighbors.
   *
   * @param node the node
   * @return the success state of the operation
   */
  public abstract boolean removePeer(Node node);

  /**
   * Add inbound boolean.
   *
   * @param from the from
   * @return the boolean
   */
  //TODO possibly incoming requests - just the hook I need
  public boolean addInbound(Node from) {
    return false;
  }

  /**
   * Remove inbound boolean.
   *
   * @param from the from
   * @return the boolean
   */
  //TODO possibly incoming requests - just the hook I need
  public boolean removeInbound(Node from) {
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
}
