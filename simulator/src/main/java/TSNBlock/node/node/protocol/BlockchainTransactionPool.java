package TSNBlock.node.node.protocol;

import TSNBlock.node.node.End;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.Transaction;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 仿真器全局的“区块链交易池”。
 *
 * <p>它不是任何 leader 的 pending/mempool，也绝不参与选交易。每个 {@link End} 仍独立维护
 * 自己的 TxnPool；这里只保存“区块原 proposer 已经在本地 logical finality”的交易档案，
 * 用于全局防重、诊断和拒绝晚到旧消息。未 commit、超时或显式废弃的 proposal 不会写入。</p>
 */
public final class BlockchainTransactionPool {
    /** Sentinel distinct from every real non-negative block id. */
    private static final int UNCOMMITTED_BLOCK_ID = Integer.MIN_VALUE;

    /**
     * Dense transactionId -> leader-committed blockId archive.
     *
     * <p>Transaction ids are generated densely from zero for an experiment. The previous pair of
     * LinkedHashMaps retained two boxed keys, two HashMap nodes and a Transaction reference for
     * every committed transaction. The protocol only queries membership and the committing block,
     * so this growable primitive array preserves archive semantics without retaining that object
     * graph globally.</p>
     */
    private static int[] committedBlockIdByTransactionId = new int[0];
    private static int committedTransactionCount;

    private BlockchainTransactionPool() {
    }

    /**
     * 只允许区块原 proposer 写入。重复登记同一 block 幂等；同一交易落入不同 committed block
     * 表示协议安全性已经破坏，必须立即 fail-fast。
     */
    public static synchronized void recordLeaderCommittedBlock(End committingNode, Block block) {
        if (committingNode == null || block == null || block.getProposer() == null) {
            throw new IllegalArgumentException("Leader committed block record requires node, block and proposer");
        }
        if (committingNode.getNodeID() != block.getProposer().getNodeID()) {
            throw new IllegalArgumentException(
                    "Only the block proposer may record BlockchainTransactionPool: node="
                            + committingNode.getNodeID() + " proposer=" + block.getProposer().getNodeID()
            );
        }
        // 先完整校验再写入，避免一个多交易 block 在中途发现冲突时留下半份归档。
        for (Transaction transaction : block.getTransactions()) {
            if (transaction == null) {
                continue;
            }
            int previousBlockId = committedBlockId(transaction.getId());
            if (previousBlockId >= 0 && previousBlockId != block.getId()) {
                throw new IllegalStateException(
                        "Transaction committed by multiple leader blocks: transaction=" + transaction.getId()
                                + " firstBlock=" + previousBlockId
                                + " secondBlock=" + block.getId()
                );
            }
        }
        for (Transaction transaction : block.getTransactions()) {
            if (transaction == null) {
                continue;
            }
            int transactionId = transaction.getId();
            if (!contains(transactionId)) {
                ensureCapacity(transactionId);
                committedBlockIdByTransactionId[transactionId] = block.getId();
                committedTransactionCount++;
            }
        }
    }

    public static synchronized boolean contains(Transaction transaction) {
        return transaction != null && contains(transaction.getId());
    }

    public static synchronized boolean contains(int transactionId) {
        return transactionId >= 0
                && transactionId < committedBlockIdByTransactionId.length
                && committedBlockIdByTransactionId[transactionId] != UNCOMMITTED_BLOCK_ID;
    }

    public static synchronized int committedBlockId(int transactionId) {
        return contains(transactionId) ? committedBlockIdByTransactionId[transactionId] : -1;
    }

    public static synchronized int size() {
        return committedTransactionCount;
    }

    public static synchronized Set<Integer> transactionIdsSnapshot() {
        Set<Integer> transactionIds = new LinkedHashSet<>(committedTransactionCount);
        for (int transactionId = 0; transactionId < committedBlockIdByTransactionId.length; transactionId++) {
            if (committedBlockIdByTransactionId[transactionId] != UNCOMMITTED_BLOCK_ID) {
                transactionIds.add(transactionId);
            }
        }
        return Collections.unmodifiableSet(transactionIds);
    }

    public static synchronized void reset() {
        committedBlockIdByTransactionId = new int[0];
        committedTransactionCount = 0;
    }

    private static void ensureCapacity(int transactionId) {
        if (transactionId < 0) {
            throw new IllegalArgumentException("Transaction id must be non-negative: " + transactionId);
        }
        if (transactionId < committedBlockIdByTransactionId.length) {
            return;
        }
        int oldLength = committedBlockIdByTransactionId.length;
        int newLength = Math.max(transactionId + 1, Math.max(16, oldLength * 2));
        committedBlockIdByTransactionId = Arrays.copyOf(committedBlockIdByTransactionId, newLength);
        Arrays.fill(committedBlockIdByTransactionId, oldLength, newLength, UNCOMMITTED_BLOCK_ID);
    }
}
