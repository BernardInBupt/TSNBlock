package TSNBlock.node.task;

import TSNBlock.node.node.ISSHotStuffEnd;
import TSNBlock.node.node.Node;

/**
 * ISS segment 进展超时任务。
 *
 * 它服务于 rotating bucketization + ⊥ recovery 这条路径：
 * 当某个真实 sequence slot 在存在可处理请求的情况下长期没有被推进到链上，
 * 就由轮转出来的 rescue leader 尝试发起一次 timeout placeholder proposal。
 */
public class ISSHotStuffSegmentTimeoutTask extends AbstractScheduledTask {
    private final int epoch;
    private final int segmentId;
    private final int sequenceNumber;

    public ISSHotStuffSegmentTimeoutTask(Node scheduledNode, int epoch, int segmentId, int sequenceNumber, long scheduledTime) {
        super(scheduledNode, 0, scheduledTime);
        this.epoch = epoch;
        this.segmentId = segmentId;
        this.sequenceNumber = sequenceNumber;
    }

    @Override
    public void run() {
        ((ISSHotStuffEnd) this.scheduledNode).onSegmentProgressTimeout(epoch, segmentId, sequenceNumber);
    }
}
