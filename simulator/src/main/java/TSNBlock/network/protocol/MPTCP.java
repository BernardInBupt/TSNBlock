package TSNBlock.network.protocol;

import TSNBlock.node.node.ElectEnd;
import TSNBlock.node.node.End;
import TSNBlock.node.node.NetDev;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;
import java.util.Queue;

public class MPTCP extends TCP{
	public Map<SP, Integer> MultiPaths = new HashMap<SP, Integer>();// SP-CROWNWindow
	public static class SP {
		private final Queue<NetDev> SwitchingPath = new LinkedList<NetDev>();
	}
	public MPTCP(End Sender, End Receiver) {
		super(Sender, Receiver);
		// if(Sender instanceof ElectEnd){
		// 	if(((ElectEnd)Sender).CandidateFlag == true){
		// 	}
		// }
	}

}
