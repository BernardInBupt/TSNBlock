package TSNBlock.node.task;

import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.Transaction;

import java.util.Collection;
import java.util.List;

/**
 * 区块链交易批量广播消息。
 *
 * 这类消息的设计目的不是改变网络层模型，而是把“业务层一次广播动作”的粒度从
 * “1 条交易 = 1 条广播消息”提升到“一个窗口内累计的多条交易 = 1 条广播消息”：
 * 1. 这样 AbstractMessageTask / TCPMessageTask 的数量会显著下降；
 * 2. 仍然继续复用现有 TCP/MPTCP、MTU 分片、ACK 与重传模型；
 * 3. 接收端最终还是会把批里的交易逐笔交给 receiveTransaction(...)，不改变共识层的入池语义。
 *
 * 这里刻意把交易列表保存成不可变快照，避免 manager 在 flush 后清空原缓存时，
 * 把已经进入网络中的批量消息内容一起清空掉。
 */
public class TransactionBatchBroadcastTask extends TCPMessageTask {
    private final SharedTransactionBatch batch;
    private final long createdTime;

    public TransactionBatchBroadcastTask(
            End from,
            End to,
            int payload,
            TCP connection,
            SPLabel allocatedSPLabel,
            SP peerSP,
            Collection<Transaction> transactions,
            long createdTime
    ) {
        super(from, to, payload, connection, allocatedSPLabel, peerSP);
        this.batch = new SharedTransactionBatch(transactions);
        this.createdTime = createdTime;
    }

    public TransactionBatchBroadcastTask(
            End from,
            End to,
            int payload,
            TCP connection,
            SPLabel allocatedSPLabel,
            SP peerSP,
            SharedTransactionBatch batch,
            long createdTime
    ) {
        super(from, to, payload, connection, allocatedSPLabel, peerSP);
        this.batch = batch;
        this.createdTime = createdTime;
    }

    public List<Transaction> getTransactions() {
        return batch.transactions();
    }

    public long getCreatedTime() {
        return createdTime;
    }
}
