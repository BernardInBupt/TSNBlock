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

import static TSNBlock.simulator.Main.GENESIS_SIZE;
import static TSNBlock.simulator.Timer.getCurrentTime;

import java.math.BigInteger;

import TSNBlock.node.node.MiningEnd;
import TSNBlock.node.structure.SamplePoSBlock;

public class SampleStakingTask extends AbstractMintingTask {
  private final BigInteger difficulty;

  public SampleStakingTask(MiningEnd minter, long interval, BigInteger difficulty) {
    super(minter, interval);
    this.difficulty = difficulty;
  }

  @Override
  public void run() {
    SamplePoSBlock createdBlock = new SamplePoSBlock(
        (SamplePoSBlock) this.getParent(), this.getMinter(), GENESIS_SIZE, getCurrentTime(),
        this.difficulty
    );
    this.getMinter().receiveBlock(createdBlock);
  }
}
