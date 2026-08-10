package TSNBlock.node.structure;

import TSNBlock.node.node.OLGRBFTEnd;
import TSNBlock.node.node.protocol.OLGRBlockKind;

import java.util.Set;

import static TSNBlock.simulator.Main.GENESIS_SIZE;

/**
 * OLGR-BFT 区块。
 *
 * 该类型继承 ISSHotStuffBlock，以继续复用 sequence/segment/bucket 元数据和 HotStuff parent/QC 骨架。
 * 父类字段名仍叫 epoch，但在 OLGR-BFT 对外语义中统一称为 Year；getYear() 是唯一推荐的业务读取入口。
 * OLGR 的正常区块永远不是 tail dummy，同一 Segment 的真实区块会跨 Year 直接形成连续 HotStuff 链。
 */
public class OLGRBFTBlock extends ISSHotStuffBlock {
    private final long membershipVersion;
    private final long segmentChainHeight;
    private final OLGRBlockKind blockKind;
    private final long lifecycleEventId;

    public OLGRBFTBlock(
            OLGRBFTBlock parent,
            OLGRBFTEnd proposer,
            long time,
            long size,
            Set<Transaction> txns,
            long view,
            QuorumCertificate justifyQC,
            int year,
            int segmentId,
            int sequenceNumber,
            int bucketId,
            boolean timeoutPlaceholder
    ) {
        this(
                parent,
                proposer,
                time,
                size,
                txns,
                view,
                justifyQC,
                year,
                segmentId,
                sequenceNumber,
                bucketId,
                timeoutPlaceholder,
                0L,
                view,
                timeoutPlaceholder ? OLGRBlockKind.TIMEOUT_PLACEHOLDER : OLGRBlockKind.REAL,
                -1L
        );
    }

    public OLGRBFTBlock(
            OLGRBFTBlock parent,
            OLGRBFTEnd proposer,
            long time,
            long size,
            Set<Transaction> txns,
            long view,
            QuorumCertificate justifyQC,
            int year,
            int segmentId,
            int sequenceNumber,
            int bucketId,
            boolean timeoutPlaceholder,
            long membershipVersion,
            long segmentChainHeight,
            OLGRBlockKind blockKind,
            long lifecycleEventId
    ) {
        super(
                parent,
                proposer,
                time,
                size,
                txns,
                view,
                justifyQC,
                year,
                segmentId,
                sequenceNumber,
                bucketId,
                false,
                timeoutPlaceholder
        );
        this.membershipVersion = membershipVersion;
        this.segmentChainHeight = segmentChainHeight;
        this.blockKind = blockKind;
        this.lifecycleEventId = lifecycleEventId;
        if (blockKind == null || timeoutPlaceholder != (blockKind == OLGRBlockKind.TIMEOUT_PLACEHOLDER)) {
            throw new IllegalArgumentException("Inconsistent OLGR block kind/placeholder flag");
        }
    }

    public static OLGRBFTBlock genesisBlock(OLGRBFTEnd proposer) {
        // Genesis 是所有 Segment 共享的特殊链根，不属于任何 Year/Segment/SN，也不是 tail dummy。
        return new OLGRBFTBlock(
                null,
                proposer,
                0L,
                GENESIS_SIZE,
                null,
                0L,
                null,
                -1,
                -1,
                -1,
                -1,
                false,
                0L,
                0L,
                OLGRBlockKind.SEGMENT_GENESIS,
                -1L
        );
    }

    @Override
    public OLGRBFTBlock getParent() {
        return (OLGRBFTBlock) super.getParent();
    }

    public int getYear() {
        return getEpoch();
    }

    public long getMembershipVersion() {
        return membershipVersion;
    }

    public long getSegmentChainHeight() {
        return segmentChainHeight;
    }

    public OLGRBlockKind getBlockKind() {
        return blockKind;
    }

    public long getLifecycleEventId() {
        return lifecycleEventId;
    }

    @Override
    public boolean isDummy() {
        return blockKind == OLGRBlockKind.TIMEOUT_PLACEHOLDER
                || blockKind == OLGRBlockKind.JOIN_DUMMY
                || blockKind == OLGRBlockKind.DRAIN_DUMMY
                || blockKind == OLGRBlockKind.TS_QUOTA_DUMMY;
    }
}
