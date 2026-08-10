package TSNBlock.simulator;

import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.ConsensusMessageTask;
import TSNBlock.node.task.ConsensusProcessingStage;
import TSNBlock.node.task.ConsensusProcessingSubject;
import TSNBlock.node.task.HotStuffProposalTask;
import TSNBlock.node.task.ISSHotStuffProposalTask;
import TSNBlock.node.task.PBFTVoteTask;

import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import static TSNBlock.settings.SimulationConfiguration.EndMTUTransmissionDelay;
import static TSNBlock.settings.SimulationConfiguration.MSS;

/**
 * 统一收集“共识处理时间 / 共识通信时间”在固定 10 个区间内的累计值。
 *
 * 这套统计只关心两类东西：
 * 1. 被测主节点（ISS 中为 owner leader）本地处理时延框架显式模拟出来的非 tail-dummy 处理时间；
 * 2. 非 tail-dummy 共识广播消息在发送端真实占用的发送时间。
 *
 * 刻意不统计的内容包括：
 * - BEST_EFFORT / BEST_EFFORT_WAIT 等待交易足够的时间；
 * - ACK、普通交易流量、背景流量；
 * - HotStuff / ISS 的 vote 单播。
 * - ISS tail dummy 以及 OLGR join/drain lifecycle block 自己的构块、proposal 处理、QC 聚合和
 *   proposal 广播；这些时间只进入独立的 DummyConsensusTime，避免重复归因。
 *
 * ISS 会保留所有节点的原始阶段数据，最终由可视化脚本按角色组合：
 * - leader 构块、leader 形成 QC、proposal 广播：对 owner leader 节点取平均；
 * - replica 处理 proposal：对所有非 owner leader 副本取平均；
 * - commit/执行仍会真实发生，但不进入 ProcessingTime 测量。
 *
 * 之所以输出逐节点原始数据，而不是在运行期直接写死平均值，是为了让“主节点阶段”和
 * “非主节点副本阶段”保持可追溯，也便于以后调整 owner leader 数量后继续复用同一份 CSV。
 *
 * 因此最终图里的 “Uncounted” 正是：
 * 区间总时长 - 非 dummy 处理时间 - 非 dummy 通信时间 - dummy 共识跨度
 * 它表示该区间内其它没有被纳入本次口径的时间。
 */
public final class ConsensusTimeBreakdownCollector {
    public static final int INTERVAL_BUCKET_COUNT = 10;
    /** OLGR Segment 0 的稳定 owner leader 1，用于单独提取该代表链的副本处理时间。 */
    private static final int FIRST_LEADER_NODE_ID = 1;
    /** OLGR TS 默认测量的普通 Segment owner leader 2；动态 P 下也必须保留独立列。 */
    private static final int SECOND_LEADER_NODE_ID = 2;

    private static final Map<String, Map<Integer, IntervalAggregate[]>> AGGREGATES = new LinkedHashMap<>();

    private static long configuredEndTime = -1L;
    private static boolean initialized = false;
    private static boolean dumped = false;

    private ConsensusTimeBreakdownCollector() {
    }

    /**
     * 在每轮实验开始前重置 collector。
     *
     * 这里固定把区间边界锚定到本轮实验的 `BFT_STOP_TIME`：
     * - 用户明确要看 60min / 10 区间；
     * - 因此不采用“按实际第一条/最后一条数据反推区间”的做法。
     */
    public static void reset(long endTime) {
        configuredEndTime = Math.max(1L, endTime);
        AGGREGATES.clear();
        dumped = false;
        initialized = true;
    }

    public static void recordProcessingSpan(
            String protocol,
            int nodeId,
            ConsensusProcessingStage stage,
            ConsensusProcessingSubject subject,
            long startInclusive,
            long endExclusive
    ) {
        recordProcessingSpan(
                protocol,
                nodeId,
                stage,
                subject,
                -1,
                startInclusive,
                endExclusive
        );
    }

