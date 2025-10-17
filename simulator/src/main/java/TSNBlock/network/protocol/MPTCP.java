package TSNBlock.network.protocol;

import TSNBlock.node.node.End;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;


import java.util.HashMap;
import java.util.Map;

import static TSNBlock.settings.SimulationConfiguration.*;

public class MPTCP extends TCP{
	public Map<Integer, Map<Integer, SPLabel>> SPort_RPort2SPLabel = new HashMap<>();// (SendPort, ReceiverPort)-SP
	public Map<SPLabel, Integer> MPTCP_CWND = new HashMap<SPLabel, Integer>();// SP-CWND拥塞窗口
	public Map<SPLabel, Integer> MPTCP_RWND = new HashMap<SPLabel, Integer>();// SP-RWND接收窗口 暂时不考虑
	public final Map<SPLabel, SP> SPUnits;
	// SP-SWND发送窗口等于二者较小值
	public MPTCP(End Sender, End Receiver, Map<SPLabel, SP> SPUnits) {
		super(Sender, Receiver);
		this.SPUnits = SPUnits;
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
			MPTCP_CWND.put(a_SPLabel, MSS*10);
			MPTCP_RWND.put(a_SPLabel, INF);
		}
	}

}
