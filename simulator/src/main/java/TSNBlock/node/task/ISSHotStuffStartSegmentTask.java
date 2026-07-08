package TSNBlock.node.task;

import TSNBlock.node.node.ISSHotStuffEnd;
import TSNBlock.node.node.Node;

/**
 * ISS segment 启动任务。
 * genesis 只由入口节点触发，因此用事件队列把每个 segment 的启动分发到对应 leader。
 */
public class ISSHotStuffStartSegmentTask extends AbstractScheduledTask {
    // epoch/segmentId 指明要启动哪条并行 HotStuff 实例。
    private final int epoch;
    private final int segmentId;
    private final boolean allowEmptyBlock;

    public ISSHotStuffStartSegmentTask(Node scheduledNode, int epoch, int segmentId, long scheduledTime) {
        this(scheduledNode, epoch, segmentId, scheduledTime, false);
    }

    public ISSHotStuffStartSegmentTask(Node scheduledNode, int epoch, int segmentId, long scheduledTime, boolean allowEmptyBlock) {
        super(scheduledNode, 0, scheduledTime);
        this.epoch = epoch;
        this.segmentId = segmentId;
        this.allowEmptyBlock = allowEmptyBlock;
    }

    @Override
    public void run() {
        // 真正是否提案由 ISSHotStuffEnd 根据 segment leader 身份判断。
        ((ISSHotStuffEnd) this.scheduledNode).startSegment(epoch, segmentId, allowEmptyBlock);
    }
}
