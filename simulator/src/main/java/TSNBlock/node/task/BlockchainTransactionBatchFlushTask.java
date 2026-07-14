package TSNBlock.node.task;

import TSNBlock.node.node.End;
import TSNBlock.node.traffic.BlockchainTransactionManager;

/**
 * 区块链交易批量广播窗口到期后的 flush 任务。
 *
 * 它和 BlockchainTransactionGeneratorTask 的区别在于：
 * - GeneratorTask 负责“生成新的交易到达事件”；
 * - 这个任务负责“把某个 ingress 当前窗口里已经累计的交易统一广播出去”。
 *
 * 这里显式携带 generation / scheduledFlushDeadline，是为了让 manager 在执行时做严格幂等校验：
 * 1. 如果时间敏感交易提前触发了一次 flush，旧 timer 就必须自动失效；
 * 2. 如果 flush 之后又从新的 flush 时刻重新开启了一轮 500ms 窗口，
 *    老窗口对应的 task 不能再把上一轮内容重复发送。
 */
public class BlockchainTransactionBatchFlushTask extends AbstractScheduledTask {
    private final long generation;
    private final long scheduledFlushDeadline;

    public BlockchainTransactionBatchFlushTask(
            End scheduledNode,
            long generation,
            long scheduledTime,
            long scheduledFlushDeadline
    ) {
        super(scheduledNode, 0, scheduledTime);
        this.generation = generation;
        this.scheduledFlushDeadline = scheduledFlushDeadline;
    }

    public long getGeneration() {
        return generation;
    }

    public long getScheduledFlushDeadline() {
        return scheduledFlushDeadline;
    }

    @Override
    public void run() {
        BlockchainTransactionManager.runScheduledBatchFlush(this);
    }
}
