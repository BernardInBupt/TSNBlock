package TSNBlock.node.task;

import TSNBlock.node.node.HotStuffEnd;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.HotStuffBlock;

/**
 * HotStuff vote 消息。
 * replica 对当前 proposal 投票，但消息发送给下一 view leader，由它聚合 QC。
 */
public class HotStuffVoteTask extends ConsensusMessageTask {
    // 被投票证明的 proposal block。
    private final HotStuffBlock votedBlock;

    public HotStuffVoteTask(
            HotStuffEnd from,
            HotStuffEnd to,
            int payload,
            HotStuffBlock votedBlock,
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
                "vote"
        );
        this.votedBlock = votedBlock;
    }

    public HotStuffBlock getVotedBlock() {
        return votedBlock;
    }
}
