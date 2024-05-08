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

import simblock.node.node.End;
import simblock.node.node.Node;

import java.time.Duration;

import static simblock.simulator.Network.getLatency;

/**
 * The type Abstract message task.
 */
public abstract class AbstractScheduledTask implements Task {

  /**
   * The sending entity.
   */
  private final Node scheduledNode;

  /**
   * The sending entity.
   */
  private final Integer scheduledDuration;

  /**
   * Instantiates a new Abstract message task.
   *
   * @param scheduledNode ; 被安排的节点
   */
  public AbstractScheduledTask(Node scheduledNode, Integer scheduledDuration) {
    this.scheduledNode = scheduledNode;
    this.scheduledDuration = scheduledDuration;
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
    return this.scheduledDuration;
  }

  /**
   * Receive message at the <em>to</em> side.
   */
  public void run() {
    this.scheduledNode.doSchedule(this);
  }

}