    /**
     * 记录带 proposal 来源 leader 的处理时间。
     *
     * 普通阶段传 -1；REPLICA_PROCESS_PROPOSAL 传 proposal proposer。这样 OLGR 即使动态 P>2，
     * 也能分别精确抽出 leader 1/2 proposal 在其余 99 个副本上的处理时间。
     */
    public static void recordProcessingSpan(
            String protocol,
            int nodeId,
            ConsensusProcessingStage stage,
            ConsensusProcessingSubject subject,
            int proposalLeaderNodeId,
            long startInclusive,
            long endExclusive
    ) {
        if (!initialized || stage == null) {
            return;
        }
        // tail dummy 的端到端阻塞跨度已经由 DummyConsensusTime 单独记录。
        // 如果这里继续把 dummy 构块、dummy proposal 处理和 dummy QC 聚合加入 ProcessingTime，
        // 下图再叠加 DummyConsensusRatio 时就会把同一段 dummy 工作直接计算两次。
        // timeout placeholder 不是固定 tail dummy，仍按原口径计入整体处理时间。
        if (subject == ConsensusProcessingSubject.TAIL_DUMMY) {
            return;
        }
        addSpan(protocol, nodeId, startInclusive, endExclusive, aggregate -> {
            switch (stage) {
                case LEADER_BUILD_BLOCK -> aggregate.leaderBuildBlockTime += aggregate.currentOverlap;
                case REPLICA_PROCESS_PROPOSAL -> {
                    aggregate.replicaProcessProposalTime += aggregate.currentOverlap;
                    if (proposalLeaderNodeId == FIRST_LEADER_NODE_ID
                            && nodeId != FIRST_LEADER_NODE_ID) {
                        aggregate.firstLeaderReplicaProcessProposalTime += aggregate.currentOverlap;
                    }
                    if (proposalLeaderNodeId == SECOND_LEADER_NODE_ID
                            && nodeId != SECOND_LEADER_NODE_ID) {
                        aggregate.secondLeaderReplicaProcessProposalTime += aggregate.currentOverlap;
                    }
                }
                case LEADER_BUILD_QC -> aggregate.leaderBuildQcTime += aggregate.currentOverlap;
                case REPLICA_COMMIT_EXECUTE -> {
                    // commit/执行仍然保留协议内的本地处理时延，但不计入当前 ProcessingTime 口径：
                    // - 普通 HotStuff / PBFT 仍会等执行完成后登记本地 finality；
                    // - ISSHotStuff 已把逻辑提交、TxnPool 清理和下一 epoch 推进提前到 3-chain commit
                    //   被识别的时刻，Tcommit(n) 只作为后台执行任务存在，不再阻塞 epoch 周期。
                    //
                    // CSV 中的 ReplicaCommitExecuteTime 列继续保留为 0，避免破坏已有脚本和
                    // 历史数据表头。可视化脚本也会按阶段列重新计算 ProcessingTime，确保
                    // 读取旧 CSV 时同样能排除过去已经记录过的 commit 时间。
                }
                case PBFT_REPLICA_PROCESS_VOTE -> aggregate.pbftReplicaProcessVoteTime += aggregate.currentOverlap;
            }
        });
    }

    /**
     * 记录一段“发送端真实占用”的通信时间。
     *
     * 这里的 span 是发送端在该次广播发送上真正被占用的时间片，
     * 它不是端到端时延，也不包含“只是等着以后再发”的空闲等待。
     */
    public static void recordCommunicationSpan(
            String protocol,
            int nodeId,
            CommunicationCategory category,
            long startInclusive,
            long endExclusive
    ) {
        if (!initialized || category == null) {
            return;
        }
        addSpan(protocol, nodeId, startInclusive, endExclusive, aggregate -> {
            switch (category) {
                case PROPOSAL_BROADCAST -> aggregate.proposalBroadcastTime += aggregate.currentOverlap;
                case PBFT_PRE_PREPARE_BROADCAST -> aggregate.pbftPrePrepareBroadcastTime += aggregate.currentOverlap;
                case PBFT_PREPARE_BROADCAST -> aggregate.pbftPrepareBroadcastTime += aggregate.currentOverlap;
                case PBFT_COMMIT_BROADCAST -> aggregate.pbftCommitBroadcastTime += aggregate.currentOverlap;
            }
        });
    }

