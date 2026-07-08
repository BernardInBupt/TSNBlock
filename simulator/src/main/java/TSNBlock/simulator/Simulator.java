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

package TSNBlock.simulator;

import TSNBlock.node.node.End;
import TSNBlock.node.node.NetDev;
import TSNBlock.node.node.Node;
import TSNBlock.node.node.OuterEnd;
import TSNBlock.node.structure.Block;

import java.util.*;

import static TSNBlock.node.node.Node.NODE_MAP;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.settings.NetworkConfiguration.*;
import static TSNBlock.simulator.Main.*;
import static TSNBlock.simulator.Timer.getCurrentTime;


/**
 * The type Simulator is tasked with maintaining the list of simulated nodes and managing the
 * block interval. It observes and manages the arrival of new blocks at the simulation level.
 */
public class Simulator {


  /**
   * A list of nodes that will be used in a simulation.static关键字用于创建独立于类对象的静态变量，即它属于类本身而不是类的某个特定实例
   */
  public static final ArrayList<Node> SIMULATED_NODES = new ArrayList<>();//抽象类不能实例化，但是可以作为对象数组的元素
  public static final ArrayList<End> SIMULATED_ENDS = new ArrayList<>();
  public static final ArrayList<OuterEnd> SIMULATED_OUTER_ENDS = new ArrayList<>();
  public static final ArrayList<NetDev> SIMULATED_NET_DEVS = new ArrayList<>();
  // public static final Map<Integer,Node> SIMULATED_NODES_MAP = new HashMap<>();//请用NODE_MAP

  private static int SIMULATED_SENDMES_TIMES = 0;
  private static int SIMULATED_RESENDMES_TIMES = 0;
  public static int getSimulatedSendMesTimes() {
    return SIMULATED_SENDMES_TIMES;
  }
  public static void addSimulatedSendMesTimes() {
    SIMULATED_SENDMES_TIMES++;
  }
  public static void resetSimulatedSendMesTimes() {// 置零
    SIMULATED_SENDMES_TIMES = 0;
  }
  public static int getSimulatedResendMesTimes() {
    return SIMULATED_RESENDMES_TIMES;
  }
  public static void addSimulatedResendMesTimes() {
    addSimulatedSendMesTimes();
    SIMULATED_RESENDMES_TIMES++;
  }
  public static void resetSimulatedResendMesTimes() {// 置零
    SIMULATED_RESENDMES_TIMES = 0;
  }

  /**
   * The target block interval in milliseconds.
   */
  private static long targetInterval;


  /**
   * Get simulated nodes list.
   *
   * @return the array list
   */
  public static ArrayList<End> getSimulatedEnds() {
    return SIMULATED_ENDS;
  }
  public static ArrayList<OuterEnd> getSimulatedOuterEnds() {
    return SIMULATED_OUTER_ENDS;
  }
  public static ArrayList<Node> getSimulatedNodes() {
    return SIMULATED_NODES;
  }
  public static ArrayList<NetDev> getSimulatedHops() {
    return SIMULATED_NET_DEVS;
  }
  /**
   * Get target block interval.
   *
   * @return the target block interval in milliseconds
   */
  public static long getTargetInterval() {
    return targetInterval;
  }

  /**
   * Sets the target block interval.
   *
   * @param interval - block interval in milliseconds
   */
  public static void setTargetInterval(long interval) {
    targetInterval = interval;
  }

  /**
   * Add node to the list of simulated nodes.
   *
   * @param node the node
   */
  private static void addNode(Node node) {
    SIMULATED_NODES.add(node);
  }

  /**
   * Add node to the list of simulated nodes.
   *
   * @param end the node
   */
  public static void addEnd(End end) {
    SIMULATED_ENDS.add(end);
    addNode(end);
  }
  public static void addOuterEnd(OuterEnd outerEnd) {
    SIMULATED_OUTER_ENDS.add(outerEnd);
    addNode(outerEnd);
  }

  /**
   * Add node to the list of simulated nodes.
   *
   * @param netDev the node
   */
  public static void addHop(NetDev netDev) {
    SIMULATED_NET_DEVS.add(netDev);
    addNode(netDev);
  }
  // /**
  //  * initNodeMap.
  //  */
  // public static void initNodeMap() {
  //   if (!SIMULATED_NODES.isEmpty()) {
  //     for (Node node : SIMULATED_NODES) {
  //       SIMULATED_NODES_MAP.put(node.getNodeID(), node);
  //     }
  //   }
  // }


