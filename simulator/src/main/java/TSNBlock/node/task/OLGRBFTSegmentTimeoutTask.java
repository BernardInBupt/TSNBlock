package TSNBlock.node.task;

import TSNBlock.node.node.OLGRBFTEnd;

/**
 * OLGR-BFT 单个 Year/Segment 的本地 progress-timeout 任务。
 *
 * Y0-Y2 不会创建该任务；从 Y3 开始，Year gate 已打开但 owner bucket 仍为空时才会调度。
 * 当前恢复策略固定为原 owner 自救，因此任务始终回调同一个 Segment owner，而不切换 proposer。
 */
public class OLGRBFTSegmentTimeoutTask extends AbstractScheduledTask {
    private final int year;
    private final int segmentId;

    public OLGRBFTSegmentTimeoutTask(
            OLGRBFTEnd scheduledOwner,
            int year,
            int segmentId,
            long scheduledTime
    ) {
        super(scheduledOwner, 0, scheduledTime);
        this.year = year;
        this.segmentId = segmentId;
    }

    @Override
    public void run() {
        ((OLGRBFTEnd) this.scheduledNode).onSegmentProgressTimeout(year, segmentId);
    }
}
