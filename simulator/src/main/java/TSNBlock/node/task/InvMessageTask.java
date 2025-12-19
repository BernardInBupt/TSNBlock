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

import TSNBlock.node.node.MiningEnd;
import TSNBlock.node.structure.Block;

/**
 * The type Inv message task, allows a node to advertise its knowledge of a block.
 */
// Bitcoin protocol Wiki: https://en.bitcoin.it/wiki/Protocol_documentation#inv
public class InvMessageTask extends AbstractMessageTask {

  /**
   * Block to be advertised.
   */
  private final Block block;

  /**
   * Block to be advertised.
   */
  private final long processInterval;

  /**
   * Get the message delay with regards to respective regions.
   *
   * @return the message sending interval
   */
  @Override
  public long getDuration() {
    long latency = super.getDuration();
    // Add 10 milliseconds here, why?
    //TODO
    return latency + this.processInterval;
  }

  /**
   * Instantiates a new Inv message task.
   *
   * @param from  the sender
   * @param to    the receiver
   * @param block the block to be advertised
   */
  public InvMessageTask(MiningEnd from, MiningEnd to, Block block, long processInterval) {
    super(from, to, 1460, null);
    this.block = block;
    this.processInterval = processInterval;
  }

  /**
   * Gets block.
   *
   * @return the block
   */
  public Block getBlock() {
    return this.block;
  }

}
