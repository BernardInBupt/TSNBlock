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

import static simblock.node.routing.AbstractRoutingTable.distanceGraph;
import static simblock.node.routing.AbstractRoutingTable.getDistance;
import static simblock.simulator.Network.getLatency;

import simblock.node.node.End;

/**
 * The type Abstract message task.
 */
public abstract class AbstractMessageTask implements Task {
  /**
   * The sending entity.
   */
  private final End from;
  /**
   * The receiving entity.
   */
  private final End to;

  /**
   * Instantiates a new Abstract message task.
   *
   * @param from the sending entity
   * @param to   the receiving entity
   */
  public AbstractMessageTask(End from, End to) {
    this.from = from;
    this.to = to;
  }

  /**
   * Get the sending node.
   *
   * @return the <em>from</em> node
   */
  public End getFrom() {
    return this.from;
  }

  /**
   * Get the message delay with regards to respective regions.
   *
   * @return the message sending interval
   */
  public long getDuration() {
    // long latency = getLatency(this.from.getRegionID(), this.to.getRegionID());
    // Add 10 milliseconds here, why?
    return getDistance(from,to);
  }

  /**
   * Get the receiving node.
   *
   * @return the <em>to</em> node
   */
  public End getTo() {
    return this.to;
  }

  /**
   * Receive message at the <em>to</em> side.
   */
  public void run() {
    this.to.receiveMessage(this);
  }

}