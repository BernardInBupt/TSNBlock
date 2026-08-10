package TSNBlock.node.task;

import TSNBlock.node.node.OLGRBFTEnd;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.OLGRBFTBlock;
import TSNBlock.node.structure.QuorumCertificate;

/**
 * OLGR-BFT 的分布式 Year QC 通告。
 *
 * 每个 Segment owner 在形成自己的 Year QC 后，只向其它 owner leaders 通告该 QC。每个 owner
 * 独立收齐同一 Year 的 P 个 QC，再启动自己负责的下一 Year Segment，因此没有 node1 中央协调器。
 * 该消息不是区块 proposal 广播，不进入现有 CommunicationTime；其等待时间自然落入 Uncounted。
 */
public class OLGRBFTYearQcAnnouncementTask extends ConsensusMessageTask {
    private final int year;
    private final int segmentId;
    private final QuorumCertificate quorumCertificate;

    public OLGRBFTYearQcAnnouncementTask(
            OLGRBFTEnd from,
            OLGRBFTEnd to,
            int payload,
            long originTime,
            int year,
            int segmentId,
            QuorumCertificate quorumCertificate,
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
                quorumCertificate == null ? 0L : quorumCertificate.getView(),
                "OLGR-BFT",
                "year-qc"
        );
        this.year = year;
        this.segmentId = segmentId;
        this.quorumCertificate = quorumCertificate;
    }

    public int getYear() {
        return year;
    }

    public int getSegmentId() {
        return segmentId;
    }

    public QuorumCertificate getQuorumCertificate() {
        return quorumCertificate;
    }

    public OLGRBFTBlock getCertifiedBlock() {
        if (quorumCertificate == null || !(quorumCertificate.getCertifiedBlock() instanceof OLGRBFTBlock)) {
            return null;
        }
        return (OLGRBFTBlock) quorumCertificate.getCertifiedBlock();
    }
}
