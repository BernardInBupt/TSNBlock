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

package simblock.node.task;

import simblock.node.consensus.PBFT;
import simblock.node.node.ElectEnd;
import simblock.node.node.End;
import simblock.node.node.Node;
import simblock.node.structure.Block;

import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Timer.*;

/**
 * The type Abstract message task.
 */
public class LeaderRaisePBFTProposalTask extends AbstractScheduledTask {
  public static final long  PBFTBlockInterval = PBFTBLOCKINTERVAL;
  public final long  LeaderRaiseTime;
  /**
   * Instantiates a new Abstract message task.
   *
   * @param scheduledNode ; 被安排的节点
   */
  public LeaderRaisePBFTProposalTask(Node scheduledNode, Integer Duration, long scheduledTime, long LeaderRaiseTime) {
    super(scheduledNode, Duration, scheduledTime);
    this.LeaderRaiseTime = LeaderRaiseTime;
  }

  public void run(){
    if(((End)this.scheduledNode).getBlock().getHeight() < END_BLOCK_HEIGHT){
      super.run();
      long LeaderRaiseTime = getCurrentTime()+PBFTBlockInterval;
      if(MESSAGESCHEDULEDMODE){
        LeaderRaiseTime = (getCurrentTime()+PBFTBlockInterval) + (CYCLE-((getCurrentTime()+PBFTBlockInterval)%CYCLE));
        putTaskAbsoluteTime(new LeaderRaisePBFTProposalTask(this.getScheduledNode(), 0, getCurrentTime(), LeaderRaiseTime), LeaderRaiseTime);
        if((LeaderRaiseTime)%CYCLE != 0){
          System.out.println("CYCLE ERROR");
        }
        // System.out.println("LeaderRaiseTime:" + (((getCurrentTime()-getCurrentTime()%PBFTBlockInterval+PBFTBlockInterval) + (CYCLE-((getCurrentTime()+PBFTBlockInterval)%CYCLE)))));
      }else{
        putTaskAbsoluteTime(new LeaderRaisePBFTProposalTask(this.getScheduledNode(), 0, getCurrentTime(), LeaderRaiseTime),LeaderRaiseTime);
      }
    }
  }
}