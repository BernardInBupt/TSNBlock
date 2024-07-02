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

import simblock.node.node.ElectEnd;
import simblock.node.node.End;
import simblock.node.structure.Block;
import simblock.node.structure.DataBlock;

/**
 * The type Mining task.
 */
public class DNNetDevPreemptTask extends AbstractMessageTask {
  public final AbstractMessageTask PreemptMessageTask;

  /**
   * Instantiates a new Mining task.
   *
   * @param from
   * @param to
   */
  public DNNetDevPreemptTask(End from, End to ,AbstractMessageTask PreemptMessageTask) {
    super(from,to);
    this.PreemptMessageTask = PreemptMessageTask;
  }
  @Override
  public void run() {
    super.run();
  }
}
