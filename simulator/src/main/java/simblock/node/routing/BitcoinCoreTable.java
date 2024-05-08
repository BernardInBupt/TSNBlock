/*
 * Copyright 2019 Distributed Systems Group
 *
 * <p>Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package simblock.node.routing;

import static simblock.simulator.Simulator.getSimulatedEnds;

import java.util.ArrayList;
import java.util.Collections;

import simblock.node.node.End;
import simblock.node.node.Node;

/**
 * The implementation of the {@link AbstractRoutingTable} representing the Bitcoin core routing
 * table.
 */
@SuppressWarnings("unused")
public class BitcoinCoreTable extends EndRoutingTable {

  /**
   * The list of outbound connections.
   */
  private final ArrayList<End> outbound = new ArrayList<>();

  /**
   * The list of inbound connections.
   */
  private final ArrayList<End> inbound = new ArrayList<>();

  /**
   * Instantiates a new Bitcoin core table.
   *
   * @param selfNode the self node
   */
  public BitcoinCoreTable(End selfNode) {
    super(selfNode);
  }


  /**
   * Gets all known outbound and inbound nodes.
   *
   * @return a list of known neighbors
   */
  public ArrayList<End> getPeers() {
    ArrayList<End> peers = new ArrayList<>();
    peers.addAll(outbound);
    peers.addAll(inbound);
    return peers;
  }

  /**
   * Adds the provided node to the list of outbound connections of self node.The provided node
   * will not be added if it is the self node, it exists as an outbound connection of the self node,
   * it exists as an inbound connection of the self node or the self node does not allow for
   * additional outbound connections. Otherwise, the self node will add the provided node to the
   * list of outbound connections and the provided node will add the self node to the list of
   * inbound connections.
   *
   * @param node the node to be connected to the self node.
   * @return the success state
   */
  public boolean addPeer(End node) {
    if (node == getSelfNode() || this.outbound.contains(node) || this.inbound.contains(
            node) || this.outbound.size() >= this.getNumConnection()) {
      return false;
    } else if (this.outbound.add(node) && node.getRoutingTable().addInbound(getSelfNode())) {
      printAddLink(node);
      return true;
    } else {
      return false;
    }
  }
  @Override
  public boolean removePeer(Node node) {
    return false;
  }

  /**
   * Initializes a new BitcoinCore routing table. From a pool of
   * all available nodes, choose candidates at random and
   * fill the table using the allowed outbound connections
   * amount.
   */
  //TODO this should be done using the bootstrap node
  public void initTable() {
    ArrayList<Integer> candidates = new ArrayList<>();
    for (int i = 0; i < getSimulatedEnds().size(); i++) {
      candidates.add(i);
    }
    Collections.shuffle(candidates);
    for (int candidate : candidates) {
      if (this.outbound.size() < this.getNumConnection()) {
        this.addPeer(getSimulatedEnds().get(candidate));
      } else {
        break;
      }
    }
  }

  @Override
  public ArrayList<Node> getNeighbors() {
    return null;
  }

  @Override
  public boolean addNeighbor(Node node) {
    return false;
  }


  /**
   * Remove the provided node from the list of outbound connections of the self node and the
   * self node from the list inbound connections from the provided node.
   *
   * @param node the node to be disconnected from the self node.
   * @return the success state of the operation
   */
  public boolean removeNeighbor(Node node) {
    if (this.outbound.remove(node) && node.getRoutingTable().removeInbound(getSelfNode())) {
      printRemoveLink(node);
      return true;
    }
    return false;
  }

  /**
   * Adds the provided node as an inbound connection.
   *
   * @param from the node to be added as an inbound connection
   * @return the success state of the operation
   */
  public boolean addInbound(End from) {
    if (this.inbound.add(from)) {
      printAddLink(from);
      return true;
    }
    return false;
  }

  /**
   * Removes the provided node as an inbound connection.
   *
   * @param from the node to be removed as an inbound connection
   * @return the success state of the operation
   */
  public boolean removeInbound(End from) {
    if (this.inbound.remove(from)) {
      printRemoveLink(from);
      return true;
    }
    return false;
  }
}
