package TSNBlock.node.task;

import TSNBlock.node.node.Node;
import TSNBlock.node.traffic.BlockchainTransactionFlow;
import TSNBlock.node.traffic.BlockchainTransactionManager;

import static TSNBlock.settings.SimulationConfiguration.ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * 单条区块链交易到达流的生成器任务。
 * 到期后生成一笔交易，并按 20% 缩放后的泊松强度采样下一次交易到达。
 */
public class BlockchainTransactionGeneratorTask extends AbstractScheduledTask {
    private final BlockchainTransactionFlow flow;
    private final long generation;

    public BlockchainTransactionGeneratorTask(
            Node scheduledNode,
            BlockchainTransactionFlow flow,
            long scheduledTime,
            long generation
    ) {
        super(scheduledNode, 0, scheduledTime);
        this.flow = flow;
        this.generation = generation;
    }

    @Override
    public void run() {
        if (!ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC
                || !BlockchainTransactionManager.isCurrentGeneratorGeneration(generation)) {
            return;
        }
        BlockchainTransactionManager.emit(flow);
        BlockchainTransactionManager.scheduleNextArrival(flow, getCurrentTime(), generation);
    }
}
