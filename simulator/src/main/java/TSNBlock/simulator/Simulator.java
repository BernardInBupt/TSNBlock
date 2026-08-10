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
    // 这份 static 输出既服务人工排查，也服务 Python 可视化脚本恢复“本轮运行时真的生效了什么配置”。
    // 因此这里优先保证两件事：
    // 1. 关键运行期字段都能被稳定写出，尤其是会被 ExperimentA / ExperimentB 临时覆写的值；
    // 2. 格式尽量保持为合法 JSON，避免脚本只能靠脆弱的字符串拼接去猜字段边界。
    STATIC_JSON_FILE.println("{\"NetProtocolSetting\":[{");
    // 时间 / 调度基础参数
    STATIC_JSON_FILE.println("\"TIMECONSTANT\":" + TIMECONSTANT + ",");
    STATIC_JSON_FILE.println("\"MAKEVOTEPROCESSDURATION\":" + MAKEVOTEPROCESSDURATION + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_PROCESSING_BASELINE_LABEL\":\""
            + CONSENSUS_PROCESSING_BASELINE_LABEL + "\",");
    STATIC_JSON_FILE.println("\"CONSENSUS_PROCESSING_LINEAR_SCALE\":" + CONSENSUS_PROCESSING_LINEAR_SCALE + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_PROCESSING_CONSTANT_SCALE\":" + CONSENSUS_PROCESSING_CONSTANT_SCALE + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME\":" + CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME\":" + CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME\":" + CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME\":" + CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_LEADER_BUILD_QC_BASE_TIME\":" + CONSENSUS_LEADER_BUILD_QC_BASE_TIME + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME\":" + CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_REPLICA_COMMIT_EXECUTE_BASE_TIME\":" + CONSENSUS_REPLICA_COMMIT_EXECUTE_BASE_TIME + ",");
    STATIC_JSON_FILE.println("\"CONSENSUS_REPLICA_COMMIT_EXECUTE_PER_TX_TIME\":" + CONSENSUS_REPLICA_COMMIT_EXECUTE_PER_TX_TIME + ",");
    STATIC_JSON_FILE.println("\"PBFT_REPLICA_PROCESS_VOTE_BASE_TIME\":" + PBFT_REPLICA_PROCESS_VOTE_BASE_TIME + ",");
    STATIC_JSON_FILE.println("\"NETDEVPROCESSDURATION\":" + NETDEVPROCESSDURATION + ",");
    STATIC_JSON_FILE.println("\"CYCLE\":" + CYCLE + ",");
    STATIC_JSON_FILE.println("\"RTT\":" + RTT + ",");
    STATIC_JSON_FILE.println("\"INTERVAL\":" + INTERVAL + ",");
    STATIC_JSON_FILE.println("\"PBFTBLOCKINTERVAL\":" + PBFTBLOCKINTERVAL + ",");
    STATIC_JSON_FILE.println("\"MESSAGESCHEDULEDMODE\":" + MESSAGESCHEDULEDMODE + ",");
    // 协议 / 拓扑
    STATIC_JSON_FILE.println("\"ALGO\":\"" + ALGO + "\",");
    STATIC_JSON_FILE.println("\"TABLE\":\"" + TABLE + "\",");
    STATIC_JSON_FILE.println("\"NETWORK_TOPOLOGY\":\"" + Network_Topology + "\",");
    STATIC_JSON_FILE.println("\"SELECTED_BFT_EXPERIMENT_PROFILE\":\"" + SELECTED_BFT_EXPERIMENT_PROFILE + "\",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_RUN_SEED\":" + EXPERIMENT_RUN_SEED + ",");
    STATIC_JSON_FILE.println("\"STUDY_RUN_TAG\":\"" + STUDY_RUN_TAG.replace("\"", "_") + "\",");
    STATIC_JSON_FILE.println("\"STUDY_OUTPUT_DIR\":\"" + STUDY_OUTPUT_DIR.replace("\\", "\\\\").replace("\"", "_") + "\",");
    STATIC_JSON_FILE.println("\"PeerMPTCPMode\":" + PeerMPTCPMode + ",");
    STATIC_JSON_FILE.println("\"ENABLE_TCP_SEND_WINDOW_CONSTRAINT\":" + ENABLE_TCP_SEND_WINDOW_CONSTRAINT + ",");
    STATIC_JSON_FILE.println("\"CWND_DEFAULT\":" + CWND_DEFAULT + ",");
    // 网络设备
    STATIC_JSON_FILE.println("\"BANDWIDTH\":" + BANDWIDTH + ",");
    STATIC_JSON_FILE.println("\"PORTQUEUESIZE\":" + PORTQUEUESIZE + ",");
    STATIC_JSON_FILE.println("\"PORTQUEUELENGTHLIMIT\":" + PORTQUEUELENGTHLIMIT + ",");
    STATIC_JSON_FILE.println("\"ENABLE_OUTPUTPORT_CONGESTION\":" + ENABLE_OUTPUTPORT_CONGESTION + ",");
    STATIC_JSON_FILE.println("\"ENABLE_INPUTPORT_CONGESTION\":" + ENABLE_INPUTPORT_CONGESTION + ",");
    // 区块链 / 共识
    STATIC_JSON_FILE.println("\"NUM_OF_NODES\":" + NUM_OF_NODES + ",");
    STATIC_JSON_FILE.println("\"ISS_PARALLEL_LEADER_COUNT\":" + ISS_PARALLEL_LEADER_COUNT + ",");
    STATIC_JSON_FILE.println("\"ISS_SEGMENT_SIZE\":" + ISS_SEGMENT_SIZE + ",");
    STATIC_JSON_FILE.println("\"ISS_BUCKET_COUNT\":" + ISS_BUCKET_COUNT + ",");
    STATIC_JSON_FILE.println("\"OLGR_PARALLEL_LEADER_COUNT\":" + OLGR_PARALLEL_LEADER_COUNT + ",");
    STATIC_JSON_FILE.println("\"OLGR_YEAR_SIZE\":" + OLGR_YEAR_SIZE + ",");
    STATIC_JSON_FILE.println("\"OLGR_TAIL_DUMMY_LENGTH\":" + OLGR_TAIL_DUMMY_LENGTH + ",");
    STATIC_JSON_FILE.println("\"OLGR_BUCKET_COUNT\":" + OLGR_BUCKET_COUNT + ",");
    STATIC_JSON_FILE.println("\"OLGR_MODE\":\"" + OLGR_MODE + "\",");
    STATIC_JSON_FILE.println("\"OLGR_TS_BUCKET_ID\":" + OLGR_TS_BUCKET_ID + ",");
    STATIC_JSON_FILE.println("\"OLGR_NORMAL_BUCKET_COUNT\":" + OLGR_NORMAL_BUCKET_COUNT + ",");
    STATIC_JSON_FILE.println("\"OLGR_TS_QUOTA_DUMMY_ENABLED\":"
            + (OLGR_MODE == TSNBlock.node.node.protocol.OLGRBFTMode.TS) + ",");
    STATIC_JSON_FILE.println("\"OLGR_TS_QUOTA_DUMMY_MAX_COUNT\":" + OLGR_TS_QUOTA_DUMMY_MAX_COUNT + ",");
    STATIC_JSON_FILE.println("\"OLGR_DYNAMIC_MEMBERSHIP_ENABLED\":"
            + OLGR_DYNAMIC_MEMBERSHIP_ENABLED + ",");
    STATIC_JSON_FILE.println("\"OLGR_DYNAMIC_LEADER_IDS\":\"" + OLGR_DYNAMIC_LEADER_IDS + "\",");
    STATIC_JSON_FILE.println("\"OLGR_RESOLVED_DYNAMIC_LEADER_IDS\":\"" + resolvedOlgrDynamicLeaderIds() + "\",");
    STATIC_JSON_FILE.println("\"OLGR_SCALE_UP_TRANSACTION_THRESHOLD\":" + OLGR_SCALE_UP_TRANSACTION_THRESHOLD + ",");
    STATIC_JSON_FILE.println("\"MAX_TRANSACTIONS_PER_BLOCK\":" + MAX_TRANSACTIONS_PER_BLOCK + ",");
    STATIC_JSON_FILE.println("\"OLGR_SCALE_DOWN_TRANSACTION_THRESHOLD\":" + OLGR_SCALE_DOWN_TRANSACTION_THRESHOLD + ",");
    STATIC_JSON_FILE.println("\"OLGR_SCALE_DOWN_NORMAL_BLOCK_THRESHOLD_EXCLUSIVE\":"
            + OLGR_SCALE_DOWN_NORMAL_BLOCK_THRESHOLD_EXCLUSIVE + ",");
    STATIC_JSON_FILE.println("\"OLGR_SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER\":"
            + OLGR_SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER + ",");
    STATIC_JSON_FILE.println("\"OLGR_SCALE_DOWN_CONSECUTIVE_YEARS\":"
            + OLGR_SCALE_DOWN_CONSECUTIVE_YEARS + ",");
    STATIC_JSON_FILE.println("\"OLGR_MEMBERSHIP_COOLDOWN_YEARS\":" + OLGR_MEMBERSHIP_COOLDOWN_YEARS + ",");
    // static.json 是启动快照；运行中变化后的 P/version/event count 由成员事件和诊断 CSV 输出。
    STATIC_JSON_FILE.println("\"OLGR_DEFAULT_PARALLEL_LEADERS\":" + OLGR_PARALLEL_LEADER_COUNT + ",");
    STATIC_JSON_FILE.println("\"OLGR_CURRENT_REAL_LEADERS_AT_START\":" + OLGR_PARALLEL_LEADER_COUNT + ",");
    STATIC_JSON_FILE.println("\"OLGR_CURRENT_BARRIER_MEMBERS_AT_START\":" + OLGR_PARALLEL_LEADER_COUNT + ",");
    STATIC_JSON_FILE.println("\"OLGR_MEMBERSHIP_VERSION_AT_START\":0,");
    STATIC_JSON_FILE.println("\"OLGR_DYNAMIC_EVENT_COUNT_AT_START\":0,");
    STATIC_JSON_FILE.println("\"OLGR_SEGMENT_PROGRESS_TIMEOUT\":" + OLGR_SEGMENT_PROGRESS_TIMEOUT + ",");
    STATIC_JSON_FILE.println("\"BLOCK_STOP_HEIGHT\":" + BLOCK_STOP_HEIGHT + ",");
    STATIC_JSON_FILE.println("\"BFT_STOP_TIME\":" + BFT_STOP_TIME + ",");
    STATIC_JSON_FILE.println("\"ENABLE_BFT_STOP_BY_TIME\":" + ENABLE_BFT_STOP_BY_TIME + ",");
    STATIC_JSON_FILE.println("\"ENABLE_BFT_STOP_BY_HEIGHT\":" + ENABLE_BFT_STOP_BY_HEIGHT + ",");
    STATIC_JSON_FILE.println("\"ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT\":"
            + ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_FULL_BLOCK_QC_TARGET\":" + EXPERIMENT_C_FULL_BLOCK_QC_TARGET + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_CYCLE_INTERVAL\":" + EXPERIMENT_C_CYCLE_INTERVAL + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_LOAD_STEP_TENTHS\":" + EXPERIMENT_C_LOAD_STEP_TENTHS + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_BASE_TOTAL_TX_PER_SEC\":"
            + EXPERIMENT_C_BASE_TOTAL_TX_PER_SEC + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_BASE_RATE_PER_FLOW_BEFORE_SCALE\":"
            + EXPERIMENT_C_BASE_RATE_PER_FLOW_BEFORE_SCALE + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_UNIFORM_RATE_PER_FLOW_TX_PER_SEC\":"
            + EXPERIMENT_C_UNIFORM_RATE_PER_FLOW_TX_PER_SEC + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_ACTIVE\":" + ExperimentCLoadController.isActive() + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_COMPLETED_CYCLES_AT_START\":"
            + ExperimentCLoadController.completedCycles() + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_FULL_BLOCK_QC_COUNT_AT_START\":"
            + ExperimentCLoadController.fullBlockQcCount() + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_C_INITIAL_LOAD_MULTIPLIER_XBASE\":\""
            + ExperimentCLoadController.formattedCurrentMultiplier() + "\",");
    STATIC_JSON_FILE.println("\"BLOCK_SIZE\":" + BLOCK_SIZE + ",");
    STATIC_JSON_FILE.println("\"DATA_SIZE_PP\":" + DATA_SIZE_PP + ",");
    STATIC_JSON_FILE.println("\"DATA_SIZE_P\":" + DATA_SIZE_P + ",");
    STATIC_JSON_FILE.println("\"DATA_SIZE_C\":" + DATA_SIZE_C + ",");
    STATIC_JSON_FILE.println("\"BLOCK_CONSENSUS_MODE\":\"" + Block_Consensus_Mode + "\",");
    STATIC_JSON_FILE.println("\"BEST_EFFORT_WAIT_MIN_TRANSACTIONS\":" + BEST_EFFORT_WAIT_MIN_TRANSACTIONS + ",");
    STATIC_JSON_FILE.println("\"BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME\":" + BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME + ",");
    // TimeSensitive latency uses a completed background execution event, not QC or logical finality.
    STATIC_JSON_FILE.println("\"TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US\":"
            + TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US + ",");
    STATIC_JSON_FILE.println("\"TIME_SENSITIVE_LATENCY_INTERVAL_COUNT\":"
            + TIME_SENSITIVE_LATENCY_INTERVAL_COUNT + ",");
    STATIC_JSON_FILE.println("\"TIME_SENSITIVE_ON_CHAIN_TIME_POLICY\":\"FIRST_REPLICA_COMMIT_EXECUTE_COMPLETION\",");
    STATIC_JSON_FILE.println("\"TIME_SENSITIVE_LATENCY_INTERVAL_ATTRIBUTION\":\"GENERATION_TIME\",");
    STATIC_JSON_FILE.println("\"TIME_SENSITIVE_CUMULATIVE_POLICY\":\"FULL_LATENCY_WHEN_STRICTLY_ABOVE_THRESHOLD\",");
    // ExperimentA / ExperimentB 会在运行前临时覆写这组时变流量参数。
    // 因此必须把“本轮生效值”写出来，而不是只依赖源码默认值，否则可视化脚本会把旧窗口误套到新实验上。
    STATIC_JSON_FILE.println("\"ENABLE_BACKGROUND_TRAFFIC\":" + ENABLE_BACKGROUND_TRAFFIC + ",");
    STATIC_JSON_FILE.println("\"ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC\":" + ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC + ",");
    STATIC_JSON_FILE.println("\"BACKGROUND_TRAFFIC_FLOW_COUNT\":" + BACKGROUND_TRAFFIC_FLOW_COUNT + ",");
    STATIC_JSON_FILE.println("\"BLOCKCHAIN_TRANSACTION_FLOW_COUNT\":" + BLOCKCHAIN_TRANSACTION_FLOW_COUNT + ",");
    STATIC_JSON_FILE.println("\"BACKGROUND_TRAFFIC_START_TIME\":" + BACKGROUND_TRAFFIC_START_TIME + ",");
    STATIC_JSON_FILE.println("\"BACKGROUND_TRAFFIC_STABLE_TIME\":" + BACKGROUND_TRAFFIC_STABLE_TIME + ",");
    STATIC_JSON_FILE.println("\"BACKGROUND_TRAFFIC_PEAK_TIME\":" + BACKGROUND_TRAFFIC_PEAK_TIME + ",");
    STATIC_JSON_FILE.println("\"BACKGROUND_TRAFFIC_RETURN_TIME\":" + BACKGROUND_TRAFFIC_RETURN_TIME + ",");
    STATIC_JSON_FILE.println("\"BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME\":" + BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME + ",");
    STATIC_JSON_FILE.println("\"BACKGROUND_TRAFFIC_END_TIME\":" + BACKGROUND_TRAFFIC_END_TIME + ",");
    STATIC_JSON_FILE.println("\"BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW\":" + BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW + ",");
    STATIC_JSON_FILE.println("\"BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW\":" + BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW + ",");
    STATIC_JSON_FILE.println("\"TRANSACTION_LOAD_BASELINE_RATE_RATIO\":" + TRANSACTION_LOAD_BASELINE_RATE_RATIO + ",");
    STATIC_JSON_FILE.println("\"EXPERIMENT_B_TRANSACTION_LOAD_MULTIPLIER\":" + EXPERIMENT_B_TRANSACTION_LOAD_MULTIPLIER + ",");
    STATIC_JSON_FILE.println("\"BLOCKCHAIN_TRANSACTION_RATE_RATIO\":" + BLOCKCHAIN_TRANSACTION_RATE_RATIO + ",");
    STATIC_JSON_FILE.println("\"BLOCKCHAIN_TRANSACTION_BATCH_BROADCAST_INTERVAL\":" + BLOCKCHAIN_TRANSACTION_BATCH_BROADCAST_INTERVAL + ",");
    // 其余历史配置继续保留，避免已有分析链路丢字段。
    STATIC_JSON_FILE.println("\"NOBANDWITTHREDUCTION\":" + NOBANDWITTHREDUCTION + ",");
    STATIC_JSON_FILE.println("\"NOEXTRA\":" + NOEXTRA + ",");
    STATIC_JSON_FILE.println("\"INSIST_NODE_RATE\":" + INSIST_NODE_RATE + ",");
    STATIC_JSON_FILE.println("\"GHOST_USE_MODE\":" + GHOST_USE_MODE + ",");
    STATIC_JSON_FILE.println("\"CBR_USAGE_RATE\":" + CBR_USAGE_RATE + ",");
    STATIC_JSON_FILE.println("\"CHURN_NODE_RATE\":" + CHURN_NODE_RATE + ",");
    STATIC_JSON_FILE.println("\"COMPACT_BLOCK_SIZE\":" + COMPACT_BLOCK_SIZE + ",");
    STATIC_JSON_FILE.println("\"CBR_FAILURE_RATE_FOR_CONTROL_NODE\":" + CBR_FAILURE_RATE_FOR_CONTROL_NODE + ",");
    STATIC_JSON_FILE.println("\"CBR_FAILURE_RATE_FOR_CHURN_NODE\":" + CBR_FAILURE_RATE_FOR_CHURN_NODE + ",");
    STATIC_JSON_FILE.println("\"INSISTNUM\":" + INSISTNUM + ",");
    STATIC_JSON_FILE.println("\"SLOTDURATION\":" + SlotDuration + ",");
    STATIC_JSON_FILE.println("\"DEGREE_DISTRIBUTION\":\"" + DEGREE_DISTRIBUTION_NAME + "\"");
    STATIC_JSON_FILE.println("}]}\n");
    STATIC_JSON_FILE.flush();
  }

  /** 把空候选配置展开成实际的 defaultP+1..NUM_OF_NODES，便于只看 static.json 也能复现实验。 */
  private static String resolvedOlgrDynamicLeaderIds() {
    if (!OLGR_DYNAMIC_MEMBERSHIP_ENABLED) {
      return "";
    }
    if (OLGR_DYNAMIC_LEADER_IDS != null && !OLGR_DYNAMIC_LEADER_IDS.isBlank()) {
      return OLGR_DYNAMIC_LEADER_IDS;
    }
    StringBuilder owners = new StringBuilder();
    for (int ownerId = OLGR_PARALLEL_LEADER_COUNT + 1; ownerId <= NUM_OF_NODES; ownerId++) {
      if (owners.length() > 0) {
        owners.append(',');
      }
      owners.append(ownerId);
    }
    return owners.toString();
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
