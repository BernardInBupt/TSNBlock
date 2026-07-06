package TSNBlock.node.task;

import TSNBlock.node.node.HotStuffEnd;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.HotStuffBlock;

/**
 * HotStuff proposal 消息。
 * 当前 view leader 广播 proposal，replica 收到后检查安全规则并投票给下一 view leader。
 */
public class HotStuffProposalTask extends ConsensusMessageTask {
    // proposal 内部携带完整 HotStuffBlock，其中包含 parent 和 justifyQC。
    private final HotStuffBlock proposalBlock;

    public HotStuffProposalTask(
            HotStuffEnd from,
            HotStuffEnd to,
            int payload,
            HotStuffBlock proposalBlock,
            long originTime,
            long view,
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
                "HOTSTUFF",
                "proposal"
        );
        this.proposalBlock = proposalBlock;
    }

    public HotStuffBlock getProposalBlock() {
        return proposalBlock;
    }
}
