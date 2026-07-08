package TSNBlock.node.task;

import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;

/**
 * 一次普通背景网络请求。
 * 它继承 TCPMessageTask，因此会复用现有 MTU 分片、ACK/RTO、MPTCP 和 NetDev 队列路径。
 */
public class BackgroundTrafficTask extends TCPMessageTask {
    private final int flowId;
    private final long createdTime;
    private final boolean outerDestination;
    private final String payloadType;

    public BackgroundTrafficTask(
            End from,
            End to,
            int payload,
            TCP connection,
            SPLabel allocatedSPLabel,
            SP peerSP,
            int flowId,
            long createdTime,
            boolean outerDestination,
            String payloadType
    ) {
        super(from, to, payload, connection, allocatedSPLabel, peerSP);
        this.flowId = flowId;
        this.createdTime = createdTime;
        this.outerDestination = outerDestination;
        this.payloadType = payloadType;
    }

    public int getFlowId() {
        return flowId;
    }

    public long getCreatedTime() {
        return createdTime;
    }

    public boolean isOuterDestination() {
        return outerDestination;
    }

    public String getPayloadType() {
        return payloadType;
    }
}
