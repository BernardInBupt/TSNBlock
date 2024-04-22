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

package simblock.node.block;

import simblock.node.node.MiningEnd;

import static simblock.settings.BlockConfiguration.genesisSizeConf;
import static simblock.settings.SimulationConfiguration.ALGO;
/**
 * The representation of a block.
 */
public class Block implements Comparable<Block>{

  /**
   * The current height of the block.
   */
  private final int height;

  /**
   * The parent {@link Block}.
   */
  private final Block parent;

  /**
   * The {@link MiningEnd} that minted the block.
   */
  private final MiningEnd minter;

  /**
   * Minting timestamp, absolute time since the beginning of the simulation.
   */
  private final long time;

  /**
   * the Block size, relative with propagation_delay
   */
  private final long size;

  /**
   * The target block propagation finished time in milliseconds.
   */
  public long propagationFinished;

  /**
   * Block unique id.
   */
  private final int id;

  /**
   * Latest known block id.
   */
  private static int latestId = 0;

  /**
   * Instantiates a new Block.
   *
   * @param parent the parent
   * @param minter the minter
   * @param time   the time
   */
  public Block(Block parent, MiningEnd minter, long time, long size) {
    this.height = parent == null ? 0 : parent.getHeight() + 1;
    this.parent = parent;
    this.minter = minter;
    this.time = time;
    this.propagationFinished = time;
    this.size = size;
    this.id = latestId;
    latestId++;
  }

  /**
   * Get height int.
   *
   * @return the int
   */
  public int getHeight() {    return this.height;  }

  /**
   * Get parent block.
   *
   * @return the block
   */
  public Block getParent() {    return this.parent;  }

  /**
   * Get minter node.
   *
   * @return the node
   */
  @SuppressWarnings("unused")
  public MiningEnd getMinter() {    return this.minter;  }

  /**
   * Get time.
   *
   * @return the time
   */
  public long getTime() {    return this.time;  }

  /**
   * Get Size.
   *
   * @return the Size
   */
  public long getSize() {    return this.size;  }

  /**
   * Gets the block id.
   *
   * @return the id
   */
  public int getId() {    return this.id;  }

  /**
   * Generates the genesis block. The parent is set to null and the time is set to 0
   *
   * @param minter the minter
   * @return the block
   */
  @SuppressWarnings("unused")
  public static Block genesisBlock(MiningEnd minter) {
    long GENESIS_SIZE = genesisSizeConf.get(ALGO);
    return new Block(null, minter, 0, GENESIS_SIZE);
  }

  /**
   * Recursively searches for the block at the provided height.
   *
   * @param height the height
   * @return the block with the provided height
   */
  public Block getBlockWithHeight(int height) {
    if (this.height < height) {// 错误查询
      return null;
    }
      if (this.height == height) {
      return this;
    } else {// 递归寻找父区块
      return this.parent.getBlockWithHeight(height);
    }
  }

  /**
   * Checks if the provided block is on the same chain as self.
   *
   * @param block the block to be checked
   * @return true if block are on the same chain false otherwise
   */
  public boolean isOnSameChainAs(Block block) {
    if (block == null) {//空
      return false;
    } else if (this.height <= block.height) {//非空 该区块超前 //T我过时了 F我的区块被否定了
      return this.equals(block.getBlockWithHeight(this.height));// T 我认可的区块已经被接受并有新的人支持 F 这是一个比我超前的竞争区块链条
    } else {//非空 该区块落后 //T过时   F失败竞争
      // TODO return T时 会发生冒险，下游程序会接受旧区块
      // 已经补充
      return this.getBlockWithHeight(block.height).equals(block);// T 我收到的块已经被我认可了 F 这是一个比我劣势的竞争区块
    }
  }
  /**
   * Compares the two Block Height.
   */
  @Override
  public int compareTo(Block o) {
    int order = this.getHeight() - o.getHeight();
    if(order == 0){
      order = o.id - this.id;
    }
    return order;
  }
  /**
   * A sorted queue of scheduled tasks.
   */
  // private static final PriorityQueue<Timer.ScheduledTask> BlockQueue = new PriorityQueue<>();

}
