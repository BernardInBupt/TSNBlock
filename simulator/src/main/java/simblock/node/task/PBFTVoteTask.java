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

import simblock.node.block.DataBlock;
import simblock.node.node.ElectEnd;
import simblock.node.block.Block;
import simblock.node.transaction.Transaction;

import static simblock.simulator.Timer.getCurrentTime;

/**
 * The type Mining task.
 */
public class PBFTVoteTask extends AbstractMessageTask {
  /**
   * The {@link Block} that is sent.
   */
  private final DataBlock block;

  /**
   * The block message sending delay in milliseconds.
   */
  private final Integer phase;

  /**
   * Instantiates a new Mining task.
   *
   * @param from
   * @param to
   * @param block       the parent
   * @param delay       the OSI—delay
   */
  public PBFTVoteTask(ElectEnd from, ElectEnd to, Block block, Transaction transaction, long delay, Integer phase) {
    super(from,to);
    this.block = block;
    this.phase = phase;
  }
  @Override
  public void run() {
    super.run();
  }
}
