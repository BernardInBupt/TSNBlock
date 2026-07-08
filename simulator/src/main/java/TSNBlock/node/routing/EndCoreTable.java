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

import TSNBlock.network.protocol.MPLS.LSP;
import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.ElectEnd;
import TSNBlock.node.node.End;
import TSNBlock.node.node.NetDev;
import TSNBlock.node.node.Node;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static TSNBlock.network.protocol.MPLS.LSP_HBW;
import static TSNBlock.network.protocol.MPLS.LSP_TS;
import static TSNBlock.node.node.Node.NODE_MAP;
import static TSNBlock.node.task.AbstractMessageTask.getNextRouteNodeID;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Simulator.getSimulatedEnds;

/**
 * 共识终端节点使用的核心路由表。
 * PBFT、HotStuff、ISS-HotStuff 共享这套路由初始化和 MPTCP/LSP 选择逻辑。
 * 候选/非候选 LSP 仅服务 PBFT；HotStuff/ISS-HotStuff 节点的候选标记固定为 false。
 */
@SuppressWarnings("unused")
public class EndCoreTable extends EndRoutingTable {
  /**
   * Instantiates a new end core table.
   *
   * @param selfNode the self node
   */
  public EndCoreTable(End selfNode) {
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
   * Initializes a new end routing table. From a pool of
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
    if(!peers.contains(node)){
      if (node == getSelfNode()) {
        return false;
      } else{
        peers.add(node);
        putTcpConnection(node);
        return true;
      }
    }else{
      return false;
    }


  }

  /**
   * 建立只用于普通背景流量的 TCP 连接，不加入 peers，避免共识广播发送给 OuterEnd。
   */
  public boolean addTrafficPeer(End node) {
    if (node == getSelfNode()) {
      return false;
    }
    putTcpConnection(node);
    return true;
  }

  private void putTcpConnection(End node) {
    if (this.TCPs.containsKey(node.getNodeID())) {
      return;
    }
    if(PeerMPTCPMode){
      Map<SPLabel, SP> SPUnits= new HashMap<SPLabel, SP>();
      LSP TS_LSP = null;
      LSP HBW_LSP = null;

      boolean selfCandidate = isCandidateEnd((End) this.selfNode);
      boolean peerCandidate = isCandidateEnd(node);
      if(selfCandidate && !peerCandidate){
        // PBFT 候选网到内网(1,KeyLAN_PairLAN)。OuterEnd 与 HotStuff/ISS-HotStuff 均视为非候选端。
        TS_LSP = LSP_TS.get(1);
        HBW_LSP = LSP_HBW.get(1);
      }
      if(!selfCandidate && peerCandidate){
        // 内网到 PBFT 候选网(2,PairLAN_KeyLAN)。
        TS_LSP = LSP_TS.get(2);
        HBW_LSP = LSP_HBW.get(2);
      }
      SPLabel BE_SPLabel = null;

      for(SimplexLinkLabel a_SimplexLinkLabel:((End) this.selfNode).EndSimplexLinkLabel.values()){
        int SenderInterface = a_SimplexLinkLabel.SenderInterface;

        SPLabel a_SPLabel = new SPLabel(a_SimplexLinkLabel.SenderPort , Basic_LSP_ReceiverPort, SenderInterface);
        SP A_SP = null;
        SPUnits.put(a_SPLabel, A_SP);
        if(a_SimplexLinkLabel.SenderPort == MPTCP_Start_Port){
          BE_SPLabel = a_SPLabel;
        }
        a_SPLabel = new SPLabel(a_SimplexLinkLabel.SenderPort , TS_LSP_ReceiverPort, SenderInterface);// TS
        A_SP = new SP();
        if (TS_LSP != null) {
          End SendEnd = (End) this.selfNode;
          End ReceiveEnd = node;
          NetDev LSP_Start_Hop = (NetDev) NODE_MAP.get(TS_LSP.LSP.getFirst());
          NetDev LSP_Last_Hop = (NetDev) NODE_MAP.get(TS_LSP.LSP.getLast());
          int NextNodeID = getNextRouteNodeID(SendEnd.getNodeID(), LSP_Start_Hop.getNodeID());
          while (NextNodeID != LSP_Start_Hop.getNodeID()){
            A_SP.SwitchingPath.add(NextNodeID);
            NextNodeID = getNextRouteNodeID(NextNodeID, LSP_Start_Hop.getNodeID());
          }
          A_SP.SwitchingPath.addAll(TS_LSP.LSP);
          NextNodeID = getNextRouteNodeID(LSP_Last_Hop.getNodeID(), ReceiveEnd.getNodeID());
          while (NextNodeID != ReceiveEnd.getNodeID()){
            A_SP.SwitchingPath.add(NextNodeID);
            NextNodeID = getNextRouteNodeID(NextNodeID, ReceiveEnd.getNodeID());
          }
          A_SP.SwitchingPath.add(NextNodeID);
          SPUnits.put(a_SPLabel, A_SP);
        }

        a_SPLabel = new SPLabel(a_SimplexLinkLabel.SenderPort , HBW_LSP_ReceiverPort, SenderInterface);// HBW
        A_SP = new SP();
        if (HBW_LSP != null) {
          End SendEnd = (End) this.selfNode;
          End ReceiveEnd = node;
          NetDev LSP_Start_Hop = (NetDev) NODE_MAP.get(HBW_LSP.LSP.getFirst());
          NetDev LSP_Last_Hop = (NetDev) NODE_MAP.get(HBW_LSP.LSP.getLast());
          int NextNodeID = getNextRouteNodeID(SendEnd.getNodeID(), LSP_Start_Hop.getNodeID());
          while (NextNodeID != LSP_Start_Hop.getNodeID()){
            A_SP.SwitchingPath.add(NextNodeID);
            NextNodeID = getNextRouteNodeID(NextNodeID, LSP_Start_Hop.getNodeID());
          }
          A_SP.SwitchingPath.addAll(HBW_LSP.LSP);
          NextNodeID = getNextRouteNodeID(LSP_Last_Hop.getNodeID(), ReceiveEnd.getNodeID());
          while (NextNodeID != ReceiveEnd.getNodeID()){
            A_SP.SwitchingPath.add(NextNodeID);
            NextNodeID = getNextRouteNodeID(NextNodeID, ReceiveEnd.getNodeID());
          }
          A_SP.SwitchingPath.add(NextNodeID);
          SPUnits.put(a_SPLabel, A_SP);
        }
      }
      if(BE_SPLabel != null){
        this.TCPs.put(node.getNodeID(), new MPTCP((End) this.selfNode, node, SPUnits, BE_SPLabel));
      }
      else {
        throw new IllegalArgumentException("BE_SPLabel 没有正常初始化");
      }
    }else{
      this.TCPs.put(node.getNodeID(), new TCP((End) this.selfNode, node));
    }
  }

  private boolean isCandidateEnd(End end) {
    return end instanceof ElectEnd && ((ElectEnd) end).isCandidateNode();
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
