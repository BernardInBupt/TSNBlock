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

import simblock.node.node.End;
import simblock.node.node.MiningEnd;

import java.math.BigInteger;

import static simblock.simulator.Main.GENESIS_SIZE;
import static simblock.simulator.Simulator.getSimulatedEnds;
import static simblock.simulator.Simulator.getTargetInterval;

/**
 * The type Proof of work GhostBlock.
 */
public class PoW_GHOSTBlock extends ProofOfWorkBlock {
  /**
   * Unique uncleA.
   */
  private final Block uncleA;
  /**
   * Unique uncleB.
   */
  private final Block uncleB;

  /**
   * The parent {@link Block}.
   */
  private final PoW_GHOSTBlock parent;

  /**
   * Instantiates a new Proof of work PoWGhostBlock.
   * @param parent     the parent
   * @param minter     the minter
   * @param time       the time
   * @param size       the Block size
   * @param difficulty the difficulty
   * @param uncleA the uncleA
   * @param uncleB the uncleB
   */
  public PoW_GHOSTBlock(PoW_GHOSTBlock parent, MiningEnd minter, long time, long size, BigInteger difficulty, Block uncleA, Block uncleB) {
    super(parent, minter, size, time, difficulty);
    this.parent = parent;
    this.uncleA = uncleA;
    this.uncleB = uncleB;
  }


  /**
   * Generates the genesis block, gets the total mining power and adjusts the difficulty of the
   * next block accordingly.
   * @override
   * @param minter the minter
   * @return the genesis block
   */
  public static PoW_GHOSTBlock genesisBlock(MiningEnd minter) {
    long totalMiningPower = 0;
    //TODO 总量不变时提前计算
    for (End miningEnd : getSimulatedEnds()) {
      totalMiningPower += ((MiningEnd)miningEnd).getMiningPower();
    }
    genesisNextDifficulty = BigInteger.valueOf(totalMiningPower * getTargetInterval());
    return new PoW_GHOSTBlock(null, minter, 0, GENESIS_SIZE, BigInteger.ZERO, null, null);
  }
  /**
   * Gets the block uncleA.
   *
   * @return the uncleA
   */
  public Block getUncleA() {    return this.uncleA;  }
  /**
   * Gets the block uncleB.
   *
   * @return the uncleB
   */
  public Block getUncleB() {    return this.uncleB;  }
  /**
   * Get parent block.
   *
   * @return the block
   */
  public PoW_GHOSTBlock getParent() {    return this.parent;  }
}


