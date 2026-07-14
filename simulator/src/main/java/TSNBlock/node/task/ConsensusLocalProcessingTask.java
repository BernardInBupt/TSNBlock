package TSNBlock.node.task;

import TSNBlock.node.node.ElectEnd;

import java.util.Objects;

/**
 * 共识节点本地处理任务。
 *
 * 这个任务专门用来表达“某个共识动作已经因果上可以开始了，
 * 但节点还要先消耗一段本地处理时间，完成后才能进入下一步 continuation”。
 *
 * 这里刻意不实现“节点级全串行 CPU 队列”：
 * - 当前需求只要求因果阻塞；
 * - 因此本任务只把某个动作的后续逻辑推迟到 future event list 中的未来时刻；
 * - 不会再额外改变其它无因果关系事件之间的相对顺序。
 */
public class ConsensusLocalProcessingTask extends AbstractScheduledTask {
    private final ConsensusProcessingStage stage;
    private final Runnable continuation;
    private final String debugDescription;

    public ConsensusLocalProcessingTask(
            ElectEnd scheduledNode,
            ConsensusProcessingStage stage,
            long processingDelay,
            long scheduledTime,
            String debugDescription,
            Runnable continuation
    ) {
        super(
                scheduledNode,
                Math.toIntExact(processingDelay),
                scheduledTime
        );
        this.stage = Objects.requireNonNull(stage, "stage");
        this.debugDescription = debugDescription == null ? "" : debugDescription;
        this.continuation = Objects.requireNonNull(continuation, "continuation");
    }

    public ConsensusProcessingStage getStage() {
        return stage;
    }

    public String getDebugDescription() {
        return debugDescription;
    }

    /**
     * 真正执行“本地处理完成后的下一步协议动作”。
     *
     * 这里不把 continuation 直接塞进 run()，
     * 是因为仿真器现有调度模型要求所有 AbstractScheduledTask 统一先回调到 Node.doSchedule()；
     * 这样 PBFT / HotStuff / ISSHotStuff 仍能沿用同一套调度入口。
     */
    public void executeContinuation() {
        continuation.run();
    }

    @Override
    public String toString() {
        return "ConsensusLocalProcessingTask{"
                + "stage=" + stage
                + ", scheduledNode=" + getScheduledNode().getNodeID()
                + ", duration=" + getDuration()
                + ", description='" + debugDescription + '\''
                + '}';
    }
}
