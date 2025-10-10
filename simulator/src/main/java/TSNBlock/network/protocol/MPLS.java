package TSNBlock.network.protocol;

import TSNBlock.node.node.NetDev;

import java.util.*;
// 静态建立LSP的MPLS
public class MPLS {
	public static final Map<Integer, LSP> LSP_TS = new HashMap<Integer, LSP>();// 时间敏感线 标记边缘LER全连接 InterID-LSP
	public static final Map<Integer, LSP> LSP_HBW = new HashMap<Integer, LSP>();// 高带宽线 主干链路 InterID-LSP
	public static final Map<Integer, NetDevPair> NetDevPairMap = new HashMap<Integer, NetDevPair>();// 高带宽线 主干链路 InterID-LSP
	public static final int InterTotalNum = 3;
	public static class SP {
		private final Queue<NetDev> SwitchingPath = new LinkedList<NetDev>();
	}
	// 标记交换路径（Label Switching Path，LSP）是多协议标记交换（MPLS）网络中的核心机制，通过预分配的标记序列实现数据包的确定性转发。
	public static class LSP {
		public final Queue<NetDev> LSP = new LinkedList<NetDev>();
		@Override
		public String toString() {
			return LSP.toString();
		}
	}
	public static class NetDevPair {
		public final NetDev sender;
		public final NetDev receiver;
		public NetDevPair(NetDev sender, NetDev receiver) {
			this.sender = sender;
			this.receiver = receiver;
		}
	}
	/**
	 * 打印一个 Map<Integer, LSP> 的内容。
	 */
	public static void printLSPMap(Map<Integer, LSP> map, String mapName) {
		System.out.println("--- 打印 " + mapName + " ---");
		if (map.isEmpty()) {
			System.out.println("  Map为空。");
			return;
		}
		for (Map.Entry<Integer, LSP> entry : map.entrySet()) {
			System.out.println("  Key: " + entry.getKey() + " -> Value: " + entry.getValue().toString());
		}
	}

	/**
	 * 打印一个 Map<Integer, NetDevPair> 的内容。
	 */
	public static void printNetDevPairMap(Map<Integer, NetDevPair> map, String mapName) {
		System.out.println("--- 打印 " + mapName + " ---");
		if (map.isEmpty()) {
			System.out.println("  Map为空。");
			return;
		}
		for (Map.Entry<Integer, NetDevPair> entry : map.entrySet()) {
			System.out.println("  Key: " + entry.getKey() + " -> Value: " + entry.getValue().toString());
		}
	}
}
