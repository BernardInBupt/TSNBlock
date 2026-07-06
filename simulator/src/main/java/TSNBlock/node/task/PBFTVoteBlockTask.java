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

import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.Block;
import TSNBlock.node.node.PBFTEnd;

import static TSNBlock.settings.SimulationConfiguration.*;

/**
 * PBFT 区块投票任务。
 * pre-prepare/prepare/commit 三个阶段都通过该任务携带区块在网络中传播。
 */
public class PBFTVoteBlockTask extends PBFTVoteTask {
  public Block getBlock() {
    return block;
  }

  // 实际传播和计票的区块对象。
  private final Block block;

  /**
   * Instantiates a new PBFT block vote task.
   *
   * @param from
   * @param to
   * @param block       the parent
   * @param processDuration       the process Duration
   */
  public PBFTVoteBlockTask(PBFTEnd from, PBFTEnd to, int Payload, Block block, Integer processDuration, Integer phase, long RaiseTime, SP PeerSP, SPLabel AllocatedSPLabel) {
    super(from, to, Payload, block, processDuration, phase, RaiseTime, AllocatedSPLabel, PeerSP);
    this.block = block;

  }
  @Override
  public void run() {
    super.run();
  }
}
