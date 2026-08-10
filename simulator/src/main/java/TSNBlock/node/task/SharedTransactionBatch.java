package TSNBlock.node.task;

import TSNBlock.node.structure.Transaction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/** 一个 flush 只创建一次、由所有目的节点网络任务共享的不可变交易引用批次。 */
public final class SharedTransactionBatch {
    private final List<Transaction> transactions;

    public SharedTransactionBatch(Collection<Transaction> transactions) {
        this.transactions = Collections.unmodifiableList(new ArrayList<>(transactions));
    }

    public List<Transaction> transactions() {
        return transactions;
    }

    public int size() {
        return transactions.size();
    }
}
