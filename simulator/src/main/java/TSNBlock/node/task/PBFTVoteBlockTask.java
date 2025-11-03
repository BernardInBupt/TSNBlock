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
import TSNBlock.node.node.ElectEnd;

import static TSNBlock.settings.SimulationConfiguration.*;

/**
 * The type Mining task.
 */
public class PBFTVoteBlockTask extends PBFTVoteTask {
  public Block getBlock() {
    return block;
  }

  /**
   * The {@link Block} that is sent.
   */
  private final Block block;

  /**
   * Instantiates a new Mining task.
   *
   * @param from
   * @param to
   * @param block       the parent
   * @param processDuration       the process Duration
   */
  public PBFTVoteBlockTask(ElectEnd from, ElectEnd to, int Payload, Block block, Integer processDuration, Integer phase, long RaiseTime, SP PeerSP, SPLabel AllocatedSPLabel) {
    super(from, to, Payload, block, processDuration, phase, RaiseTime, AllocatedSPLabel);
    this.block = block;
    if(PeerSP==null){
      this.MessageSP = null;
    }else{
      this.MessageSP = PeerSP.clone();
    }
  }
  @Override
  public void run() {
    super.run();
  }
}
