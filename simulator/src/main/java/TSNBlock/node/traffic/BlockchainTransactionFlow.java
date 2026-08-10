package TSNBlock.node.traffic;

import TSNBlock.node.node.End;

import java.util.Random;

import static TSNBlock.settings.SimulationConfiguration.*;

/**
 * 区块链交易到达流。
 * 它使用和一般背景流相同的单高斯泊松模型，并通过 BLOCKCHAIN_TRANSACTION_RATE_RATIO
 * 应用当前实验的新基准倍率。
 */
public class BlockchainTransactionFlow {
    private final int flowId;
    private final End ingressNode;
    private final Random random;

    public BlockchainTransactionFlow(int flowId, End ingressNode, long seed) {
        this.flowId = flowId;
        this.ingressNode = ingressNode;
        this.random = new Random(seed);
    }

    public int getFlowId() {
        return flowId;
    }

    public End getIngressNode() {
        return ingressNode;
    }

    public long sampleNextArrivalTime(long currentTime) {
        return PoissonTrafficProfile.sampleNextArrivalTime(
                random,
                currentTime,
                BLOCKCHAIN_TRANSACTION_RATE_RATIO,
                BACKGROUND_TRAFFIC_END_TIME
        );
    }

    public double sampleValue() {
        return 1.0 + random.nextDouble();
    }

    public double sampleFee() {
        return 0.001 + random.nextDouble() * 0.01;
    }

    public boolean sampleTimeSensitive() {
        // 每条交易流独立采样 TimeSensitive 标记，避免所有流在同一时刻同步触发低时延出块。
        return random.nextDouble() < TIME_SENSITIVE_TRANSACTION_RATIO;
    }
}
