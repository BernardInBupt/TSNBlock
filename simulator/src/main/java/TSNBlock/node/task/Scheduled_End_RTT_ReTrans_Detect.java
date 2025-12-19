package TSNBlock.node.task;

import TSNBlock.node.node.End;
import TSNBlock.node.node.Node;
import TSNBlock.node.routing.SPLabel;

public class Scheduled_End_RTT_ReTrans_Detect extends AbstractScheduledTask{
	public TCPMessageTask TheTCPMessageTask;
	public static long SendTimes = 0;//发送次数
	public static long ReTransTimes = 0;//发送次数
	/**
	 * Instantiates a new Abstract message task.
	 *
	 * @param scheduledNode ; 被安排的节点
	 * @param Duration
	 * @param scheduledTime
	 */
	public Scheduled_End_RTT_ReTrans_Detect(End scheduledNode, Integer Duration, long scheduledTime, TCPMessageTask TheTCPMessageTask) {
		super(scheduledNode, Duration, scheduledTime);
		this.TheTCPMessageTask = TheTCPMessageTask;
		SendTimes ++;
	}

	/**
	 * Receive message at the <em>to</em> side.
	 */
	public void run() {
		this.selfNode.doSchedule(this);
		ReTransTimes++;
	}

	public static double RetransRate() {
		return (double) ReTransTimes/SendTimes;
	}
}
