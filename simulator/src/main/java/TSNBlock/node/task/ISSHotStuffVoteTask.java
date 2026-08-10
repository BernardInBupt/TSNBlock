package TSNBlock.node.task;

import TSNBlock.node.node.ISSHotStuffEnd;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.ISSHotStuffBlock;

/**
 * ISS-HotStuff vote 消息。
 * replica 对某个 segment 的 proposal 投票，segment leader 收集到 quorum 后形成该 segment-local QC。
 */
public class ISSHotStuffVoteTask extends ConsensusMessageTask {
    // 被投票的 block 是 QC 聚合对象，leader 按 block id 去重计票。
    private final ISSHotStuffBlock votedBlock;
    // 保留 segment/SN，避免后续扩展调度或日志时误把不同 segment 的 vote 混在一起。
    private final int segmentId;
    private final int sequenceNumber;

    public ISSHotStuffVoteTask(
            ISSHotStuffEnd from,
            ISSHotStuffEnd to,
            int payload,
            ISSHotStuffBlock votedBlock,
            long originTime,
            long view,
            int segmentId,
            int sequenceNumber,
            SP peerSP,
            SPLabel allocatedSPLabel
    ) {
        this(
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
                "ISS-HOTSTUFF"
        );
    }

    /**
     * 为 ISS 派生协议开放协议标签，避免 OLGR-BFT 为完全相同的 vote 载荷复制网络实现。
     * protocolName 只影响日志与统计归类，不改变 vote 的接收者、payload、TCP 连接或重传行为。
     */
    protected ISSHotStuffVoteTask(
            ISSHotStuffEnd from,
            ISSHotStuffEnd to,
            int payload,
            ISSHotStuffBlock votedBlock,
            long originTime,
            long view,
            int segmentId,
            int sequenceNumber,
            SP peerSP,
            SPLabel allocatedSPLabel,
            String protocolName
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
                protocolName,
                "vote"
        );
        this.votedBlock = votedBlock;
        this.segmentId = segmentId;
        this.sequenceNumber = sequenceNumber;
    }

    public ISSHotStuffBlock getVotedBlock() {
        return votedBlock;
    }

    public int getSegmentId() {
        return segmentId;
    }

    public int getSequenceNumber() {
        return sequenceNumber;
    }
}
