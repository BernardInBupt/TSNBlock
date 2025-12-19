package TSNBlock.node.routing;

import TSNBlock.node.node.End;
import TSNBlock.node.node.Node;
// 物理连接的标识标签
public class SPLabel {
	// private final Queue<NetDev> SwitchingPath = new LinkedList<NetDev>();
	// public final End Sender;
	// public final End Receiver;
	public final int SenderInterface;
	public final int SenderPort;//TCP等协议端口
	public final int RecieverPort;
	// public SPLabel(End Sender, End Receiver, int SenderPort, int RecieverPort, int SenderInterface) {
	// 	this.Sender = Sender;
	// 	this.Receiver = Receiver;
	// 	this.SenderPort = SenderPort;
	// 	this.RecieverPort = RecieverPort;
	// 	this.SenderInterface = SenderInterface;
	// }
	public SPLabel( int SenderPort, int RecieverPort, int SenderInterface) {
		this.SenderPort = SenderPort;
		this.RecieverPort = RecieverPort;
		this.SenderInterface = SenderInterface;
	}
}
