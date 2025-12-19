package TSNBlock.node.routing;

// 物理连接的标识标签
public class SimplexLinkLabel {
	public final int SenderInterface;
	public final int SenderPort;//TCP等协议端口
	public final int RecieverPort;// TODO 目前决定Interface的只是SenderPort
	public final SimplexLink SimplexLink;
	public SimplexLinkLabel(int SenderPort, int RecieverPort, int SenderInterface, SimplexLink SimplexLink) {
		this.SenderPort = SenderPort;
		this.RecieverPort = RecieverPort;
		this.SenderInterface = SenderInterface;
		this.SimplexLink = SimplexLink;
	}
}
