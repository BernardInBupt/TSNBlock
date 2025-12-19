package TSNBlock.node.task;

import TSNBlock.network.protocol.MPTCP;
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
		MPTCP PeerTCP = (MPTCP)TheTCPMes.connection;
		int BaseRTT = PeerTCP.TheCCA.subflows.get(this.AllocatedSPLabel).baseRTT;
		Scheduled_End_RTT_ReTrans_Detect The_RTO_Scheduled = new Scheduled_End_RTT_ReTrans_Detect(
				TheTCPMes.from, BaseRTT * RTO_RTTFactor,MesScheduleTime + (long) BaseRTT * RTO_RTTFactor, TheTCPMes);
		putTaskAbsoluteTime(The_RTO_Scheduled, The_RTO_Scheduled.scheduledTime);
		return The_RTO_Scheduled;
	}
}
