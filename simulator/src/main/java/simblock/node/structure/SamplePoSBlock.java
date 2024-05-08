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

import static simblock.settings.SimulationConfiguration.AVERAGE_COINS;
import static simblock.settings.SimulationConfiguration.STAKING_REWARD;
import static simblock.settings.SimulationConfiguration.STDEV_OF_COINS;
import static simblock.simulator.Main.GENESIS_SIZE;
import static simblock.simulator.Main.random;
import static simblock.simulator.Simulator.getSimulatedEnds;
import static simblock.simulator.Simulator.getTargetInterval;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

import simblock.node.node.End;
import simblock.node.node.MiningEnd;

/**
 * The type Sample proof of stake block.
 */
public class SamplePoSBlock extends Block {
  private final Map<MiningEnd, Coinage> coinages;
  private static Map<MiningEnd, Coinage> genesisCoinages;
  private final BigInteger difficulty;
  private final BigInteger totalDifficulty;
  private final BigInteger nextDifficulty;

  /**
   * Instantiates a new Sample proof of stake block.
   *
   * @param parent     the parent
   * @param minter     the minter
   * @param time       the time
   * @param difficulty the difficulty
   */
  public SamplePoSBlock(
          SamplePoSBlock parent, MiningEnd minter, long time, long size, BigInteger difficulty
  ) {
    super(parent, minter, time, size);

    this.coinages = new HashMap<>();
    if (parent == null) {
      for (End miningEnd : getSimulatedEnds()) {
        this.coinages.put((MiningEnd) miningEnd, genesisCoinages.get(miningEnd).clone());
      }
    } else {
      for (End miningEnd : getSimulatedEnds()) {
        this.coinages.put((MiningEnd) miningEnd, parent.getCoinage((MiningEnd) miningEnd).clone());
        this.coinages.get(miningEnd).increaseAge();
      }
      this.coinages.get(minter).reward(STAKING_REWARD);
      this.coinages.get(minter).resetAge();
    }

    BigInteger totalCoinage = BigInteger.ZERO;
    for (End miningEnd : getSimulatedEnds()) {
      totalCoinage = totalCoinage.add(this.coinages.get(miningEnd).getCoinage());
    }

    this.difficulty = difficulty;
    if (parent == null) {
      this.totalDifficulty = BigInteger.ZERO.add(difficulty);
    } else {
      this.totalDifficulty = parent.getTotalDifficulty().add(difficulty);
    }
    this.nextDifficulty = totalCoinage.multiply(
            BigInteger.valueOf(getTargetInterval())).divide(BigInteger.valueOf(1000)
    );
  }

  /**
   * Gets coinage.
   *
   * @param miningEnd the node
   * @return the coinage
   */
  //TODO Coinage is related to proof of stake obviously
  public Coinage getCoinage(MiningEnd miningEnd) {
    return this.coinages.get(miningEnd);
  }

  /**
   * Gets difficulty.
   *
   * @return the difficulty
   */
  public BigInteger getDifficulty() {
    return this.difficulty;
  }

  /**
   * Gets total difficulty.
   *
   * @return the total difficulty
   */
  public BigInteger getTotalDifficulty() {
    return this.totalDifficulty;
  }

  /**
   * Gets next difficulty.
   *
   * @return the next difficulty
   */
  public BigInteger getNextDifficulty() {
    return this.nextDifficulty;
  }

  private static Coinage genCoinage() {
    double r = random.nextGaussian();
    BigInteger coins = BigInteger.valueOf(Math.max((int) (r * STDEV_OF_COINS + AVERAGE_COINS), 0));
    return new Coinage(coins, 1);
  }

  /**
   * Genesis block sample proof of stake block.
   *
   * @param minter the minter
   * @return the sample proof of stake block
   */
  public static SamplePoSBlock genesisBlock(MiningEnd minter) {
    genesisCoinages = new HashMap<>();
    for (End miningEnd : getSimulatedEnds()) {
      genesisCoinages.put((MiningEnd) miningEnd, genCoinage());
    }
    return new SamplePoSBlock(null, minter, 0, GENESIS_SIZE, BigInteger.ZERO);
  }
}
