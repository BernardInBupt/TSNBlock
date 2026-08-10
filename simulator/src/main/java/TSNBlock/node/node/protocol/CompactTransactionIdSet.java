package TSNBlock.node.node.protocol;

import TSNBlock.node.structure.Transaction;

import java.util.BitSet;

/**
 * Per-replica committed-transaction index backed by transaction ids rather than Transaction
 * object HashSet entries.
 *
 * <p>Transaction ids are non-negative, monotonically allocated during one simulation epoch and
 * reset between experiments. A {@link BitSet} therefore preserves the exact local late-message
 * rejection semantics while using one bit per committed id. It deliberately stores no
 * Transaction reference: committed blocks and the blockchain archive already own the immutable
 * transaction data, while a replica only needs membership testing after local finality.</p>
 */
public final class CompactTransactionIdSet {
    private final BitSet transactionIds = new BitSet();
    private int size;

    public boolean add(Transaction transaction) {
        return transaction != null && add(transaction.getId());
    }

    public boolean add(int transactionId) {
        if (transactionId < 0 || transactionIds.get(transactionId)) {
            return false;
        }
        transactionIds.set(transactionId);
        size++;
        return true;
    }

    public boolean contains(Transaction transaction) {
        return transaction != null && contains(transaction.getId());
    }

    public boolean contains(int transactionId) {
        return transactionId >= 0 && transactionIds.get(transactionId);
    }

    public boolean remove(Transaction transaction) {
        return transaction != null && remove(transaction.getId());
    }

    public boolean remove(int transactionId) {
        if (transactionId < 0 || !transactionIds.get(transactionId)) {
            return false;
        }
        transactionIds.clear(transactionId);
        size--;
        return true;
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public void clear() {
        transactionIds.clear();
        size = 0;
    }
}
