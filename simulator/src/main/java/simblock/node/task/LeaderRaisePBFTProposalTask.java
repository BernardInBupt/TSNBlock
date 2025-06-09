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

package simblock.node.task;

import simblock.node.consensus.PBFT;
import simblock.node.node.*;
import simblock.node.structure.Block;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static simblock.node.node.BENetDev.*;
import static simblock.node.node.Node.NODE_MAP;
import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Main.DebugSetMap;
import static simblock.simulator.Timer.*;

/**
 * The type Abstract message task.
 */
public class LeaderRaisePBFTProposalTask extends AbstractScheduledTask {
  public static int  Height = -1;
  public static final long  PBFTBlockInterval = PBFTBLOCKINTERVAL;
  public final long  LeaderRaiseTime;
  /**
   * Instantiates a new Abstract message task.
   *
   * @param scheduledNode ; 被安排的节点
   */
  public LeaderRaisePBFTProposalTask(Node scheduledNode, Integer Duration, long scheduledTime, long LeaderRaiseTime) {
    super(scheduledNode, Duration, scheduledTime);
    this.LeaderRaiseTime = LeaderRaiseTime;
  }

  public void run(){
    // *测试节点* //
    if(DeBug_SET){
      // --- 2. 打印所有内层 Set 的大小 ---
      System.out.println("\n--- Print DebugSetMap Size ---");
      // 遍历第一层 Map (键是 Integer, 值是 Map<Integer, Set<Integer>>)
      for (Map.Entry<Integer, Map<Integer, Set<Integer>>> outerEntry : DebugSetMap.entrySet()) {
        Integer phaseId = outerEntry.getKey(); // 获取阶段ID
        Map<Integer, Set<Integer>> middleMap = outerEntry.getValue(); // 获取第二层 Map

        // 遍历第二层 Map (键是 Integer, 值是 Set<Integer>)
        for (Map.Entry<Integer, Set<Integer>> innerEntry : middleMap.entrySet()) {
          Integer groupId = innerEntry.getKey(); // 获取分组ID
          Set<Integer> debugSet = innerEntry.getValue(); // 获取内层 Set

          // 打印当前 Set 的键（阶段ID, 分组ID）和它的大小
          System.out.println("Phase ID: " + phaseId + ", Group ID: " + groupId + " -> Set Size: " + debugSet.size());
          innerEntry.getValue().clear();
        }
      }
    }


    //
    // // 计算对称差集
    // Set<Integer> symmetricDifference = new HashSet<>(DebugSet1);
    // symmetricDifference.addAll(DebugSet1);      // 先合并A和B
    // Set<Integer> intersection = new HashSet<>(DebugSet2);
    // intersection.retainAll(DebugSet2);          // 找出交集
    // symmetricDifference.removeAll(intersection); // 移除交集，保留差异
    //
    // System.out.println("Difference:" + symmetricDifference);
    if(((End)this.scheduledNode).getBlock().getHeight() < END_BLOCK_HEIGHT){
      if(Height == ((End)this.scheduledNode).getBlock().getHeight()){
        System.out.println("Error Consensus");
      }
      Height = ((End)this.scheduledNode).getBlock().getHeight();
      System.out.println("Height:" + ((End)this.scheduledNode).getBlock().getHeight());

      super.run();
      long LeaderRaiseTime = getCurrentTime()+PBFTBlockInterval;
      if(MESSAGESCHEDULEDMODE){
        LeaderRaiseTime = (getCurrentTime()+PBFTBlockInterval) + (CYCLE-((getCurrentTime()+PBFTBlockInterval)%CYCLE));
        putTaskAbsoluteTime(new LeaderRaisePBFTProposalTask(this.getScheduledNode(), 0, getCurrentTime(), LeaderRaiseTime), LeaderRaiseTime);
        if((LeaderRaiseTime)%CYCLE != 0){
          System.out.println("CYCLE ERROR");
        }
        // System.out.println("LeaderRaiseTime:" + (((getCurrentTime()-getCurrentTime()%PBFTBlockInterval+PBFTBlockInterval) + (CYCLE-((getCurrentTime()+PBFTBlockInterval)%CYCLE)))));
      }else{
        putTaskAbsoluteTime(new LeaderRaisePBFTProposalTask(this.getScheduledNode(), 0, getCurrentTime(), LeaderRaiseTime),LeaderRaiseTime);
      }
    }
  }

  /**
   * 将一个 Set 的元素按顺序打印
   * @param set 要打印的 Set
   */
  public static void printSortedSet(Set<Integer> set) {
    // 将 HashSet 的元素添加到 TreeSet，TreeSet 会自动排序
    TreeSet<Integer> sortedSet = new TreeSet<>(set);

    // 遍历排序后的 TreeSet 并打印
    for (Integer element : sortedSet) {
      System.out.println(element);
    }
  }
}