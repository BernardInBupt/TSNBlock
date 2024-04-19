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

import simblock.node.Node;
import simblock.node.block.Block;
import simblock.node.block.ProofOfWorkBlock;
import simblock.node.transaction.Transaction;

import java.math.BigInteger;

import static simblock.simulator.Main.GENESIS_SIZE;
import static simblock.simulator.Main.currentBlockHeight;
import static simblock.simulator.Network.getLatency;
import static simblock.simulator.Timer.getCurrentTime;

/**
 * The type Mining task.
 */
public class PBFTVoteTask extends AbstractMessageTask {
  /**
   * The {@link Block} that is sent.
   */
  private final Block block;
  /**
   * The block message sending delay in milliseconds.
   */
  private final Transaction transaction;
  /**
   * The block message sending delay in milliseconds.
   */
  private final long interval;

  /**
   * The block message sending delay in milliseconds.
   */
  private final Node from;

  /**
   * The block message sending delay in milliseconds.
   */
  private final Node to;
  /**
   * Instantiates a new Mining task.
   *
   * @param from
   * @param to
   * @param block       the parent
   * @param delay       the OSI—delay
   */
  //TODO how is the difficulty expressed and used here?
  public PBFTVoteTask(Node from, Node to, Block block,Transaction transaction, long delay) {
    super(from,to);
    this.from = from;
    this.to = to;
    this.block = block;
    this.transaction = transaction;
    this.interval = super.getInterval() + delay;
  }
  @Override
  public long getInterval() {
    return this.interval;
  }
  @Override
  public void run() {
    super.run();
    switch (this.to.PBFTMap.get(this.transaction))
    {
      case 1://request
        this.to.PBFTMap.put(this.transaction, 2);
        break;
      case 2://preprepare
        this.to.PBFTMap.replace(this.transaction, 3);
        break;
      case 3://prepare
        this.to.PBFTMap.replace(this.transaction, 4);
        break;
      case 4://commit
        this.to.PBFTMap.remove(this.transaction);
        break;
    }
    transaction.propagationFinished = getCurrentTime();
  }
}
