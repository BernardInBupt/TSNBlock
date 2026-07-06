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
import TSNBlock.node.structure.DataBlock;
import TSNBlock.node.node.PBFTEnd;
import TSNBlock.node.structure.Transaction;

import java.util.HashSet;
import java.util.Set;

/**
 * PBFT 交易集合投票任务。
 * 当前主流程以 PBFTVoteBlockTask 为主，该类型保留给交易级传播实验。
 */
public class PBFTVoteTxnTask extends PBFTVoteTask {
  public DataBlock getDataBlock() {
    return datablock;
  }

  // 交易级投票仍复用 DataBlock 作为基础载体。
  private final DataBlock datablock;

  // 随消息携带的交易集合，供交易级 PBFT 实验使用。
  public final Set<Transaction> TxnSet = new HashSet<>();

  /**
   * Instantiates a new PBFT transaction vote task.
   *
   * @param from
   * @param to
   * @param block       the parent
   * @param processDuration       the process Duration
   */
  public PBFTVoteTxnTask(PBFTEnd from, PBFTEnd to, int Payload, Block block, Integer processDuration, Integer phase, Set<Transaction> TxnSet, long RaiseTime, SPLabel AllocatedSPLabel) {
    super(from, to, Payload, block, processDuration, phase, RaiseTime, AllocatedSPLabel, null);
    this.datablock = block;
    this.TxnSet.addAll(TxnSet);
  }
  @Override
  public void run() {
    super.run();
  }
}
