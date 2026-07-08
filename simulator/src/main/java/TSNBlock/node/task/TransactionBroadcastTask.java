package TSNBlock.node.task;

import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.Transaction;

/**
 * 区块链交易广播消息。
 * 它只携带单笔交易，并复用 TCPMessageTask 的网络传输、ACK/RTO、MPTCP 与队列模型。
 */
public class TransactionBroadcastTask extends TCPMessageTask {
    private final Transaction transaction;
    private final long createdTime;

    public TransactionBroadcastTask(
            End from,
            End to,
            int payload,
            TCP connection,
            SPLabel allocatedSPLabel,
            SP peerSP,
            Transaction transaction,
            long createdTime
    ) {
        super(from, to, payload, connection, allocatedSPLabel, peerSP);
        this.transaction = transaction;
        this.createdTime = createdTime;
    }

    public Transaction getTransaction() {
        return transaction;
    }

    public long getCreatedTime() {
        return createdTime;
    }
}
