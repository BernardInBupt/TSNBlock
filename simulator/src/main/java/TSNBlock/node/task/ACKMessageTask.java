package TSNBlock.node.task;

import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
import TSNBlock.node.routing.SP;

import static TSNBlock.settings.SimulationConfiguration.*;

public class ACKMessageTask extends AbstractMessageTask {
	//  ACK 是 TCP 的专属机制，UDP 不使用、也不需要 TCP 头部。UDP的可靠性需要应用层配合实现。
	public TCPMessageTask TheMessageToACK;
	public ACKMessageTask(End from, End to, TCPMessageTask TheMessageToACK) {
		super(from, to);
		this.TheMessageToACK = TheMessageToACK;
	}
	// TCP20
	// IPv420
	// Ethereum 14
	// FCS 4 CRC
	// Padding 6
	@Override
	public int getLength(){
		return 64;
	}
}
