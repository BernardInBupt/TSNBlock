package TSNBlock.node.routing;

// 物理连接的标识标签
public class SimplexConnectionLabel {
	public final int SenderInterface;
	public final int SenderPort;//TCP等协议端口
	public final int RecieverPort;
	public final SimplexLink SimplexLink;
	public SimplexConnectionLabel(int SenderPort, int RecieverPort, int SenderInterface, SimplexLink SimplexLink) {
		this.SenderPort = SenderPort;
		this.RecieverPort = RecieverPort;
		this.SenderInterface = SenderInterface;
		this.SimplexLink = SimplexLink;
	}
}
