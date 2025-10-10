package TSNBlock.node.task;

import TSNBlock.network.protocol.MPTCP;
import TSNBlock.node.routing.SPLabel;

import TSNBlock.network.protocol.MPLS.SP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;

public class TCPMessageTask extends AbstractMessageTask{
	public final TCP connection;
	// public final SPLabel PathLabel;

	/**
	 * Instantiates a new Abstract message task.
	 *
	 * @param from the sending entity
	 * @param to   the receiving entity
	 */
	// TCP
	public TCPMessageTask(End from, End to, TCP connection) {
		super(from, to);
		this.connection = connection;
		// this.PathLabel = new SPLabel();
	}
	// MPTCP
	public TCPMessageTask(End from, End to, MPTCP connection, SPLabel PathLabel) {
		super(from, to);
		this.connection = connection;
		// this.PathLabel = PathLabel;
	}
}
