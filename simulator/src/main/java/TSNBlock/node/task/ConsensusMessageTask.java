package TSNBlock.node.task;

import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;

/**
 * 协议中立的共识消息基类。
 * 网络层和 Timer 可以读取这些元数据，而不需要硬编码 PBFTVoteBlockTask。
 */
public abstract class ConsensusMessageTask extends TCPMessageTask {
    // 共识消息发起时刻，用于统计 proposal/vote 从产生到完成的时延。
    private final long originTime;
    // PBFT 中表示 round/phase 相关轮次，HotStuff 中表示 view。
    private final long roundOrView;
    // 协议名和调试标签用于统一日志输出。
    private final String protocolName;
    private final String debugTag;

    protected ConsensusMessageTask(
            End from,
            End to,
            int payload,
            TCP connection,
            SPLabel allocatedSPLabel,
            SP peerSP,
            long originTime,
            long roundOrView,
            String protocolName,
            String debugTag
    ) {
        super(from, to, payload, connection, allocatedSPLabel, peerSP);
        this.originTime = originTime;
        this.roundOrView = roundOrView;
        this.protocolName = protocolName;
        this.debugTag = debugTag;
    }

    public long getOriginTime() {
        return originTime;
    }

    public long getRoundOrView() {
        return roundOrView;
    }

    public String getProtocolName() {
        return protocolName;
    }

    public String getDebugTag() {
        return debugTag;
    }
}
