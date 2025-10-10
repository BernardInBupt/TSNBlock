package TSNBlock.node.routing;

import TSNBlock.node.node.Node;
// 单跳物理连接
public class SimplexLink {
	public Node Sender;
	public Node Reciever;
	public int SenderInterface; //物理接口区别于TCP等协议端口
	public int RecieverInterface; //物理接口区别于TCP等协议端口
	public int PopagationDelay;
	public int MTUTransDelay;
	public SimplexLink(Node Sender, Node Reciever, int SenderInterface, int RecieverInterface, int PopagationDelay, int MTUTransDelay){
		this.Sender = Sender;
		this.Reciever = Reciever;
		this.SenderInterface = SenderInterface;
		this.RecieverInterface = RecieverInterface;
		this.PopagationDelay = PopagationDelay;
		this.MTUTransDelay = MTUTransDelay;
	}
}
