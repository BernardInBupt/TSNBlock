package TSNBlock.node.task;

import TSNBlock.node.node.Node;
import TSNBlock.node.traffic.BlockchainTransactionFlow;
import TSNBlock.node.traffic.BlockchainTransactionManager;

import static TSNBlock.settings.SimulationConfiguration.BACKGROUND_TRAFFIC_END_TIME;
import static TSNBlock.settings.SimulationConfiguration.ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * 单条区块链交易到达流的生成器任务。
 * 到期后生成一笔交易，并按 20% 缩放后的泊松强度采样下一次交易到达。
 */
public class BlockchainTransactionGeneratorTask extends AbstractScheduledTask {
    private final BlockchainTransactionFlow flow;

    public BlockchainTransactionGeneratorTask(Node scheduledNode, BlockchainTransactionFlow flow, long scheduledTime) {
        super(scheduledNode, 0, scheduledTime);
        this.flow = flow;
    }

    @Override
    public void run() {
        if (!ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC || getCurrentTime() > BACKGROUND_TRAFFIC_END_TIME) {
            return;
        }
        BlockchainTransactionManager.emit(flow);
        long nextArrivalTime = flow.sampleNextArrivalTime(getCurrentTime());
        if (nextArrivalTime <= BACKGROUND_TRAFFIC_END_TIME) {
            putTaskAbsoluteTime(new BlockchainTransactionGeneratorTask(flow.getIngressNode(), flow, nextArrivalTime),
                    nextArrivalTime);
        }
    }
}
