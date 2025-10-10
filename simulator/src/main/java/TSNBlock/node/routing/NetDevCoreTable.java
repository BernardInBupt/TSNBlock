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

import TSNBlock.node.node.End;
import TSNBlock.node.node.NetDev;
import TSNBlock.node.node.Node;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static TSNBlock.settings.SimulationConfiguration.PORTQUEUESIZE;

/**
 * The implementation of the {@link AbstractRoutingTable} representing the Bitcoin core routing
 * table.
 */
public class NetDevCoreTable extends AbstractRoutingTable {
  public void initNodeMacPortMap() {
  //   // int index = 1;
  //   // for(Node node:getNeighbors()){
  //   //   if(Objects.equals(node.identify(), "End")){
  //   //     if(index < PORTQUEUESIZE){
  //   //       nodeMacPortMap.put(node.getNodeID(), index);
  //   //     }
  //   //     else{
  //   //       nodeMacPortMap.put(node.getNodeID(), 1+(index%(PORTQUEUESIZE -1)));
  //   //       System.out.println("ERROR Out of INPUTPORTQUEUESIZE");
  //   //     }
  //   //     index ++;
  //   //   }else if(Objects.equals(node.identify(), "NetDev")){
  //   //     nodeMacPortMap.put(node.getNodeID(), 0);
  //   //   }else if(Objects.equals(node.identify(), "Node")){
  //   //     System.out.println("ERROR:Node " + node.getNodeID() + " is a Node");
  //   //   }
  //   // }
  //   // int index = 0;
  //   // int NetDevIndex = 0;
  //   // for(Node node:getNeighbors()){
  //   //   if(Objects.equals(node.identify(), "NetDev")){
  //   //     if(NetDevIndex < PORTQUEUESIZE-1){
  //   //       nodeMacPortMap.put(node.getNodeID(), NetDevIndex);
  //   //       NetDevIndex ++;
  //   //       index++;
  //   //     }
  //   //     else{
  //   //       nodeMacPortMap.put(node.getNodeID(), (NetDevIndex%(PORTQUEUESIZE -1)));
  //   //       System.out.println("ERROR Out of INPUTPORTQUEUESIZE");
  //   //       NetDevIndex++;
  //   //       index = PORTQUEUESIZE-1;
  //   //     }
  //   //   }
  //   // }
  //   // for(Node node:getNeighbors()){
  //   //   if(Objects.equals(node.identify(), "End")){
  //   //     if(index < PORTQUEUESIZE){
  //   //       nodeMacPortMap.put(node.getNodeID(), index);
  //   //     }
  //   //     else{
  //   //       nodeMacPortMap.put(node.getNodeID(), 1+(index%(PORTQUEUESIZE -1)));
  //   //       System.out.println("ERROR Out of INPUTPORTQUEUESIZE");
  //   //     }
  //   //     index++;
  //   //   }
  //   // }
  //   int index = 0;
  //   for(Node node:getNeighbors()){
  //     if(index < PORTQUEUESIZE){
  //     }
  //     else{
  //       index = index%PORTQUEUESIZE;
  //       System.out.println("ERROR Out of INPUTPORTQUEUESIZE");
  //     }
  //     if(Objects.equals(node.identify(), "End")){
  //       nodeMacPortMap.put(node.getNodeID(), index);
  //     }else if(Objects.equals(node.identify(), "NetDev")){
  //       nodeMacPortMap.put(node.getNodeID(), index);
  //     }
  //     index ++;
  //   }
  }
  /**
   * Instantiates a new Bitcoin core table.
   *
   * @param selfNode the self node
   */
  public NetDevCoreTable(NetDev selfNode) {
    super(selfNode);
  }
  public Set<End> getPeers() {
    return null;
  }
}
