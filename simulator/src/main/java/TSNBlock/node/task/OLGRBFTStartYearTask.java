package TSNBlock.node.task;

import TSNBlock.node.node.Node;
import TSNBlock.node.node.OLGRBFTEnd;

/**
 * OLGR-BFT 本地 Year 启动任务。
 *
 * Year 0 由 genesis 引导；Year Y>0 只有在本 owner 本地收齐 Year Y-1 的全部 Segment QC 后才会调度。
 * 任务本身不携带交易门槛，执行时会立即按当前 Year 的 bucket 快照构造真实区块，允许零交易块。
 */
public class OLGRBFTStartYearTask extends AbstractScheduledTask {
    private final int year;

    public OLGRBFTStartYearTask(Node scheduledNode, int year, long scheduledTime) {
        super(scheduledNode, 0, scheduledTime);
        this.year = year;
    }

    @Override
    public void run() {
        ((OLGRBFTEnd) this.scheduledNode).startYear(year);
    }
}
