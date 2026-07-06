package TSNBlock.node.task;

import TSNBlock.node.node.HotStuffEnd;
import TSNBlock.node.node.Node;

/**
 * HotStuff 首轮提案触发任务。
 * genesis 初始化后通过任务队列启动 view 1 leader，保持和仿真器事件循环一致。
 */
public class HotStuffGenesisTask extends AbstractScheduledTask {
    public HotStuffGenesisTask(Node scheduledNode, long scheduledTime) {
        super(scheduledNode, 0, scheduledTime);
    }

    @Override
    public void run() {
        // nextBlock 内部会检查当前节点是否为本 view leader，再决定是否提案。
        ((HotStuffEnd) this.scheduledNode).nextBlock();
    }
}
