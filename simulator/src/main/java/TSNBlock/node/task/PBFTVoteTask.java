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

import TSNBlock.network.protocol.TCP;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.DataBlock;
import TSNBlock.node.node.PBFTEnd;
import TSNBlock.node.structure.Block;

/**
 * PBFT 投票消息基类。
 * phase 标识 pre-prepare/prepare/commit 阶段，RaiseTime 用于调度和时延统计。
 */
public abstract class PBFTVoteTask extends ConsensusMessageTask {
  public DataBlock getBlock() {
    return dataBlock;
  }

  // PBFT 中被投票的区块或交易块载体。
  private final DataBlock dataBlock;
  // 原始提案时间，调度模式和 finality 统计都会用它计算相对时延。
  public final long RaiseTime;

  public Integer getPhase() {
    return phase;
  }

  // PBFT 阶段：1=pre-prepare，2=prepare，3=commit。
  private final Integer phase;

  // 预留的本地处理耗时参数，当前主要保留给 PBFT 验票过程。
  private final Integer processDuration;
  /**
   * Instantiates a new PBFT vote task.
   *
   * @param from
   * @param to
   * @param block       the parent
   * @param processDuration       the process Duration
   */
  public PBFTVoteTask(PBFTEnd from, PBFTEnd to, int Payload, DataBlock block, Integer processDuration, Integer phase, long RaiseTime, SPLabel AllocatedSPLabel,SP PeerSP) {
    super(
            from,
            to,
            Payload,
            ((EndRoutingTable) from.getRoutingTable()).TCPs.get(to.getNodeID()),
            AllocatedSPLabel,
            PeerSP,
            RaiseTime,
            phase,
            "PBFT",
            "phase=" + phase
    );
    this.dataBlock = block;
    this.phase = phase;
    this.processDuration = processDuration;
    this.RaiseTime = RaiseTime;
  }
  @Override
  public void run() {
    super.run();
  }
  @Override
  public String toString() {
    return super.toString() + " phase: " + this.phase;
  }
}