  /**
   * Remove node from the list of simulated nodes.
   *
   * @param node the node
   */
  public static void removeNode(Node node) {
    SIMULATED_ENDS.remove(node);
    if (Objects.equals(node.identify(), "End")){
      removeEnd((End) node);
    }else if(Objects.equals(node.identify(), "NetDev")){
      removeHop((NetDev) node);
    }else{
      DEBUGGER_TEXT_FILE.println("Error:Wrong node type");
    }
  }

  private static void removeEnd(End end) {
    SIMULATED_ENDS.remove(end);
  }
  private static void removeHop(NetDev netDev) {
    SIMULATED_NET_DEVS.remove(netDev);
  }

  /**
   * Clear node from the list of simulated nodes.
   */
  public static void clearNode() {
    SIMULATED_NODES.clear();
    SIMULATED_ENDS.clear();
    SIMULATED_OUTER_ENDS.clear();
    SIMULATED_NET_DEVS.clear();
    resetObservedBlockState();
    // SIMULATED_NODES_MAP.clear();
    NODE_MAP.clear();
  }
  // public static void clearEnd() {
  //   while(!SIMULATED_ENDS.isEmpty()){
  //     SIMULATED_ENDS.remove(0);
  //   }
  // }
  // public static void clearHop() {
  //   while(!SIMULATED_NET_DEVS.isEmpty()){
  //     SIMULATED_NET_DEVS.remove(0);
  //   }
  // }

  /**
   * Add node to the list of simulated nodes and immediately try to add the new node as a
   * neighbor to all simulated
   * nodes.
   *
   * @param end the node
   */
  @SuppressWarnings("unused")
  // public static void addNodeWithConnection(End end) {
  //   end.joinConsensus();
  //   addEnd(end);
  //   for (End existingEnd : SIMULATED_ENDS) {
  //     existingEnd.addNeighbor(end);
  //   }
  // }

  /**
   * A list of observed {@link Block} instances.
   */
  private static final ArrayList<Block> observedBlocks = new ArrayList<>();

  /**
   * A list of observed block propagation times. The map key represents the id of the node that
   * has seen the
   * block, the value represents the difference between the current time and the block minting
   * time, effectively
   * recording the absolute time it took for a node to witness the block.
   */
  private static final ArrayList<LinkedHashMap<Integer, Long>> observedPropagations =
          new ArrayList<>();

  /**
   * 清空传播观测缓存。
   * 这些缓存用于记录“某个区块在本轮仿真里被哪些节点观察到以及耗时多久”，
   * 如果 epoch 重启时不一起清空，就会把上一轮的区块对象和传播统计残留到下一轮。
   */
  public static void resetObservedBlockState() {
    observedBlocks.clear();
    observedPropagations.clear();
  }

