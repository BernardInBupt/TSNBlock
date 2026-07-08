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

package TSNBlock.simulator;

import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;

import TSNBlock.node.task.*;

import static TSNBlock.settings.SimulationConfiguration.ENABLE_PUTTASK_DEBUGGERLOG;
import static TSNBlock.settings.SimulationConfiguration.ENABLE_RUNTASK_DEBUGGERLOG;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;


/**
 * The type Timer schedules the execution of simulation tasks stored in a Future Event List (FEL)
 * . Each {@link Task}
 * can be scheduled for execution. Tasks that have been run get removed from the FEL.
 * ScheduledTask
 * Task
 * Message
 */
public class Timer {

  /**
   * A sorted queue of scheduled tasks.
   */
  private static final PriorityQueue<ScheduledTask> taskQueue = new PriorityQueue<>();

  /**
   * A map containing a mapping of all tasks to their ScheduledTask counterparts. When
   * executed, the key - value
   * pair is to be removed from the mapping.
   */
  //TODO a bit redundant since Task is again stored in ScheduledTask. Is there a better approach?
  private static final Map<Task, ScheduledTask> taskMap = new HashMap<>();
  /**
   * Initial simulation time in milliseconds.
   */
  //TODO is it milliseconds?
  private static long currentTime = 0L;

  /**
   * Represents a {@link Task} that is scheduled to be executed.
   */
  private static class ScheduledTask implements Comparable<ScheduledTask>{
    private final Task task;
    private final long scheduledTime;

    /**
     * Instantiates a new ScheduledTask.
     *
     * @param task          - the task to be executed
     * @param scheduledTime - the simulation time at which the task is to be executed
     */
    private ScheduledTask(Task task, long scheduledTime) {
      this.task = task;
      this.scheduledTime = scheduledTime;
    }

    /**
     * Gets the task.
     *
     * @return the {@link Task} instance
     */
    private Task getTask() {
      return this.task;
    }

    /**
     * Gets the scheduled time at which the task is to be executed.
     *
     * @return the scheduled time
     */
    private long getScheduledTime() {
      return this.scheduledTime;
    }

    /**
     * Compares the two scheduled tasks.
     *
     * @param o other task
     * @return 1 if self is executed later, 0 if concurrent and -1 if self is to be executed before.
     */
    public int compareTo(ScheduledTask o) {

      if (this.equals(o)) {
        return 0;
      }

      int order = Long.signum(this.scheduledTime - o.scheduledTime);
      if (order != 0) {
        return order;// +-1
      }

      order = Long.signum(System.identityHashCode(this) - System.identityHashCode(o));// 相同时随机先后
      return order;// +-1

      //if(this.scheduledTime<o.scheduledTime) return -1;
      //else if(this.scheduledTime>o.scheduledTime) return 1;
      //else return 0;

    }

  }

  /**
   * Empty Task Queue,map
   */
  public static void resetTask() {
    // If there are any tasks
    taskQueue.clear();
    taskMap.clear();
    currentTime = 0L;
  }

  /**
   * Runs a {@link ScheduledTask}.
   */
  public static void runTask() {
    // If there are any tasks
    if (taskQueue.size() > 0) {
      // Get the next ScheduledTask
      ScheduledTask currentScheduledTask = taskQueue.poll();
      Task currentTask = currentScheduledTask.getTask();
      if (currentScheduledTask.getScheduledTime() < currentTime) {
        System.out.println("Error Time-Travel RunTask:" + currentTask + "\tscheduledTime:" + currentScheduledTask.getScheduledTime() + "\tCurrentTime:" + getCurrentTime());
      }
      currentTime = currentScheduledTask.getScheduledTime();// 先走时间再执行任务
      // System.out.println("RunTask:" + currentTask + "\tscheduledTime:" + currentTime);
      if (ENABLE_RUNTASK_DEBUGGERLOG && currentTask instanceof ConsensusMessageTask) {
        // 共识消息日志只读取协议中立字段，避免 Timer 依赖 PBFT 具体任务类型。
        ConsensusMessageTask consensusMessageTask = (ConsensusMessageTask) currentTask;
        DEBUGGER_TEXT_FILE.println(
                "RunTask:" + currentTask
                        + "\tscheduledTime:" + currentTime
                        + "\tprotocol:" + consensusMessageTask.getProtocolName()
                        + "\troundOrView:" + consensusMessageTask.getRoundOrView()
                        + "\tselfNode:" + currentTask.getSelfNode().getNodeID()
        );
      }
      // Remove the task from the mapping of all tasks
      taskMap.remove(currentTask, currentScheduledTask);
      // Execute
      DEBUGGER_TEXT_FILE.flush();
      currentTask.run();
      DEBUGGER_TEXT_FILE.flush();
    }
  }

