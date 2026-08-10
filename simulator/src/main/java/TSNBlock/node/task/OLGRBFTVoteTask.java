package TSNBlock.node.task;

import TSNBlock.node.node.OLGRBFTEnd;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.OLGRBFTBlock;

/** OLGR-BFT replica 对某个 Segment/Year proposal 的投票消息。 */
public class OLGRBFTVoteTask extends ISSHotStuffVoteTask {
    public OLGRBFTVoteTask(
            OLGRBFTEnd from,
            OLGRBFTEnd to,
            int payload,
            OLGRBFTBlock votedBlock,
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
                votedBlock,
                originTime,
                view,
                segmentId,
                sequenceNumber,
                peerSP,
                allocatedSPLabel,
                "OLGR-BFT"
        );
    }

    @Override
    public OLGRBFTBlock getVotedBlock() {
        return (OLGRBFTBlock) super.getVotedBlock();
    }
}