  /**
   * 记录区块抵达节点的传播时间
   * Handle the arrival of a new block. For every observed block, propagation information is
   * updated, and for a new
   * block propagation information is created.
   *
   * @param block the block
   * @param end  the node
   */
  public static void arrivePoWBlock(Block block, End end) {
    // 记录区块抵达节点的传播时间

    // If block is already seen by any node
    if (observedBlocks.contains(block)) {
      // Get the propagation information for the current block
      LinkedHashMap<Integer, Long> propagation = observedPropagations.get(
              observedBlocks.indexOf(block)
      );

      // Update information for the new block
      propagation.put(end.getNodeID(), getCurrentTime() - block.getTime());
      // if(propagation.get(node.getNodeID())>5000){
      //   DEBUGGER_TEXT_FILE.println(propagation.get(node.getNodeID()));
      // }
    } else {
      // If the block has not been seen by any node and there is ||no memory|| allocated
      // TODO move magic number to constant
      if ((MEMORYSAVEMODE)&(observedBlocks.size() > 0)) {
        // After the observed blocks limit is reached, log and remove old blocks by FIFO principle
        // Now there is no limit
        // 孤块或者广播完成的块才打印
        if(observedPropagations.get(0).size()==NUM_OF_NODES ){
          printPropagation(observedBlocks.get(0), observedPropagations.get(0));
          observedBlocks.remove(0);
          observedPropagations.remove(0);
        }
        else if(observedBlocks.get(0).getHeight() < (block.getHeight()-5)){
          observedBlocks.remove(0);
          observedPropagations.remove(0);
        }

      }
      // If the block has not been seen by any node and there is additional memory
      // 记录该节点收到该区块的时间
      LinkedHashMap<Integer, Long> propagation = new LinkedHashMap<>();
      // propagation   (节点ID，该节点收到该区块的时间：区别于接受区块)
      // propagation.put(node.getNodeID(), getCurrentTime() - block.getTime());
      propagation.put(end.getNodeID(), getCurrentTime() - block.getTime());
      // Record the block as seen
      observedBlocks.add(block);
      // Record the propagation time
      observedPropagations.add(propagation);//propagation 存在该结构中，索引为区块对象地址
    }
  }
  /**
   * 记录区块抵达节点的传播时间
   * Handle the arrival of a new block. For every observed block, propagation information is
   * updated, and for a new
   * block propagation information is created.
   *
   * @param block the block
   * @param end  the node
   */
  public static void arrivePBFTBlock(Block block, End end) {
    // 记录区块抵达节点的传播时间

    // If block is already seen by any node
    if (observedBlocks.contains(block)) {
      // Get the propagation information for the current block
      LinkedHashMap<Integer, Long> propagation = observedPropagations.get(
              observedBlocks.indexOf(block)
      );

      // Update information for the new block
      propagation.put(end.getNodeID(), getCurrentTime() - block.getTime());
      // if(propagation.get(node.getNodeID())>5000){
      //   DEBUGGER_TEXT_FILE.println(propagation.get(node.getNodeID()));
      // }
    } else {
      // If the block has not been seen by any node and there is ||no memory|| allocated
      // TODO move magic number to constant
      if ((MEMORYSAVEMODE)&(observedBlocks.size() > 0)) {
        // After the observed blocks limit is reached, log and remove old blocks by FIFO principle
        // Now there is no limit
        // 孤块或者广播完成的块才打印
        if(observedPropagations.get(0).size()==NUM_OF_NODES ){
          printPropagation(observedBlocks.get(0), observedPropagations.get(0));
          observedBlocks.remove(0);
          observedPropagations.remove(0);
        }
        else if(observedBlocks.get(0).getHeight() < (block.getHeight()-5)){
          observedBlocks.remove(0);
          observedPropagations.remove(0);
        }

      }
      // If the block has not been seen by any node and there is additional memory
      // 记录该节点收到该区块的时间
      LinkedHashMap<Integer, Long> propagation = new LinkedHashMap<>();
      // propagation   (节点ID，该节点收到该区块的时间：区别于接受区块)
      // propagation.put(node.getNodeID(), getCurrentTime() - block.getTime());
      propagation.put(end.getNodeID(), getCurrentTime() - block.getTime());
      // Record the block as seen
      observedBlocks.add(block);
      // Record the propagation time
      observedPropagations.add(propagation);//propagation 存在该结构中，索引为区块对象地址
    }
  }

