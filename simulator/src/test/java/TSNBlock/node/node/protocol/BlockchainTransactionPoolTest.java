package TSNBlock.node.node.protocol;

import TSNBlock.node.node.End;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockchainTransactionPoolTest {
    private TestEnd leader;
    private TestEnd replica;

    @BeforeEach
    void reset() {
        End.NODE_MAP.clear();
        Block.resetLatestIdCounter();
        Transaction.resetLatestIdCounter();
        BlockchainTransactionPool.reset();
        TestEnd.clearGlobalState();
        leader = new TestEnd(1);
        replica = new TestEnd(2);
    }

    @Test
    void localPoolsAreIndependentAndQcDoesNotRemoveTransactions() {
        Transaction transaction = transaction();
        assertTrue(leader.receiveTransaction(transaction));
        assertTrue(replica.receiveTransaction(transaction));
        assertTrue(leader.TxnPool.contains(transaction));
        assertTrue(replica.TxnPool.contains(transaction));

        Block proposal = block(leader, transaction);
        leader.lock(proposal);
        replica.lock(proposal);
        leader.certify(proposal);

        assertTrue(leader.TxnPool.contains(transaction));
        assertTrue(replica.TxnPool.contains(transaction));
        assertFalse(leader.isPackable(transaction));
        assertFalse(replica.isPackable(transaction));
        assertEquals(0, BlockchainTransactionPool.size());
    }

    @Test
    void proposalImportIsLocalAndLaterRawOnlyUpgradesObservation() {
        Transaction transaction = transaction();
        Block proposal = block(leader, transaction);

        replica.lock(proposal);
        assertTrue(replica.TxnPool.contains(transaction));
        assertFalse(leader.TxnPool.contains(transaction));
        assertEquals(1, replica.proposalImportedObservationCount);
        assertEquals(0, replica.rawObservationCount);

        assertFalse(replica.receiveTransaction(transaction));
        assertEquals(1, replica.TxnPool.size());
        assertEquals(1, replica.rawObservationCount);
    }

    @Test
    void replicaCommitOnlyCleansReplicaAndLeaderCommitArchivesGlobally() {
        Transaction transaction = transaction();
        leader.receiveTransaction(transaction);
        replica.receiveTransaction(transaction);
        Block proposal = block(leader, transaction);
        leader.lock(proposal);
        replica.lock(proposal);
        leader.certify(proposal);

        replica.commit(proposal);
        assertTrue(leader.TxnPool.contains(transaction));
        assertFalse(replica.TxnPool.contains(transaction));
        assertEquals(0, BlockchainTransactionPool.size());
        assertTrue(TestEnd.isGloballyClaimed(transaction));

        leader.commit(proposal);
        assertFalse(leader.TxnPool.contains(transaction));
        assertTrue(BlockchainTransactionPool.contains(transaction));
        assertEquals(proposal.getId(), BlockchainTransactionPool.committedBlockId(transaction.getId()));
        assertFalse(TestEnd.isGloballyClaimed(transaction));
    }

    @Test
    void explicitAbandonUnlocksUncertifiedButRejectsCertifiedProposal() {
        Transaction first = transaction();
        leader.receiveTransaction(first);
        Block abandoned = block(leader, first);
        leader.lock(abandoned);
        assertFalse(leader.isPackable(first));
        leader.abandon(abandoned.getId());
        assertTrue(leader.isPackable(first));
        assertFalse(BlockchainTransactionPool.contains(first));

        Transaction second = transaction();
        leader.receiveTransaction(second);
        Block certified = block(leader, second);
        leader.lock(certified);
        leader.certify(certified);
        assertThrows(IllegalStateException.class, () -> leader.abandon(certified.getId()));
        assertFalse(leader.isPackable(second));
    }

    @Test
    void compatibilityExpiryHooksDoNotReleaseProposalClaims() {
        Transaction transaction = transaction();
        leader.receiveTransaction(transaction);
        Block proposal = block(leader, transaction);
        leader.lock(proposal);

        leader.runCompatibilityExpiryHooks();

        assertFalse(leader.isPackable(transaction));
        assertTrue(TestEnd.isGloballyClaimed(transaction));
        leader.abandon(proposal.getId());
        assertTrue(leader.isPackable(transaction));
    }

    @Test
    void leaderArchiveRejectsTransactionCommittedByAnotherBlock() {
        Transaction transaction = transaction();
        Block first = block(leader, transaction);
        Block conflicting = block(leader, transaction);
        BlockchainTransactionPool.recordLeaderCommittedBlock(leader, first);
        assertThrows(
                IllegalStateException.class,
                () -> BlockchainTransactionPool.recordLeaderCommittedBlock(leader, conflicting)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> BlockchainTransactionPool.recordLeaderCommittedBlock(replica, first)
        );
    }

    @Test
    void lateRawCannotReenterAfterLocalOrLeaderCommit() {
        Transaction transaction = transaction();
        leader.receiveTransaction(transaction);
        replica.receiveTransaction(transaction);
        Block proposal = block(leader, transaction);
        leader.lock(proposal);
        replica.lock(proposal);
        leader.commit(proposal);

        assertFalse(leader.receiveTransaction(transaction));
        assertFalse(replica.receiveTransaction(transaction));
        assertFalse(leader.TxnPool.contains(transaction));
        // Leader commit must not remotely mutate an existing replica pool.
        assertTrue(replica.TxnPool.contains(transaction));

        TestEnd lateReplica = new TestEnd(3);
        lateReplica.lock(proposal);
        assertFalse(lateReplica.TxnPool.contains(transaction));
    }

    @Test
    void localCommitReleasesPendingAndRawObservationReferencesButKeepsCompactRejection() {
        Transaction transaction = transaction();
        leader.receiveTransaction(transaction);
        assertTrue(leader.TxnSet.contains(transaction));
        assertTrue(leader.isRawObserved(transaction));

        Block proposal = block(leader, transaction);
        leader.lock(proposal);
        leader.commit(proposal);

        assertFalse(leader.TxnSet.contains(transaction));
        assertFalse(leader.isRawObserved(transaction));
        assertTrue(leader.isLocallyCommitted(transaction));
        assertFalse(leader.receiveTransaction(transaction));
        assertFalse(leader.TxnPool.contains(transaction));
    }

    @Test
    void resetClearsLocalAndGlobalTransactionState() {
        Transaction transaction = transaction();
        leader.receiveTransaction(transaction);
        replica.receiveTransaction(transaction);
        Block proposal = block(leader, transaction);
        leader.lock(proposal);
        replica.lock(proposal);
        leader.certify(proposal);
        leader.commit(proposal);

        leader.reset();
        replica.reset();
        TestEnd.clearGlobalState();

        assertTrue(leader.TxnPool.isEmpty());
        assertTrue(replica.TxnPool.isEmpty());
        assertFalse(TestEnd.isGloballyClaimed(transaction));
        assertFalse(BlockchainTransactionPool.contains(transaction));
    }

    private Transaction transaction() {
        return new Transaction(null, leader, 1L, 100L, 1.0, 0.1, false);
    }

    private Block block(TestEnd proposer, Transaction... transactions) {
        return new Block(
                null,
                proposer,
                2L,
                Block.calculatePackedBlockSize(transactions.length),
                new LinkedHashSet<>(List.of(transactions))
        );
    }

    private static final class TestEnd extends End {
        private int proposalImportedObservationCount;
        private int rawObservationCount;

        private TestEnd(int nodeId) {
            super(nodeId, 0, EndRoutingTable.class.getName(), 0, "");
        }

        private void lock(Block block) {
            lockTransactionsForBlock(block);
        }

        private void certify(Block block) {
            certifyTransactionsForBlock(block);
        }

        private void commit(Block block) {
            commitTransactionsForBlock(block);
        }

        private void abandon(int blockId) {
            abandonProposal(blockId);
        }

        private void runCompatibilityExpiryHooks() {
            releaseExpiredTransactionLocks();
            releaseExpiredGlobalTransactionLocks();
        }

        private boolean isPackable(Transaction transaction) {
            return packableTransactionsSnapshot().contains(transaction);
        }

        private boolean isRawObserved(Transaction transaction) {
            return locallyObservedTransactionIds.contains(transaction.getId());
        }

        private boolean isLocallyCommitted(Transaction transaction) {
            return committedTxnSet.contains(transaction);
        }

        @Override
        protected void onTransactionImportedByProposal(Block sourceBlock, Transaction transaction) {
            proposalImportedObservationCount++;
        }

        @Override
        protected void onTransactionObservedFromReceivePath(Transaction transaction) {
            rawObservationCount++;
        }

        private static void clearGlobalState() {
            clearGlobalTransactionClaimState();
        }

        private static boolean isGloballyClaimed(Transaction transaction) {
            return globallyLockedTxnIds.contains(transaction.getId());
        }
    }
}
