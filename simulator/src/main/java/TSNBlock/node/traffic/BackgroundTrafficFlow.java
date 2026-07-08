package TSNBlock.node.traffic;

import TSNBlock.node.node.End;

import java.util.Random;

import static TSNBlock.settings.SimulationConfiguration.*;

/**
 * 一条独立的非齐次泊松背景流。
 * 每条流固定 source/destination，并独立采样到达时间，避免所有背景流同步爆发。
 */
public class BackgroundTrafficFlow {
    private final int flowId;
    private final End source;
    private final End destination;
    private final boolean outerDestination;
    private final Random random;

    public BackgroundTrafficFlow(int flowId, End source, End destination, boolean outerDestination, long seed) {
        this.flowId = flowId;
        this.source = source;
        this.destination = destination;
        this.outerDestination = outerDestination;
        this.random = new Random(seed);
    }

    public int getFlowId() {
        return flowId;
    }

    public End getSource() {
        return source;
    }

    public End getDestination() {
        return destination;
    }

    public boolean isOuterDestination() {
        return outerDestination;
    }

    public long sampleNextArrivalTime(long currentTime) {
        // 一般背景流使用完整的单高斯泊松强度，交易流会在独立类中按 20% 缩放。
        return PoissonTrafficProfile.sampleNextArrivalTime(random, currentTime, 1.0, BACKGROUND_TRAFFIC_END_TIME);
    }

    public int samplePayloadBytes() {
        // 有界 log-normal 能表达“一般请求多数较小、少量较大”的网络负载特征。
        double normal = random.nextGaussian() * BACKGROUND_TRAFFIC_PAYLOAD_LOGNORMAL_SIGMA;
        double payload = BACKGROUND_TRAFFIC_PAYLOAD_MEDIAN_BYTES * Math.exp(normal);
        int boundedPayload = (int) Math.round(payload);
        boundedPayload = Math.max(BACKGROUND_TRAFFIC_PAYLOAD_MIN_BYTES, boundedPayload);
        return Math.min(BACKGROUND_TRAFFIC_PAYLOAD_MAX_BYTES, boundedPayload);
    }

}
