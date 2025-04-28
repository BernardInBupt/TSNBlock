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

import simblock.node.node.Node;

import static simblock.node.node.BENetDev.DebugSet2;
import static simblock.node.node.BENetDev.DebugSet3;

/**
 * The type Abstract message task.
 */
public class Scheduled_NetDev_de_CQF_QueueTask extends AbstractScheduledTask implements Comparable<Scheduled_NetDev_de_CQF_QueueTask> {
  public final AbstractMessageTask messageTask;
  public final boolean OddCycleTransFlag;
  public final boolean PreemtingFlag;// 调试用 是否是拥塞调度包
  /**
   * Instantiates a new Abstract message task.
   *
   * @param scheduledNode ; 被安排的节点
   */
  public Scheduled_NetDev_de_CQF_QueueTask(Node scheduledNode, Integer Duration, long scheduledTime,boolean OddCycleTransFlag, AbstractMessageTask messageTask,boolean PreemtingFlag) {
    super(scheduledNode, Duration, scheduledTime);
    this.messageTask = messageTask;
    this.OddCycleTransFlag = OddCycleTransFlag;
    this.PreemtingFlag = PreemtingFlag;
    if(this.messageTask.from.getNodeID()==1 && this.messageTask.to.getNodeID()==2){
      DebugSet3.add(this.messageTask.FragmentNo);
    }
  }


  public void run(){
    super.run();
  }

  @Override
  public int compareTo(Scheduled_NetDev_de_CQF_QueueTask o) {
    return (int) (this.scheduledTime - o.scheduledTime);
  }
}