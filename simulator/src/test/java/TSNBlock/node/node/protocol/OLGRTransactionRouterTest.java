package TSNBlock.node.node.protocol;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OLGRTransactionRouterTest {

    @Test
    void normalModeExactlyPreservesHistoricalRotation() {
        OLGRTransactionRouter router = new OLGRTransactionRouter(OLGRBFTMode.NORMAL, 4);

        for (int year = 0; year < 8; year++) {
            for (int transactionId = -8; transactionId < 16; transactionId++) {
                int expectedBucket = Math.floorMod(transactionId, 4);
                int expectedSegment = Math.floorMod(expectedBucket + year, 4);
                assertEquals(expectedBucket, router.bucketId(transactionId, false));
                assertEquals(expectedBucket, router.bucketId(transactionId, true));
                assertEquals(expectedSegment, router.ownerSegment(year, transactionId, false));
                assertEquals(expectedSegment, router.ownerSegment(year, transactionId, true));
            }
        }
        for (int segmentId = 0; segmentId < 4; segmentId++) {
            assertEquals(OLGRTransactionRouter.SegmentType.NORMAL, router.segmentType(segmentId));
        }
    }

    @Test
    void tsModeP2PermanentlySeparatesTransactionClasses() {
        OLGRTransactionRouter router = new OLGRTransactionRouter(OLGRBFTMode.TS, 2);

        for (int year = 0; year < 8; year++) {
            for (int transactionId = 0; transactionId < 32; transactionId++) {
                assertEquals(0, router.bucketId(transactionId, true));
                assertEquals(0, router.ownerSegment(year, transactionId, true));
                assertEquals(1, router.bucketId(transactionId, false));
                assertEquals(1, router.ownerSegment(year, transactionId, false));
            }
            assertEquals(0, router.primaryAssignedBucket(year, 0));
            assertEquals(1, router.primaryAssignedBucket(year, 1));
        }
        assertEquals(OLGRTransactionRouter.SegmentType.TS, router.segmentType(0));
        assertEquals(OLGRTransactionRouter.SegmentType.NORMAL, router.segmentType(1));
    }

    @Test
    void tsModeP4RotatesNormalBucketsOnlyAcrossNormalSegments() {
        OLGRTransactionRouter router = new OLGRTransactionRouter(OLGRBFTMode.TS, 4);

        for (int year = 0; year < 9; year++) {
            assertEquals(0, router.ownerSegmentForBucket(year, 0));
            for (int bucketId = 1; bucketId < 4; bucketId++) {
                int owner = router.ownerSegmentForBucket(year, bucketId);
                assertTrue(owner >= 1 && owner <= 3);
            }
            for (int transactionId = 0; transactionId < 32; transactionId++) {
                assertEquals(0, router.ownerSegment(year, transactionId, true));
                assertTrue(router.ownerSegment(year, transactionId, false) >= 1);
            }
        }
    }

    @Test
    void invalidModesAndTsP1FailFast() {
        assertEquals(OLGRBFTMode.TS, OLGRBFTMode.parse("ts"));
        assertEquals(OLGRBFTMode.NORMAL, OLGRBFTMode.parse(" Normal "));
        assertThrows(IllegalArgumentException.class, () -> OLGRBFTMode.parse("dedicated"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new OLGRTransactionRouter(OLGRBFTMode.TS, 1)
        );
    }

    @Test
    void proposalAssignmentRejectsCrossTypeAndWrongBucketTransactions() {
        OLGRTransactionRouter router = new OLGRTransactionRouter(OLGRBFTMode.TS, 2);
        OLGRTransactionRouter.TransactionDescriptor ts =
                new OLGRTransactionRouter.TransactionDescriptor(10, true);
        OLGRTransactionRouter.TransactionDescriptor normal =
                new OLGRTransactionRouter.TransactionDescriptor(11, false);

        assertTrue(router.isValidProposalAssignment(3, 0, 0, List.of(ts)));
        assertTrue(router.isValidProposalAssignment(3, 1, 1, List.of(normal)));
        assertFalse(router.isValidProposalAssignment(3, 0, 0, List.of(normal)));
        assertFalse(router.isValidProposalAssignment(3, 1, 1, List.of(ts)));
        assertFalse(router.isValidProposalAssignment(3, 0, 1, List.of(ts)));
        assertFalse(router.isValidProposalAssignment(3, 1, 0, List.of(normal)));

        // Bootstrap Years may emit empty real blocks, but their bucket metadata remains typed.
        assertTrue(router.isValidProposalAssignment(0, 0, 0, List.of()));
        assertTrue(router.isValidProposalAssignment(2, 1, 1, List.of()));
    }
}
