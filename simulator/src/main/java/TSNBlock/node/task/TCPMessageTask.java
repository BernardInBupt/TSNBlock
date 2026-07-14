package TSNBlock.node.task;

import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;

import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;

import static TSNBlock.settings.SimulationConfiguration.RTO_RTTFactor;
import static TSNBlock.simulator.Timer.*;

public class TCPMessageTask extends AbstractMessageTask{
	public final TCP connection;
	public SPLabel AllocatedSPLabel;
	public Scheduled_End_RTT_ReTrans_Detect The_RTO_Scheduled;
	/**
	 * Instantiates a new Abstract message task.
	 *
	 * @param from the sending entity
	 * @param to   the receiving entity
	 */
	public TCPMessageTask(End from, End to,int Payload, TCP connection, SPLabel AllocatedSPLabel, SP PeerSP) {
		super(from, to, Payload, PeerSP);
		// TCP
		// MPTCP
		this.connection = connection;
		this.AllocatedSPLabel = AllocatedSPLabel;
	}
	public void EndSendMessage(long AllocatedTime, int TransmissionDelay, boolean RTOFlag){
		this.StartTime = AllocatedTime;
		// System.out.println("Message:"+this+"AllocatedTime:"+AllocatedTime);
		putScheduledMesTask(this, AllocatedTime, TransmissionDelay);// 第一个分片
		// 重传不设置触发器
		if(RTOFlag)Make_RTO_Scheduled(AllocatedTime);
	}
	public void Make_RTO_Scheduled(long MesScheduleTime){
		Scheduled_End_RTT_ReTrans_Detect The_RTO_Scheduled = RTO_Scheduled(this, MesScheduleTime);
		this.The_RTO_Scheduled = The_RTO_Scheduled;
		// System.out.println("The_RTO_Scheduled:" + from.getNodeID() + " TO: " + to.getNodeID());
	}

	public Scheduled_End_RTT_ReTrans_Detect RTO_Scheduled(TCPMessageTask TheTCPMes, long MesScheduleTime){
		// RTO 由连接类型统一提供基础 RTT：MPTCP 使用子流 RTT，普通 TCP 使用路由双程距离。
		// 因此关闭 MPTCP 后 AllocatedSPLabel 可以为空，也不会再发生强制类型转换异常。
		int BaseRTT = TheTCPMes.connection.getBaseRtt(this.AllocatedSPLabel);
		Scheduled_End_RTT_ReTrans_Detect The_RTO_Scheduled = new Scheduled_End_RTT_ReTrans_Detect(
				TheTCPMes.from, BaseRTT * RTO_RTTFactor,MesScheduleTime + (long) BaseRTT * RTO_RTTFactor, TheTCPMes);
		putTaskAbsoluteTime(The_RTO_Scheduled, The_RTO_Scheduled.scheduledTime);
		return The_RTO_Scheduled;
	}
}
