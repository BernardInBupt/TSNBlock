package TSNBlock.node.routing;

import TSNBlock.node.node.End;

// 端到端虚拟连接
public class Connection {
	public final End Sender;
	public final SimplexLink senderSimplexLink;
	public final SPLabel SenderSPLabel;
	public final End Receiver;
	// public final SimplexLink RecieverLink;
	// public final SPLabel RecieverSPLabel;
	public Connection(End Sender, SimplexLink senderSimplexLink, SPLabel SenderSPLabel, End Receiver){
		this.Sender = Sender;
		this.senderSimplexLink = senderSimplexLink;
		this.SenderSPLabel = SenderSPLabel;
		this.Receiver = Receiver;
	}
}