  /**
   * Remove task from the mapping of all tasks and from the execution queue.
   *
   * @param task the task to be removed
   */
  public static void removeTask(Task task) {
    if (taskMap.containsKey(task)) {
      ScheduledTask scheduledTask = taskMap.get(task);
      taskQueue.remove(scheduledTask);
      taskMap.remove(task, scheduledTask);
    }
  }

  /**
   * Get the {@link Task} from the execution queue to be executed next.
   *
   * @return the task from the queue or null if task queue is empty.
   */
  public static Task getTask() {
    if (taskQueue.size() > 0) {
      ScheduledTask currentTask = taskQueue.peek();
      return currentTask.getTask();
    } else {
      return null;
    }
  }

  public static Long getNextScheduledTime() {
    if (taskQueue.size() > 0) {
      return taskQueue.peek().getScheduledTime();
    }
    return null;
  }

  /**
   * 只读地返回当前任务队列大小。
   *
   * BFT 长实验的 stop/abort 诊断需要区分：
   * 1. 是因为真正跑到了时间/高度截止；
   * 2. 还是因为任务队列在中途意外跑空。
   *
   * 因此这里提供一个只读 helper，避免主循环只能看到当前时间，
   * 却看不到“队列里到底还剩多少任务”。
   */
  public static int getTaskQueueSize() {
    return taskQueue.size();
  }

  /**
   * Schedule task to be executed at the current time incremented by the task duration.
   *
   * @param task the task
   * @param duration the duration
   */
  public static void putTask(Task task, int duration) {
    putTaskAbsoluteTime(task, currentTime + duration);
  }
  public static void putTask(Task task) {
    putTaskAbsoluteTime(task, currentTime + task.getDuration());
  }
  // End 发送消息是带有传输时延
  public static void putScheduledMesTask(AbstractMessageTask messageTask, long scheduledTime, int TransmissionDelay) {
    if (scheduledTime < currentTime) {
      System.out.println("Error Time-Travel putTask:" + messageTask + "\tscheduledTime:" + scheduledTime + "\tCurrentTime:" + getCurrentTime());
    }
    // 忽略输入拥塞情况，即使传播延时比传输时延更长，也不考虑HOL情况
    // int DurationCost;
    // int PropagationCost = (messageTask).experienceDuration(true);
    // scheduledTime发生，PropagationCost抵达，TransmissionCost完成接收
    putTaskAbsoluteTime(messageTask, scheduledTime + (messageTask).experienceDuration(false) + TransmissionDelay);
    // System.out.println("Sended Time:"+(scheduledTime));
    // System.out.println("Arrived Time:"+(scheduledTime + ((AbstractMessageTask)task).experienceDuration(false)));
  }

  /**
   * Schedule task to be executed at the provided absolute timestamp.
   *
   * @param task the task
   * @param time the time in milliseconds
   */
  @SuppressWarnings("unused")
  public static void putTaskAbsoluteTime(Task task, long time) {
    if (time < currentTime) {
      throw new IllegalArgumentException("Error Time-Travel putTask:" + task + "\tscheduledTime:" + time + "\tCurrentTime:" + getCurrentTime());
      // time = currentTime;
    }
    ScheduledTask scheduledTask = new ScheduledTask(task, time);
    // if(ENABLE_PUTTASK_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println("PutTask:" + task.hashCode()  + " TASKMAP：" + taskMap.size());
    if (task instanceof ConsensusMessageTask) {
      // proposal/vote 等共识消息共享同一套调度日志格式。
      ConsensusMessageTask consensusMessageTask = (ConsensusMessageTask) task;
      if(ENABLE_PUTTASK_DEBUGGERLOG)DEBUGGER_TEXT_FILE.println(
              "PutTask:" + task
                      + " protocol:" + consensusMessageTask.getProtocolName()
                      + " roundOrView:" + consensusMessageTask.getRoundOrView()
                      + " selfNode:" + task.getSelfNode().getNodeID()
                      + "\tTime:" + time
                      + "\tCurrentTime:" + getCurrentTime()
                      + "\tscheduledTime:" + scheduledTask.scheduledTime
      );
    }
    taskMap.put(task, scheduledTask);
    taskQueue.add(scheduledTask);
	if(ENABLE_PUTTASK_DEBUGGERLOG)DEBUGGER_TEXT_FILE.flush();
  }

  /**
   * Get current time in milliseconds.
   *
   * @return the time
   */
  public static long getCurrentTime() {
    return currentTime;
  }
}
