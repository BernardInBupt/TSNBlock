package TSNBlock.network.protocol;

import TSNBlock.node.node.End;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.task.TCPMessageTask;


import java.util.HashMap;
import java.util.Map;

import static TSNBlock.node.routing.AbstractRoutingTable.getDistance;
import static TSNBlock.settings.SimulationConfiguration.*;

public class MPTCP extends TCP{
	public Map<Integer, Map<Integer, SPLabel>> SPort_RPort2SPLabel = new HashMap<>();// (SendPort, ReceiverPort)-SPLabel
	public Map<SPLabel, Integer> MPTCP_CWND = new HashMap<SPLabel, Integer>();// SPLabel-CWND拥塞窗口
	public Map<SPLabel, Integer> MPTCP_RWND = new HashMap<SPLabel, Integer>();// SPLabel-RWND接收窗口 暂时不考虑
	// 用来描述发送窗口 Send Window
	// 当前被占用的程度或已发送但尚未确认的数据量的术语是：Bytes In Flight
	public Map<SPLabel, Integer> MPTCP_BytesInFlight = new HashMap<SPLabel, Integer>();
	public Map<SPLabel, SP> SPUnits;
	public wVegasMPTCPCCA TheCCA = new wVegasMPTCPCCA(wVegasMPTCPCCA.wVegasMode.WINDOW_BASED);

	public SPLabel BE_SPLabel;// BE_SPLabel 8080-8080端口
	// 弃用 是随机从多个可发送口中选最块的口发送,区别于8080接收端口
	// SP-SWND发送窗口等于二者较小值
	public MPTCP(End Sender, End Receiver, Map<SPLabel, SP> SPUnits, SPLabel BE_SPLabel) {
		super(Sender, Receiver);
		this.SPUnits = SPUnits;
		// 添加路径
		for (SPLabel a_SPLabel : SPUnits.keySet()) {
			// 拥塞窗口初始化 RFC 6928   10MSS 去掉包头的载荷
			// int priority = a_SPLabel.SenderPort - MPTCP_Start_Port + 1;
			if(!SPort_RPort2SPLabel.containsKey(a_SPLabel.SenderPort)) {
				Map<Integer, SPLabel> RPort2SPLabel = new HashMap<>();
				RPort2SPLabel.put(a_SPLabel.RecieverPort, a_SPLabel);
				SPort_RPort2SPLabel.put(a_SPLabel.SenderPort, RPort2SPLabel);
			}else{
				SPort_RPort2SPLabel.get(a_SPLabel.SenderPort).put(a_SPLabel.RecieverPort, a_SPLabel);
			}
			// TODO 实例化SWND
			int BaseRTT = getDistance(Sender, Receiver)*2;
			TheCCA.addSubflow(a_SPLabel, MSS*CWND_DEFAULT, BaseRTT, 1.0/SPUnits.keySet().size());
			MPTCP_CWND.put(a_SPLabel, MSS*CWND_DEFAULT);// 10
			MPTCP_RWND.put(a_SPLabel, INF);
			MPTCP_BytesInFlight.put(a_SPLabel, 0);
		}
		this.BE_SPLabel = BE_SPLabel;
	}
	public void ACK_CCA(SPLabel ACK_SPLabel){
		if (ACK_SPLabel == null) {
			throw new IllegalArgumentException("MPTCP 没有ACK_SPLabel");
		}
		// 慢启动
		if(CurrentCGStatus == CongestionState.SLOW_START){
			MPTCP_CWND.compute(ACK_SPLabel, (k, CWND) -> CWND + MSS);
			if(MPTCP_CWND.get(ACK_SPLabel)>=SSThresh){
				CurrentCGStatus = CongestionState.CONGESTION_AVOIDANCE;
			}
		}
		// 拥塞避免
		if(CurrentCGStatus == CongestionState.CONGESTION_AVOIDANCE){
			CWND += (MSS*MSS)/CWND;
		}
		// 快速重传
		if(CurrentCGStatus == CongestionState.FAST_RETRANSMIT){
			SSThresh = ((CWND/MSS)/2)*MSS ;
			CWND = SSThresh;
			CurrentCGStatus = CongestionState.CONGESTION_AVOIDANCE;
		}
	}
	// 发送后确认数改变 ，PayLoad对应数据包MSS而不是MTU
	public boolean SEND_BytesInFlightAdapt(SPLabel SEND_SPLabel, int PayLoad, TCPMessageTask task) {
		if (SEND_SPLabel == null) {
			throw new IllegalArgumentException("MPTCP 没有SEND_SPLabel");
		}
		if (MPTCP_BytesInFlight.get(SEND_SPLabel) + PayLoad <= TheCCA.subflows.get(SEND_SPLabel).cwnd){// SWND小于CWND
			MPTCP_BytesInFlight.compute(SEND_SPLabel, (k, BytesInFlight) -> BytesInFlight + PayLoad);
			return true;
		}else{
			return false;
		}
		// System.out.println("EN BytesInFlight:" + MPTCP_BytesInFlight.get(ACK_SPLabel) + "Message:" + task + " XFrom " + task.from + " To " + task.to);
	}
	// 接收ACK后确认数改变 ，PayLoad对应数据包MSS而不是MTU
	public void ACK_BytesInFlightAdapt(SPLabel ACK_SPLabel, int PayLoad, TCPMessageTask task){
		if (ACK_SPLabel == null) {
			throw new IllegalArgumentException("MPTCP 没有ACK_SPLabel");
		}
		// System.out.println("Payload:" + PayLoad);
		MPTCP_BytesInFlight.compute(ACK_SPLabel, (k, BytesInFlight) -> BytesInFlight - PayLoad);
		// System.out.println("DE BytesInFlight:" + MPTCP_BytesInFlight.get(ACK_SPLabel) + "Message:" + task + " XFrom " + task.from + " To " + task.to);
		if (MPTCP_BytesInFlight.get(ACK_SPLabel) < 0) {
			System.out.println("BytesInFlight小于零： " + MPTCP_BytesInFlight.get(ACK_SPLabel));
			// throw new IllegalArgumentException("BytesInFlight小于零： " + MPTCP_BytesInFlight.get(ACK_SPLabel) );
		}
	}

