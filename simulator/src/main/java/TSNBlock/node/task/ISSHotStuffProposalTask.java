package TSNBlock.node.task;

import TSNBlock.node.node.ISSHotStuffEnd;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.ISSHotStuffBlock;

/**
 * ISS-HotStuff proposal 消息。
 * segment leader 广播 proposal，消息额外带 segment/SN，避免不同 segment 的投票和 QC 聚合串线。
 */
public class ISSHotStuffProposalTask extends ConsensusMessageTask {
    // proposalBlock 内携带 parent 和 justifyQC，replica 可直接执行 safeNode/commit 检查。
    private final ISSHotStuffBlock proposalBlock;
    // segmentId/SN 冗余记录在消息层，便于调试和后续网络层分类统计。
    private final int segmentId;
    private final int sequenceNumber;

    public ISSHotStuffProposalTask(
            ISSHotStuffEnd from,
            ISSHotStuffEnd to,
            int payload,
            ISSHotStuffBlock proposalBlock,
            long originTime,
            long view,
            int segmentId,
            int sequenceNumber,
            SP peerSP,
            SPLabel allocatedSPLabel
    ) {
        super(
                from,
                to,
                payload,
                ((EndRoutingTable) from.getRoutingTable()).TCPs.get(to.getNodeID()),
                allocatedSPLabel,
                peerSP,
                originTime,
                view,
                "ISS-HOTSTUFF",
                "proposal"
        );
        this.proposalBlock = proposalBlock;
        this.segmentId = segmentId;
        this.sequenceNumber = sequenceNumber;
    }

    public ISSHotStuffBlock getProposalBlock() {
        return proposalBlock;
    }

    public int getSegmentId() {
        return segmentId;
    }

    public int getSequenceNumber() {
        return sequenceNumber;
    }
}
