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

package TSNBlock.node.routing;

import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
import TSNBlock.node.node.Node;

import java.util.Set;

import static TSNBlock.settings.SimulationConfiguration.PeerMPTCPMode;
import static TSNBlock.simulator.Simulator.getSimulatedEnds;

/**
 * The implementation of the {@link AbstractRoutingTable} representing the Bitcoin core routing
 * table.
 */
@SuppressWarnings("unused")
public class PBFTCoreTable extends EndRoutingTable {





  /**
   * Instantiates a new Bitcoin core table.
   *
   * @param selfNode the self node
   */
  public PBFTCoreTable(End selfNode) {
    super(selfNode);
  }


  /**
   * Gets all known outbound and inbound nodes.
   *
   * @return a list of known neighbors
   */
  public Set<End> getPeers() {
    return super.peers;
  }

  /**
   * Initializes a new BitcoinCore routing table. From a pool of
   * all available nodes, choose candidates at random and
   * fill the table using the allowed outbound connections
   * amount.
   */
  //TODO this should be done using the bootstrap node
  public void initPeerTable() {
    for (End end : getSimulatedEnds()) {
      peers.addAll(getSimulatedEnds());// 强制转换，并添加到新列表
    }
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
    if (node == getSelfNode()) {
      return false;
    } else{
      peers.add(node);
      // if(PeerMPTCPMode){
      //   this.TCPs.put(node.getNodeID(), new MPTCP((End) this.selfNode, node));
      // }else{
      //   this.TCPs.put(node.getNodeID(), new TCP((End) this.selfNode, node));
      // }
      return true;
    }
  }

  @Override
  public boolean removePeer(End node) {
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
    return false;
  }



}