	@Override
	public boolean tryReserveSendWindow(SPLabel sendSPLabel, int payload, TCPMessageTask task) {
		if (!ENABLE_TCP_SEND_WINDOW_CONSTRAINT) {
			return true;
		}
		if (sendSPLabel == null) {
			throw new IllegalArgumentException("MPTCP 发送缺少 SPLabel");
		}
		double congestionWindow = TheCCA.subflows.get(sendSPLabel).cwnd;
		int receiveWindow = MPTCP_RWND.get(sendSPLabel);
		double effectiveWindow = Math.min(congestionWindow, receiveWindow);
		int bytesInFlight = MPTCP_BytesInFlight.get(sendSPLabel);
		if (bytesInFlight + payload > effectiveWindow) {
			return false;
		}
		MPTCP_BytesInFlight.put(sendSPLabel, bytesInFlight + payload);
		return true;
	}

	@Override
	public void releaseSendWindow(SPLabel ackSPLabel, int payload, TCPMessageTask task) {
		if (!ENABLE_TCP_SEND_WINDOW_CONSTRAINT) {
			return;
		}
		if (ackSPLabel == null) {
			throw new IllegalArgumentException("MPTCP ACK 缺少 SPLabel");
		}
		int remaining = MPTCP_BytesInFlight.get(ackSPLabel) - payload;
		if (remaining < 0) {
			throw new IllegalStateException("MPTCP BytesInFlight小于零：" + remaining);
		}
		MPTCP_BytesInFlight.put(ackSPLabel, remaining);
	}

	@Override
	public void onAckReceived(SPLabel ackSPLabel, int measuredRtt, boolean timeSensitivePath) {
		if (!ENABLE_TCP_SEND_WINDOW_CONSTRAINT) {
			return;
		}
		if (ackSPLabel == null) {
			throw new IllegalArgumentException("MPTCP ACK 缺少 SPLabel");
		}
		TheCCA.onAckEvent(ackSPLabel, measuredRtt, timeSensitivePath);
	}

	@Override
	public void onPacketLoss(SPLabel sendSPLabel) {
		if (ENABLE_TCP_SEND_WINDOW_CONSTRAINT) {
			TheCCA.LossPacketEvent(sendSPLabel);
		}

	}

	@Override
	public int getBaseRtt(SPLabel sendSPLabel) {
		if (sendSPLabel == null) {
			throw new IllegalArgumentException("MPTCP RTO 缺少 SPLabel");
		}
		return Math.max(1, TheCCA.subflows.get(sendSPLabel).baseRTT);
	}
}
