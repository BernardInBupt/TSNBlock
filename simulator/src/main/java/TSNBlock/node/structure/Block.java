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

import TSNBlock.node.node.End;
import TSNBlock.node.node.MiningEnd;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import static TSNBlock.settings.BlockConfiguration.genesisSizeConf;
import static TSNBlock.settings.SimulationConfiguration.ALGO;
import static TSNBlock.settings.SimulationConfiguration.BLOCK_HEADER_BASE_SIZE_BYTES;
import static TSNBlock.settings.SimulationConfiguration.TRANSACTION_HASH_SIZE_BYTES;
/**
 * The representation of a block.
 */
public class Block extends DataBlock implements Comparable<Block> {

  /**
   * The current height of the block.
   */
  private final int height;

  /**
   * The parent {@link Block}.
   */
  private final Block parent;

  /**
   * The {@link End} that minted the block.
   */
  private final End minter;

  /**
   * Minting timestamp, absolute time since the beginning of the simulation.
   */
  private final long time;

  /**
   * Block unique id.
   */
  private final int id;

  /**
   * 区块打包的交易集合。
   * 这里保存快照而不是直接引用 TxnPool，避免后续锁定/提交清理改变区块内容。
   */
  private final Set<Transaction> transactions;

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
  public Block(Block parent, End minter, long time, long size) {
    this(parent, minter, time, size, Collections.emptySet());
  }

  /**
   * Instantiates a new transaction-carrying Block.
   *
   * @param parent       the parent
   * @param minter       the minter
   * @param time         the time
   * @param size         the block size
   * @param transactions transactions selected by the proposer
   */
  public Block(Block parent, End minter, long time, long size, Set<Transaction> transactions) {
    super(size);
    this.height = parent == null ? 0 : parent.getHeight() + 1;
    this.parent = parent;
    this.minter = minter;
    this.time = time;
    this.propagationFinished = time;
    this.id = latestId;
    if (transactions == null || transactions.isEmpty()) {
      this.transactions = Collections.emptySet();
    } else {
      // 使用 LinkedHashSet 保留 proposer 选交易时的顺序，同时对外暴露只读快照。
      this.transactions = Collections.unmodifiableSet(new LinkedHashSet<>(transactions));
    }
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
  public End getMinter() {    return this.minter;  }
  public End getProposer() {    return this.minter;  }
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
   * Gets transactions packed into this block.
   *
   * @return immutable transaction set
   */
  public Set<Transaction> getTransactions() {    return this.transactions;  }

  /**
   * Gets packed transaction count.
   *
   * @return the transaction count
   */
  public int getTransactionCount() {    return this.transactions.size();  }

  /**
   * Merkle 树简化大小。
   * X 笔交易构成 2X-1 个 SHA256 节点；空块没有 Merkle 交易树，只保留 256B 基础块头。
   */
  public static long calculateMerkleTreeSize(int transactionCount) {
    if (transactionCount <= 0) {
      return 0L;
    }
    return (2L * transactionCount - 1L) * TRANSACTION_HASH_SIZE_BYTES;
  }

  /**
   * Dynamic packed block size.
   *
   * @param transactionCount selected transaction count
   * @return block base size plus simplified Merkle tree size
   */
  public static long calculatePackedBlockSize(int transactionCount) {
    return BLOCK_HEADER_BASE_SIZE_BYTES + calculateMerkleTreeSize(transactionCount);
  }

  /**
   * 重置全局区块编号。
   * epoch 级别“从头开始”时，除了清空各节点手里的区块引用，还必须把这个静态计数器归零，
   * 否则下一轮 genesis 虽然高度会重新从 0 开始，但日志中的 Block:id 仍会沿用上一轮的编号。
   */
  public static void resetLatestIdCounter() {
    latestId = 0;
  }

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
    if(height < 0){return null;}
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
  public boolean IsValidWhereDifferentParent(Block block) {
    if (block == null) {//保护
      return false;
    }
    else if (this.height < block.height) {//非空 该区块超前 //T父块相同，则我过时了 F父块不同，我的区块被否定了
      return this.equals(block.getBlockWithHeight(this.height));// T 我认可的区块已经被接受并有新的人支持 F 这是一个比我超前的竞争区块链条
    }
    else {//非空 该区块落后 //T过时   F失败竞争
      return this.getBlockWithHeight(block.height).equals(block);// T父块相同，我收到的块已经被我认可了 F父块不同，这是一个比我劣势的竞争区块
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
