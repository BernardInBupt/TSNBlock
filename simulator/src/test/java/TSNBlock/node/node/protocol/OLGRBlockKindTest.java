package TSNBlock.node.node.protocol;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OLGRBlockKindTest {

    @Test
    void tsQuotaDummyIsAPrivateNonSequenceNoTransactionLifecycleBlock() {
        assertTrue(OLGRBlockKind.TS_QUOTA_DUMMY.isLifecycleBlock());
        assertFalse(OLGRBlockKind.TS_QUOTA_DUMMY.carriesTransactions());
        assertFalse(OLGRBlockKind.TS_QUOTA_DUMMY.occupiesGlobalSequence());
    }
}
