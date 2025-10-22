package TSNBlock.node.task;

import TSNBlock.network.protocol.MPTCP;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;

import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
public class TCPMessageTask extends AbstractMessageTask{
	public final TCP connection;
	public SP AllocatedSP;
	// public final SPLabel PathLabel;

	/**
	 * Instantiates a new Abstract message task.
	 *
	 * @param from the sending entity
	 * @param to   the receiving entity
	 */
	public TCPMessageTask(End from, End to, TCP connection, SP AllocatedSP) {
		super(from, to);
		// TCP
		// MPTCP
		this.connection = connection;
		this.AllocatedSP = AllocatedSP;
	}
}