    /**
     * 记录一次 ISS tail dummy 或 OLGR join/drain lifecycle block 的完整共识跨度。
     *
     * 起点固定为 owner leader 开始广播 dummy proposal 的时刻；终点固定为该 dummy 的 QC
     * 真正聚合完成的时刻。因此这段 span 天然包含 dummy proposal 的发送、网络传播、
     * 非主节点处理 dummy、发送 vote、等待 quorum 以及 leader 聚合 dummy QC。
     *
     * DummyConsensusTime 是一个端到端阻塞因果指标。tail dummy 自己的处理和 proposal 广播已从
     * 整体 ProcessingTime / CommunicationTime 中排除，因此它可以作为独立色块表达 dummy 成本。
     * 但不同节点和残留网络事件仍可能并行，所以这些累计工作量依旧不能被解释为严格互斥的 CPU 时间轴。
     */
    public static void recordDummyConsensusSpan(
            String protocol,
            int nodeId,
            long startInclusive,
            long endExclusive
    ) {
        if (!initialized || endExclusive <= startInclusive) {
            return;
        }
        addSpan(
                protocol,
                nodeId,
                startInclusive,
                endExclusive,
                aggregate -> aggregate.dummyConsensusTime += aggregate.currentOverlap
        );

        // 次数归入 QC 完成时所在区间。时间本身仍按 overlap 跨区间精确分摊。
        long completionTime = Math.min(configuredEndTime - 1L, Math.max(0L, endExclusive - 1L));
        int completionInterval = intervalIndexFor(completionTime);
        aggregatesFor(protocol, nodeId)[completionInterval].dummyConsensusCount++;
    }

    /**
     * 非分片直发路径的发送端占用估算。
     *
     * 当前只有当消息没有进入 `sendDataFragment(...)` 时才会走这里。
     * 由于这条路径拿不到每个分片的真实调度结果，因此按：
     *   ceil(payload / MSS) * EndMTUTransmissionDelay
     * 做发送端占用估算。
     */
    public static void recordDirectBroadcastIfNeeded(AbstractMessageTask messageTask, long startInclusive) {
        CommunicationDescriptor descriptor = describeBroadcast(messageTask);
        if (descriptor == null) {
            return;
        }
        int payloadBytes = Math.max(1, messageTask.Payload);
        int fragmentCount = (int) Math.max(1L, (long) Math.ceil((double) payloadBytes / Math.max(1, MSS)));
        long occupiedDuration = (long) fragmentCount * Math.max(1, EndMTUTransmissionDelay);
        recordCommunicationSpan(
                descriptor.protocol,
                descriptor.nodeId,
                descriptor.category,
                startInclusive,
                startInclusive + occupiedDuration
        );
    }

    /**
     * 分片或重传真正开始发送时的发送端占用记录。
     *
     * 和 direct estimate 不同，这里已经拿到了真实分片调度结果，
     * 所以直接按每个分片实际占用的时间片累计，能够自然覆盖：
     * - 多分片消息；
     * - 排队后晚发出的分片；
     * - 每次真实重传尝试。
     */
    public static void recordFragmentBroadcastIfNeeded(
            AbstractMessageTask messageTask,
            long startInclusive,
            int transmissionDelay
    ) {
        CommunicationDescriptor descriptor = describeBroadcast(messageTask);
        if (descriptor == null) {
            return;
        }
        long effectiveDuration = Math.max(1L, transmissionDelay);
        recordCommunicationSpan(
                descriptor.protocol,
                descriptor.nodeId,
                descriptor.category,
                startInclusive,
                startInclusive + effectiveDuration
        );
    }

