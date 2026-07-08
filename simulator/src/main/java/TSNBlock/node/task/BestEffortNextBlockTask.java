package TSNBlock.node.task;

import TSNBlock.node.node.ElectEnd;

/**
 * 交易驱动出块重试任务。
 * BEST_EFFORT 用于等至少1笔交易；BEST_EFFORT_WAIT 用于等TimeSensitive或X笔交易；等待 GST-10s 后允许兜底空块。
 */
public class BestEffortNextBlockTask extends AbstractScheduledTask {
    private final boolean allowEmptyBlock;

    public BestEffortNextBlockTask(ElectEnd scheduledNode, long scheduledTime, boolean allowEmptyBlock) {
        super(scheduledNode, 0, scheduledTime);
        this.allowEmptyBlock = allowEmptyBlock;
    }

    @Override
    public void run() {
        ((ElectEnd) this.scheduledNode).runBestEffortNextBlock(allowEmptyBlock);
    }
}
