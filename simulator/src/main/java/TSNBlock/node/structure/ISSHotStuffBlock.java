package TSNBlock.node.structure;

import TSNBlock.node.node.ISSHotStuffEnd;

import java.util.Set;

import static TSNBlock.simulator.Main.GENESIS_SIZE;

/**
 * ISS-HotStuff 区块。
 * 在普通 HotStuffBlock 的 parent/view/justifyQC 之外，额外携带 ISS 的 epoch/segment/SN 元数据。
 */
public class ISSHotStuffBlock extends HotStuffBlock {
    // epoch 表示一批并行 segment 的生命周期，segmentId 表示该块属于哪条并行子日志。
    private final int epoch;
    private final int segmentId;
    // sequenceNumber 是 ISS 全局日志位置；timeout placeholder 也占用真实 SN，只是其值为 ⊥。
    private final int sequenceNumber;
    // bucketId 只保留为调试标签，真正的 bucket authority 由 epoch/segment 计算得到，不再由该字段单独决定。
    private final int bucketId;
    // tailDummy 只用于补足 3-chain 深度；timeoutPlaceholder 则代表某个真实 sequence slot 最终装载了 ⊥。
    private final boolean tailDummy;
    private final boolean timeoutPlaceholder;
    private final boolean dummy;

    public ISSHotStuffBlock(
            ISSHotStuffBlock parent,
            ISSHotStuffEnd proposer,
            long time,
            long size,
            Set<Transaction> txns,
            long view,
            QuorumCertificate justifyQC,
            int epoch,
            int segmentId,
            int sequenceNumber,
            int bucketId,
            boolean tailDummy,
            boolean timeoutPlaceholder
    ) {
        super(parent, proposer, time, size, txns, view, justifyQC);
        // 这些字段不参与普通 Block 高度计算，只用于 ISS 层恢复全局日志顺序。
        this.epoch = epoch;
        this.segmentId = segmentId;
        this.sequenceNumber = sequenceNumber;
        this.bucketId = bucketId;
        this.tailDummy = tailDummy;
        this.timeoutPlaceholder = timeoutPlaceholder;
        this.dummy = tailDummy || timeoutPlaceholder;
    }

    public static ISSHotStuffBlock genesisBlock(ISSHotStuffEnd proposer) {
        // genesis 不属于任何真实 segment/SN，因此用 -1 标记 ISS 元数据。
        return new ISSHotStuffBlock(null, proposer, 0, GENESIS_SIZE, null,
                0L, null, 0, -1, -1, -1, true, false);
    }

    @Override
    public ISSHotStuffBlock getParent() {
        return (ISSHotStuffBlock) super.getParent();
    }

    public int getEpoch() {
        return epoch;
    }

    public int getSegmentId() {
        return segmentId;
    }

    public int getSequenceNumber() {
        return sequenceNumber;
    }

    public int getBucketId() {
        return bucketId;
    }

    public boolean isDummy() {
        return dummy;
    }

    public boolean isTailDummy() {
        return tailDummy;
    }

    public boolean isTimeoutPlaceholder() {
        return timeoutPlaceholder;
    }
}