    public static void dumpCsv(PrintWriter writer) {
        if (!initialized || dumped || writer == null) {
            return;
        }
        for (Map.Entry<String, Map<Integer, IntervalAggregate[]>> protocolEntry : AGGREGATES.entrySet()) {
            String protocol = protocolEntry.getKey();
            Map<Integer, IntervalAggregate[]> byNode = new TreeMap<>(protocolEntry.getValue());
            for (Map.Entry<Integer, IntervalAggregate[]> nodeEntry : byNode.entrySet()) {
                int nodeId = nodeEntry.getKey();
                IntervalAggregate[] intervalAggregates = nodeEntry.getValue();
                for (int intervalIndex = 0; intervalIndex < INTERVAL_BUCKET_COUNT; intervalIndex++) {
                    long intervalStart = intervalStart(intervalIndex);
                    long intervalEnd = intervalEnd(intervalIndex);
                    long intervalDuration = Math.max(1L, intervalEnd - intervalStart);
                    IntervalAggregate aggregate = intervalAggregates[intervalIndex];
                    long processingTime = aggregate.processingTime();
                    long communicationTime = aggregate.communicationTime();
                    double processingRatio = (double) processingTime / intervalDuration;
                    double communicationRatio = (double) communicationTime / intervalDuration;
                    double dummyConsensusRatio = (double) aggregate.dummyConsensusTime / intervalDuration;
                    writer.println(new StringBuilder()
                            .append(protocol).append(",")
                            .append(nodeId).append(",")
                            .append(intervalIndex).append(",")
                            .append(intervalStart).append(",")
                            .append(intervalEnd).append(",")
                            .append(aggregate.leaderBuildBlockTime).append(",")
                            .append(aggregate.replicaProcessProposalTime).append(",")
                            .append(aggregate.firstLeaderReplicaProcessProposalTime).append(",")
                            .append(aggregate.leaderBuildQcTime).append(",")
                            .append(aggregate.replicaCommitExecuteTime).append(",")
                            .append(aggregate.pbftReplicaProcessVoteTime).append(",")
                            .append(processingTime).append(",")
                            .append(aggregate.proposalBroadcastTime).append(",")
                            .append(aggregate.pbftPrePrepareBroadcastTime).append(",")
                            .append(aggregate.pbftPrepareBroadcastTime).append(",")
                            .append(aggregate.pbftCommitBroadcastTime).append(",")
                            .append(communicationTime).append(",")
                            .append(aggregate.dummyConsensusTime).append(",")
                            .append(aggregate.dummyConsensusCount).append(",")
                            .append(processingRatio).append(",")
                            .append(communicationRatio).append(",")
                            .append(dummyConsensusRatio).append(",")
                            .append(aggregate.secondLeaderReplicaProcessProposalTime));
                }
            }
        }
        dumped = true;
    }

    private static void addSpan(
            String protocol,
            int nodeId,
            long startInclusive,
            long endExclusive,
            IntervalMutator intervalMutator
    ) {
        if (!shouldRecordNode(protocol, nodeId)) {
            return;
        }
        long clippedStart = Math.max(0L, startInclusive);
        long clippedEnd = Math.min(configuredEndTime, endExclusive);
        if (clippedEnd <= clippedStart) {
            return;
        }
        IntervalAggregate[] intervalAggregates = aggregatesFor(protocol, nodeId);
        for (int intervalIndex = 0; intervalIndex < INTERVAL_BUCKET_COUNT; intervalIndex++) {
            long intervalStart = intervalStart(intervalIndex);
            long intervalEnd = intervalEnd(intervalIndex);
            long overlapStart = Math.max(clippedStart, intervalStart);
            long overlapEnd = Math.min(clippedEnd, intervalEnd);
            if (overlapEnd <= overlapStart) {
                continue;
            }
            IntervalAggregate aggregate = intervalAggregates[intervalIndex];
            aggregate.currentOverlap = overlapEnd - overlapStart;
            intervalMutator.apply(aggregate);
            aggregate.currentOverlap = 0L;
        }
    }

    private static IntervalAggregate[] aggregatesFor(String protocol, int nodeId) {
        Map<Integer, IntervalAggregate[]> byNode = AGGREGATES.computeIfAbsent(
                protocol == null ? "UNKNOWN" : protocol,
                ignored -> new LinkedHashMap<>()
        );
        return byNode.computeIfAbsent(nodeId, ignored -> newAggregates());
    }

    private static IntervalAggregate[] newAggregates() {
        IntervalAggregate[] aggregates = new IntervalAggregate[INTERVAL_BUCKET_COUNT];
        for (int intervalIndex = 0; intervalIndex < INTERVAL_BUCKET_COUNT; intervalIndex++) {
            aggregates[intervalIndex] = new IntervalAggregate();
        }
        return aggregates;
    }

    private static boolean shouldRecordNode(String protocol, int nodeId) {
        if (!initialized || nodeId <= 0) {
            return false;
        }
        // ISS 需要同时输出 owner leader 和非 owner replica 的原始阶段数据，
        // 可视化阶段才能计算“非主节点副本处理 proposal 的平均时间”。
        return true;
    }

    private static long intervalStart(int intervalIndex) {
        return configuredEndTime * intervalIndex / INTERVAL_BUCKET_COUNT;
    }

