package TSNBlock.node.routing;

import TSNBlock.node.node.NetDev;

import java.util.LinkedList;

// SwitchPath 指定SP的消息不回按照传统路由传输
public class SP implements Cloneable{
	public LinkedList<Integer> SwitchingPath = new LinkedList<Integer>();
	public SP() {
	}
	@Override
	public SP clone() {
		try {
			SP cloned = (SP) super.clone();
			// 深克隆 SwitchingPath 队列
			cloned.SwitchingPath = new LinkedList<>(this.SwitchingPath);
			return cloned;
		} catch (CloneNotSupportedException e) {
			throw new AssertionError();
		}
	}
}
