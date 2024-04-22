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

import java.util.List;

import static simblock.simulator.Network.getLatency;

/**
 * The type Abstract message task.
 */
public abstract class AbstractDNMessageTask implements Task {
  /**
   * The sending entity.
   */
  private final Node from;
  /**
   * The receiving entity.
   */
  private final List<Node>  toList;


  /**
   * Instantiates a new Abstract message task.
   *
   * @param from the sending entity
   * @param toList   the receiving entity
   */
  public AbstractDNMessageTask(Node from, List<Node> toList) {
      this.from = from;
      this.toList = toList;
  }

  /**
   * Get the sending node.
   *
   * @return the <em>from</em> node
   */
  public Node getFrom() {
    return this.from;
  }
  /**
   * Get the receiving node.
   *
   * @return the <em>to</em> node
   */
  public Node getTo() {
    return this.toList.get(0);
  }
  /**
   * Get the receiving node.
   *
   * @return the <em>to</em> node
   */
  public List<Node> getToList() {
    return this.toList;
  }
  /**
   * Get the message delay with regards to respective regions.
   *
   * @return the message sending interval
   */
  public long getDuration() {
    long latency = getLatency(this.from.getRegionID(), this.toList.get(0).getRegionID());
    // Add 10 milliseconds here, why?
    return latency;
  }
  /**
   * Receive message at the <em>to</em> side.
   */
  public void run() {
    // this.toList.get(0).receiveDNMessage(this);
    // putTask(new AbstractDNMessageTask(this.toList.get(0),this.toList));
  }

}