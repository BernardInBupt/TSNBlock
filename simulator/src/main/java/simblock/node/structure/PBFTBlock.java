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

package simblock.node.structure;

import simblock.node.node.ElectEnd;

import java.util.Set;

import static simblock.simulator.Main.GENESIS_SIZE;
import static simblock.simulator.Simulator.getSimulatedEnds;

/**
 * The type Proof of work GhostBlock.
 */
public class PBFTBlock extends Block {
  /**
   * The parent {@link Block}.
   */
  private final PBFTBlock parent;

  /**
   * Instantiates a new Proof of work PoWGhostBlock.
   * @param parent     the parent
   * @param proposer     the minter
   * @param time       the time
   * @param size       the Block size
   * @param Txns the Transactions
   */
  public PBFTBlock(PBFTBlock parent, ElectEnd proposer, long time, long size, Set<Transaction> Txns) {
    super(parent, proposer, size, time);
    this.parent = parent;
  }


  /**
   * Generates the genesis block, gets the total mining power and adjusts the difficulty of the
   * next block accordingly.
   * @override
   * @param proposer the proposer
   * @return the genesis block
   */
  public static PBFTBlock genesisBlock(ElectEnd proposer) {
    return new PBFTBlock(null, proposer, 0, GENESIS_SIZE, null);
  }

  /**
   * Get parent block.
   *
   * @return the block
   */
  public PBFTBlock getParent() {    return this.parent;  }
}


