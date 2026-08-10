package TSNBlock.node.task;

import TSNBlock.node.node.OLGRBFTEnd;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;

/**
 * OLGR 动态成员控制消息。
 *
 * <p>当前只需要显式模拟缩容通知和 ACK；扩容通过新 Segment 的正常 genesis/dummy proposal
 * 传播成员事实。控制消息复用真实 TCP/MPTCP 路径，但不属于区块 proposal，因此不计入现有
 * proposal CommunicationTime。</p>
 */
public class OLGRBFTMembershipTask extends ConsensusMessageTask {
    public enum Kind {
        SHRINK_NOTICE,
        SHRINK_ACK
    }

    private final Kind kind;
    private final long eventId;
    private final int triggerYear;
    private final int changedSegmentId;

    public OLGRBFTMembershipTask(
            OLGRBFTEnd from,
            OLGRBFTEnd to,
            int payload,
            long originTime,
            Kind kind,
            long eventId,
            int triggerYear,
            int changedSegmentId,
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
                eventId,
                "OLGR-BFT",
                "membership-" + kind.name().toLowerCase()
        );
        this.kind = kind;
        this.eventId = eventId;
        this.triggerYear = triggerYear;
        this.changedSegmentId = changedSegmentId;
    }

    public Kind getKind() {
        return kind;
    }

    public long getEventId() {
        return eventId;
    }

    public int getTriggerYear() {
        return triggerYear;
    }

    public int getChangedSegmentId() {
        return changedSegmentId;
    }
}
