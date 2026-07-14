package TSNBlock.node.task;

import TSNBlock.node.node.ISSHotStuffEnd;
import TSNBlock.node.node.Node;

/**
 * ISS 本地 epoch manager 启动任务。
 *
 * 它和 ISSHotStuffStartSegmentTask 的职责不同：
 * 1. StartEpochTask 只负责让“本地主节点重新判断当前 epoch 是否允许开闸”；
 * 2. StartSegmentTask 则是在 epoch 已经开闸后，真正进入某个 owner segment 的 proposal 流程。
 *
 * 这样可以把“下一轮什么时候开始”与“开始之后某个 slot 怎么推进”拆成两层，
 * 避免 BEST_EFFORT_WAIT 的 epoch 级等待门槛和 segment 运行期的 timeout/⊥ 逻辑混在一起。
 */
public class ISSHotStuffStartEpochTask extends AbstractScheduledTask {
    private final int epoch;

    public ISSHotStuffStartEpochTask(Node scheduledNode, int epoch, long scheduledTime) {
        super(scheduledNode, 0, scheduledTime);
        this.epoch = epoch;
    }

    @Override
    public void run() {
        ((ISSHotStuffEnd) this.scheduledNode).startEpoch(epoch);
    }
}
