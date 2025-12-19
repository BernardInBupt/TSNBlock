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

package TSNBlock.node.task;

import TSNBlock.node.node.Node;

/**
 * The type Abstract message task.
 */
public abstract class AbstractScheduledTask extends Task {

  /**
   * The sending entity.
   */
  public final Node scheduledNode;
  /**
   * The sending entity.
   */
  // TODO 没有用
  // Scheduled_NetDev_de_CQF_QueueTask
  public final Integer Duration;//从现在Current到执行时间的时间
  public final long scheduledTime;// 现在是执行时间 TODO 开始时间

  /**
   * Instantiates a new Abstract message task.
   * @param scheduledNode  被安排的节点
   * @param Duration 任务的消耗时间
   * @param scheduledTime 安排任务的时间，属于任务的发布时间不是执行时间
   */
  public AbstractScheduledTask(Node scheduledNode, Integer Duration, long scheduledTime) {
    super(scheduledNode);
    this.scheduledNode = scheduledNode;
    this.Duration = Duration;
    this.scheduledTime = scheduledTime;
  }

  /**
   * Get the scheduled node.
   *
   * @return the <em>scheduledNode</em> node
   */
  public Node getScheduledNode() {
    return scheduledNode;
  }

  /**
   * Get the message delay with regards to respective regions.
   *
   * @return the message sending interval
   */
  public long getDuration() {
    return this.Duration;
  }

  /**
   * Receive message at the <em>to</em> side.
   */
  public void run() {
    this.selfNode.doSchedule(this);
  }

}