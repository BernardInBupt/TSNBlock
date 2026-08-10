package TSNBlock.node.node.protocol;

import java.util.Objects;

/**
 * Pure OLGR-BFT transaction-to-bucket/Segment routing logic.
 *
 * <p>All proposal construction, transaction-arrival wake-up and replica proposal validation must
 * use this class. Keeping the rule in one place prevents a leader from constructing a block under
 * one ownership formula while replicas validate it under another.</p>
 */
public final class OLGRTransactionRouter {
    public enum SegmentType {
        NORMAL,
        TS
    }

    private final OLGRBFTMode mode;
    private final int parallelLeaderCount;

    public OLGRTransactionRouter(OLGRBFTMode mode, int parallelLeaderCount) {
        this.mode = Objects.requireNonNull(mode, "mode");
        if (parallelLeaderCount < 1) {
            throw new IllegalArgumentException("OLGR parallel leader count must be positive");
        }
        if (mode == OLGRBFTMode.TS && parallelLeaderCount < 2) {
            throw new IllegalArgumentException("OLGR TS mode requires at least two Segments (P >= 2)");
        }
        this.parallelLeaderCount = parallelLeaderCount;
    }

    public OLGRBFTMode mode() {
        return mode;
    }

    public int bucketCount() {
        return parallelLeaderCount;
    }

    public int normalBucketCount() {
        return mode == OLGRBFTMode.TS ? parallelLeaderCount - 1 : parallelLeaderCount;
    }

    public SegmentType segmentType(int segmentId) {
        validateSegmentId(segmentId);
        return mode == OLGRBFTMode.TS && segmentId == 0 ? SegmentType.TS : SegmentType.NORMAL;
    }

    /**
     * Returns the transaction's deterministic logical bucket.
     *
     * <p>NORMAL is byte-for-byte equivalent to the historical {@code transactionId mod P} rule.
     * In TS mode bucket 0 is dedicated and never rotates: every TimeSensitive transaction enters
     * it, while normal transactions are distributed only across buckets {@code 1..P-1}.</p>
     */
    public int bucketId(int transactionId, boolean timeSensitive) {
        if (mode == OLGRBFTMode.TS) {
            if (timeSensitive) {
                return 0;
            }
            return 1 + Math.floorMod(transactionId, parallelLeaderCount - 1);
        }
        return Math.floorMod(transactionId, parallelLeaderCount);
    }

    /**
     * Returns the owner Segment for a logical bucket in a Year.
     *
     * <p>In TS mode Segment 0 permanently owns dedicated bucket 0. The other buckets rotate only
     * over Segment {@code 1..P-1}; consequently neither transaction class can cross the TS/normal
     * boundary at a Year transition.</p>
     */
    public int ownerSegmentForBucket(int year, int bucketId) {
        if (year < 0) {
            throw new IllegalArgumentException("OLGR Year must be non-negative");
        }
        if (bucketId < 0 || bucketId >= parallelLeaderCount) {
            throw new IllegalArgumentException("Invalid OLGR bucket: " + bucketId);
        }
        if (mode == OLGRBFTMode.TS) {
            if (bucketId == 0) {
                return 0;
            }
            return 1 + Math.floorMod(bucketId - 1 + year, parallelLeaderCount - 1);
        }
        return Math.floorMod(bucketId + year, parallelLeaderCount);
    }

    public int ownerSegment(int year, int transactionId, boolean timeSensitive) {
        return ownerSegmentForBucket(year, bucketId(transactionId, timeSensitive));
    }

    public boolean belongsToSegment(
            int year,
            int segmentId,
            int transactionId,
            boolean timeSensitive
    ) {
        if (segmentId < 0 || segmentId >= parallelLeaderCount || year < 0) {
            return false;
        }
        return ownerSegment(year, transactionId, timeSensitive) == segmentId;
    }

    /** Every current configuration has exactly one logical bucket assigned to each Segment. */
    public int primaryAssignedBucket(int year, int segmentId) {
        validateSegmentId(segmentId);
        for (int bucketId = 0; bucketId < parallelLeaderCount; bucketId++) {
            if (ownerSegmentForBucket(year, bucketId) == segmentId) {
                return bucketId;
            }
        }
        throw new IllegalStateException(
                "No OLGR bucket assigned to Year " + year + ", Segment " + segmentId
        );
    }

    /**
     * Validates both the block's debug bucket and every transaction's routing classification.
     * Bootstrap Years may be empty, but any transaction they do carry must still obey TS isolation.
     */
    public boolean isValidProposalAssignment(
            int year,
            int segmentId,
            int assignedBucketId,
            Iterable<TransactionDescriptor> transactions
    ) {
        if (year < 0 || segmentId < 0 || segmentId >= parallelLeaderCount) {
            return false;
        }
        if (assignedBucketId != primaryAssignedBucket(year, segmentId)) {
            return false;
        }
        for (TransactionDescriptor transaction : transactions) {
            if (transaction == null
                    || bucketId(transaction.id(), transaction.timeSensitive()) != assignedBucketId
                    || !belongsToSegment(year, segmentId, transaction.id(), transaction.timeSensitive())) {
                return false;
            }
        }
        return true;
    }

    private void validateSegmentId(int segmentId) {
        if (segmentId < 0 || segmentId >= parallelLeaderCount) {
            throw new IllegalArgumentException("Invalid OLGR Segment: " + segmentId);
        }
    }

    /** Minimal immutable view used to keep this router independent of simulator transaction state. */
    public record TransactionDescriptor(int id, boolean timeSensitive) {
    }
}
