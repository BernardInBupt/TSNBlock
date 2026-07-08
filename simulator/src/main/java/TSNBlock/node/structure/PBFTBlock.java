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

package TSNBlock.node.structure;

import TSNBlock.node.node.PBFTEnd;

import java.util.Set;

import static TSNBlock.simulator.Main.GENESIS_SIZE;

/**
 * PBFT 区块结构。
 * 区块由 PBFTEnd 提案，随后通过 pre-prepare/prepare/commit 三阶段确认。
 */
public class PBFTBlock extends Block {
  /**
   * The parent {@link Block}.
   */
  private final PBFTBlock parent;

  /**
   * Instantiates a new PBFT block.
   * @param parent     the parent
   * @param proposer     the minter
   * @param time       the time
   * @param size       the Block size
   * @param Txns the Transactions
   */
  public PBFTBlock(PBFTBlock parent, PBFTEnd proposer, long time, long size, Set<Transaction> Txns) {
    super(parent, proposer, time, size, Txns);
    this.parent = parent;
  }


  /**
   * Generates the PBFT genesis block.
   */
  public static PBFTBlock genesisBlock(PBFTEnd proposer) {
    return new PBFTBlock(null, proposer, 0, GENESIS_SIZE, null);
  }

  /**
   * Get parent block.
   *
   * @return the block
   */
  public PBFTBlock getParent() {    return this.parent;  }
}


