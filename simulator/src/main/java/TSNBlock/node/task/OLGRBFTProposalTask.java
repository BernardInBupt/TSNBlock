package TSNBlock.node.task;

import TSNBlock.node.node.OLGRBFTEnd;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.OLGRBFTBlock;

/**
 * OLGR-BFT proposal 消息。
 *
 * 继承 ISS proposal 载荷是为了复用现有共识广播识别和真实 TCP 分片路径；协议标签单独改为
 * OLGR-BFT，使 ConsensusTimeBreakdown 不会把 OLGR 的处理/通信误并入 ISSHotStuff。
 */
public class OLGRBFTProposalTask extends ISSHotStuffProposalTask {
    public OLGRBFTProposalTask(
            OLGRBFTEnd from,
            OLGRBFTEnd to,
            int payload,
            OLGRBFTBlock proposalBlock,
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
                proposalBlock,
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
    public OLGRBFTBlock getProposalBlock() {
        return (OLGRBFTBlock) super.getProposalBlock();
    }
}