    private static long intervalEnd(int intervalIndex) {
        if (intervalIndex >= INTERVAL_BUCKET_COUNT - 1) {
            return configuredEndTime;
        }
        return configuredEndTime * (intervalIndex + 1) / INTERVAL_BUCKET_COUNT;
    }

    private static int intervalIndexFor(long time) {
        long clippedTime = Math.max(0L, Math.min(configuredEndTime - 1L, time));
        return (int) Math.min(
                INTERVAL_BUCKET_COUNT - 1L,
                clippedTime * INTERVAL_BUCKET_COUNT / configuredEndTime
        );
    }

    private static CommunicationDescriptor describeBroadcast(AbstractMessageTask messageTask) {
        if (!(messageTask instanceof ConsensusMessageTask consensusMessageTask)) {
            return null;
        }
        if (messageTask instanceof ISSHotStuffProposalTask issProposalTask
                && issProposalTask.getProposalBlock() != null
                && issProposalTask.getProposalBlock().isTailDummy()) {
            // tail dummy proposal 的发送端占用已经包含在 DummyConsensusTime 的“广播到 QC”跨度中。
            // 这里返回 null，使 direct-send 与 fragment-send 两条公共通信钩子都不再把它重复加入
            // ProposalBroadcastTime / CommunicationTime；真实块和 timeout placeholder 仍照常统计。
            return null;
        }
        if (messageTask instanceof HotStuffProposalTask || messageTask instanceof ISSHotStuffProposalTask) {
            return new CommunicationDescriptor(
                    consensusMessageTask.getProtocolName(),
                    messageTask.getFrom().getNodeID(),
                    CommunicationCategory.PROPOSAL_BROADCAST
            );
        }
        if (messageTask instanceof PBFTVoteTask pbftVoteTask) {
            CommunicationCategory category = switch (pbftVoteTask.getPhase()) {
                case 1 -> CommunicationCategory.PBFT_PRE_PREPARE_BROADCAST;
                case 2 -> CommunicationCategory.PBFT_PREPARE_BROADCAST;
                case 3 -> CommunicationCategory.PBFT_COMMIT_BROADCAST;
                default -> null;
            };
            if (category == null) {
                return null;
            }
            return new CommunicationDescriptor(
                    consensusMessageTask.getProtocolName(),
                    messageTask.getFrom().getNodeID(),
                    category
            );
        }
        return null;
    }

    private interface IntervalMutator {
        void apply(IntervalAggregate aggregate);
    }

    private enum CommunicationCategory {
        PROPOSAL_BROADCAST,
        PBFT_PRE_PREPARE_BROADCAST,
        PBFT_PREPARE_BROADCAST,
        PBFT_COMMIT_BROADCAST
    }

    private static final class CommunicationDescriptor {
        private final String protocol;
        private final int nodeId;
        private final CommunicationCategory category;

        private CommunicationDescriptor(String protocol, int nodeId, CommunicationCategory category) {
            this.protocol = protocol;
            this.nodeId = nodeId;
            this.category = category;
        }
    }

    private static final class IntervalAggregate {
        private long leaderBuildBlockTime = 0L;
        private long replicaProcessProposalTime = 0L;
        private long firstLeaderReplicaProcessProposalTime = 0L;
        private long secondLeaderReplicaProcessProposalTime = 0L;
        private long leaderBuildQcTime = 0L;
        private long replicaCommitExecuteTime = 0L;
        private long pbftReplicaProcessVoteTime = 0L;

        private long proposalBroadcastTime = 0L;
        private long pbftPrePrepareBroadcastTime = 0L;
        private long pbftPrepareBroadcastTime = 0L;
        private long pbftCommitBroadcastTime = 0L;
        private long dummyConsensusTime = 0L;
        private long dummyConsensusCount = 0L;

        /**
         * overlap 是一次 span 被切进当前区间时的临时长度。
         * 它不会出现在 CSV 里，只是为了让上层 switch 写起来更清楚。
         */
        private long currentOverlap = 0L;

        private long processingTime() {
            return leaderBuildBlockTime
                    + replicaProcessProposalTime
                    + leaderBuildQcTime
                    + pbftReplicaProcessVoteTime;
        }

        private long communicationTime() {
            return proposalBroadcastTime
                    + pbftPrePrepareBroadcastTime
                    + pbftPrepareBroadcastTime
                    + pbftCommitBroadcastTime;
        }
    }
}
