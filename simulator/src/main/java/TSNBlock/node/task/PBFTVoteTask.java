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
import TSNBlock.node.node.ElectEnd;
import TSNBlock.node.structure.Block;

/**
 * The type Mining task.
 */
public abstract class PBFTVoteTask extends TCPMessageTask {
  public DataBlock getBlock() {
    return dataBlock;
  }

  /**
   * The {@link Block} that is sent.
   */
  private final DataBlock dataBlock;
  public final long RaiseTime;

  public Integer getPhase() {
    return phase;
  }

  /**
   * The block message sending delay in milliseconds.
   */
  private final Integer phase;

  /**
   * TODO
   */
  private final Integer processDuration;
  /**
   * Instantiates a new Mining task.
   *
   * @param from
   * @param to
   * @param block       the parent
   * @param processDuration       the process Duration
   */
  public PBFTVoteTask(ElectEnd from, ElectEnd to, int Payload, DataBlock block, Integer processDuration, Integer phase, long RaiseTime, SPLabel AllocatedSPLabel,SP PeerSP) {
    super(from,to,Payload, ((EndRoutingTable)from.getRoutingTable()).TCPs.get(to.getNodeID()), AllocatedSPLabel, PeerSP);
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
