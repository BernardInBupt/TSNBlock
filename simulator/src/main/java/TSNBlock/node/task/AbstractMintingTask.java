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

import static TSNBlock.simulator.Main.BLOCK_TEXT_FILE;

/**
 * The type Abstract minting task represents .
 */
public abstract class AbstractMintingTask extends Task {
  /**
   * The node to mint the block.
   */
  private final MiningEnd minter;
  /**
   * The parent block.
   */
  private final Block parent;

  /**
   * Block interval in milliseconds.
   */
  private final long duration;

  /**
   * Instantiates a new Abstract minting task.
   *
   * @param minter   the minter
   * @param duration the interval in milliseconds
   */
  public AbstractMintingTask(MiningEnd minter, long duration) {
    super(minter);
    this.parent = minter.getBlock();
    this.minter = minter;
    this.duration = duration;
  }

  /**
   * Gets minter.
   *
   * @return the minter
   */
  public MiningEnd getMinter() {
    return minter;
  }

  /**
   * Gets the minted blocks parent.
   *
   * @return the parent
   */
  public Block getParent() {
    return parent;
  }

  @Override
  public long getDuration() {
    return this.duration;
  }

  public void run() {
    BLOCK_TEXT_FILE.println("interval:" + duration +
                              ":minter:" + minter.getNodeID() + ":Height:" + (parent.getHeight()+1));
    BLOCK_TEXT_FILE.flush();

  }
}