  /**
   * Print propagation information about the propagation of the provided block  in the format:
   *
   * <p><em>node_ID, propagation_time</em>
   *
   * <p><em>propagation_time</em>: The time from when the block of the block ID is generated to
   * when the
   * node of the <em>node_ID</em> is reached.
   *
   * @param block       the block
   * @param propagation the propagation of the provided block as a list of {@link End} IDs and
   *                    propagation times
   */
  public static void printPropagation(Block block, LinkedHashMap<Integer, Long> propagation) {
    if(!ANALYSEWHOLEPROPAGATION)
      return;
    // Print block and its height
//     PROPAGATION_TEXT_FILE.print(block + ":" + block.getHeight() + '\n');

    // TODO block does not have a toString method, what is printed here
    for (Map.Entry<Integer, Long> timeEntry : propagation.entrySet()) {
      PROPAGATION_TEXT_FILE.print(timeEntry.getKey() + "," + timeEntry.getValue() + '\n');
    }
    // PROPAGATION_TEXT_FILE.print('\n');
    PROPAGATION_TEXT_FILE.flush();

  }
  /**
   * Prints the currently active regions to outfile.
   */
  //TODO
  public static void  printNetProtocolSetting() {
    STATIC_JSON_FILE.print("{\"NetProtocolSetting\":[");
    STATIC_JSON_FILE.print("{");
    // 时间
    STATIC_JSON_FILE.print("\"TIMECONSTANT\":" + TIMECONSTANT );
    STATIC_JSON_FILE.print("\"MAKEVOTEPROCESSDURATION\":" + MAKEVOTEPROCESSDURATION );
    STATIC_JSON_FILE.print("\"NETDEVPROCESSDURATION\":" + NETDEVPROCESSDURATION );
//    STATIC_JSON_FILE.print("\"NETDEVOUTPUTDELAY\":" + NETDEVOUTPUTDELAY );
    STATIC_JSON_FILE.print("\"CYCLE\":" + CYCLE );
    STATIC_JSON_FILE.print("\"RTT\":" + RTT );
    STATIC_JSON_FILE.print("\"INTERVAL\":" + INTERVAL );
    STATIC_JSON_FILE.print("\"PBFTBLOCKINTERVAL\":" + PBFTBLOCKINTERVAL );
    STATIC_JSON_FILE.print("\"MESSAGESCHEDULEDMODE\":" + MESSAGESCHEDULEDMODE );
    // ALGO
    STATIC_JSON_FILE.print("\"ALGO\":" + ALGO + ",\n");
    STATIC_JSON_FILE.print("\"TABLE\":" + TABLE + ",\n");
    // NETDEV
    STATIC_JSON_FILE.print("\"BANDWIDTH\":" + BANDWIDTH + ",\n");
    STATIC_JSON_FILE.print("\"PORTQUEUESIZE\":" + PORTQUEUESIZE + ",\n");
    STATIC_JSON_FILE.print("\"PORTQUEUELENGTHLIMIT\":" + PORTQUEUELENGTHLIMIT + ",\n");
    STATIC_JSON_FILE.print("\"ENABLE_OUTPUTPORT_CONGESTION\":" + ENABLE_OUTPUTPORT_CONGESTION + ",\n");
    STATIC_JSON_FILE.print("\"ENABLE_INPUTPORT_CONGESTION\":" + ENABLE_INPUTPORT_CONGESTION + ",\n");
    // BlockChain
    STATIC_JSON_FILE.print("\"NUM_OF_NODES\":" + NUM_OF_NODES + ",\n");
    STATIC_JSON_FILE.print("\"BLOCK_STOP_HEIGHT\":" + BLOCK_STOP_HEIGHT + ",\n");
    STATIC_JSON_FILE.print("\"BLOCK_SIZE\":" + BLOCK_SIZE + ",\n");
    STATIC_JSON_FILE.print("\"DATA_SIZE_PP\":" + DATA_SIZE_PP + ",\n");
    STATIC_JSON_FILE.print("\"DATA_SIZE_P\":" + DATA_SIZE_P + ",\n");
    STATIC_JSON_FILE.print("\"DATA_SIZE_C\":" + DATA_SIZE_C + ",\n");
    // PoW
    STATIC_JSON_FILE.print("\"NOBANDWITTHREDUCTION\":" + NOBANDWITTHREDUCTION + ",\n");
    STATIC_JSON_FILE.print("\"NOEXTRA\":" + NOEXTRA + ",\n");
    STATIC_JSON_FILE.print("\"INSIST_NODE_RATE\":" + INSIST_NODE_RATE + ",\n");
    STATIC_JSON_FILE.print("\"GHOST_USE_MODE\":" + GHOST_USE_MODE + ",\n");
    STATIC_JSON_FILE.print("\"CBR_USAGE_RATE\":" + CBR_USAGE_RATE + ",\n");
    STATIC_JSON_FILE.print("\"CHURN_NODE_RATE\":" + CHURN_NODE_RATE + ",\n");
    STATIC_JSON_FILE.print("\"COMPACT_BLOCK_SIZE\":" + COMPACT_BLOCK_SIZE + ",\n");
    STATIC_JSON_FILE.print("\"CBR_FAILURE_RATE_FOR_CONTROL_NODE\":" + CBR_FAILURE_RATE_FOR_CONTROL_NODE + ",\n");
    STATIC_JSON_FILE.print("\"CBR_FAILURE_RATE_FOR_CHURN_NODE\":" + CBR_FAILURE_RATE_FOR_CHURN_NODE );
    STATIC_JSON_FILE.print("\"INSISTNUM\":" + INSISTNUM );
    // PreDiction
    STATIC_JSON_FILE.print("\"SLOTDURATION\":" + SlotDuration);

    // Net
    STATIC_JSON_FILE.print("\"DEGREE_DISTRIBUTION\":" + DEGREE_DISTRIBUTION_NAME );
    STATIC_JSON_FILE.print("}]}\n");
    STATIC_JSON_FILE.flush();
  }
  /**
   * Print propagation information about all blocks, internally relying on
   * {@link Simulator#printPropagation(Block, LinkedHashMap)}.
   */
  public static void printAllPropagation(ArrayList<Block> blockList) {
    for (int i = 0; i < observedBlocks.size(); i++) {
      printPropagation(observedBlocks.get(i), observedPropagations.get(i));
    }
  }
  /**
   * Print propagation information about all blocks, internally relying on
   * {@link Simulator#printPropagation(Block, LinkedHashMap)}.
   */
  public static void printAllPropagation(ArrayList<Block> blockList, Set<Block> orphans) {
    PROPAGATION_TEXT_FILE.print("printAllPropagation\n");
    for (Block b : blockList) {
      if (!orphans.contains(b)) {
        PROPAGATION_TEXT_FILE.print("onchain\n");
      }
      else {
        PROPAGATION_TEXT_FILE.print("orphan\n");
      }
      printPropagation(b, observedPropagations.get(observedBlocks.indexOf(b)));
    }

   // for (int i = 0; i < observedBlocks.size(); i++) {
   //   printPropagation(observedBlocks.get(i), observedPropagations.get(i));
   // }
  }
}
