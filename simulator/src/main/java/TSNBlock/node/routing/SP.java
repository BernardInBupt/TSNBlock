package TSNBlock.node.routing;

import TSNBlock.node.node.NetDev;

import java.util.LinkedList;
import java.util.Queue;

// SwitchPath 指定SP的消息不回按照传统路由传输
public class SP {
	private final Queue<NetDev> SwitchingPath = new LinkedList<NetDev>();
}
