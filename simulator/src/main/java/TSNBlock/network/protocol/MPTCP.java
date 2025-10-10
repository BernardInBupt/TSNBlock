package TSNBlock.network.protocol;

import TSNBlock.node.node.ElectEnd;
import TSNBlock.node.node.End;
import TSNBlock.node.node.NetDev;
import TSNBlock.network.protocol.MPLS;
import TSNBlock.node.routing.SPLabel;


import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;
import java.util.Queue;

public class MPTCP extends TCP{
	// public Map<SP, Integer> MultiPaths = new HashMap<SP, Integer>();// SP-CROWNWindow
	// public static class SP {
	// 	private final Queue<NetDev> SwitchingPath = new LinkedList<NetDev>();
	// }
	public Map<Integer, SPLabel> MultiLabel = new HashMap<Integer, SPLabel>();// ID-SP
	public Map<SPLabel, Integer> CROWNWindow = new HashMap<SPLabel, Integer>();// SP-CROWNWindow
	// public Map<SP, Integer> MultiPaths = new HashMap<SP, Integer>();// SP-CROWNWindow


	public MPTCP(End Sender, End Receiver, LinkedList<SPLabel> SPLabels) {
		super(Sender, Receiver);
		// SPLabel(Sender, Receiver)
		// Sender.
	}

}
