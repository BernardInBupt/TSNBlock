package TSNBlock.simulator;

import TSNBlock.node.task.ConsensusProcessingStage;
import TSNBlock.node.task.ConsensusProcessingSubject;

import java.io.PrintWriter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static TSNBlock.settings.SimulationConfiguration.*;
import TSNBlock.node.node.protocol.OLGRDynamicMembershipManager;

/**
 * HotStuff / ISSHotStuff 高峰期 ProcessingRatio 根因诊断收集器。
 *
 * 与 {@link ConsensusTimeBreakdownCollector} 的区别是：
 * 1. 旧 collector 回答“区间里累计了多少处理/通信时间”；
 * 2. 本 collector 继续把处理时间拆成固定成本、按交易线性成本、按投票线性成本，
 *    并记录真实 proposal、tail dummy、segment、epoch gate 和交易 backlog；
 * 3. 所有方法都只是同步更新轻量级内存计数，不创建新任务、不改变 continuation，
 *    因此不会反过来改变被测协议的事件顺序。
 *
 * 时间仍使用仿真器的微秒单位。凡是一个 span 跨越多个统计区间，都会按实际 overlap
 * 精确分摊，而不是把整段时间粗略归入开始或结束区间。
 */
public final class ISSProcessingRatioDiagnosisCollector {
    public static final int INTERVAL_BUCKET_COUNT = 10;

    private static final Map<String, Map<Integer, IntervalAggregate[]>> AGGREGATES = new LinkedHashMap<>();
    private static final Map<String, ProposalLifecycle> PROPOSAL_LIFECYCLES = new HashMap<>();
    private static final Map<String, SegmentLifecycle> SEGMENT_LIFECYCLES = new HashMap<>();
    private static final Set<Integer> COMMITTED_TRANSACTION_IDS = new HashSet<>();

    private static GlobalIntervalAggregate[] globalAggregates;
    private static long configuredEndTime = -1L;
    private static long pendingAreaLastTime = 0L;
    private static long pendingTransactionCount = 0L;
    private static boolean initialized = false;
    private static boolean dumped = false;

    private ISSProcessingRatioDiagnosisCollector() {
    }

    /** 单一表头来源，避免 Main writer 和 collector 增减列时发生错位。 */
    public static String csvHeader() {
        return "Protocol,NodeId,IntervalIndex,IntervalStartTime,IntervalEndTime,ParallelLeaders,SegmentSize,Seed,RunTag,"
                + "RealProposalCount,RealProposalTransactionCount,AverageRealBlockTransactionCount,FullRealBlockCount,FullRealBlockRatio,"
                + "TailDummyProposalCount,TailDummyQcCount,TimeoutPlaceholderCount,RealQcCount,CompletedSegmentCount,"
                + "GeneratedTransactionCount,CommittedTransactionCount,AveragePendingTransactionCount,"
                + "FixedProcessingTime,PerTransactionProcessingTime,PerVoteProcessingTime,ProcessingTime,"
                + "RealBlockProcessingTime,DummyProcessingTime,TimeoutPlaceholderProcessingTime,OtherProcessingTime,"
                + "LeaderBuildFixedTime,LeaderBuildPerTransactionTime,ReplicaProposalFixedTime,ReplicaProposalPerTransactionTime,"
                + "LeaderQcFixedTime,LeaderQcPerVoteTime,RealLeaderBuildTime,RealReplicaProposalTime,RealQcTime,"
                + "DummyLeaderBuildTime,DummyReplicaProposalTime,DummyQcTime,"
                + "PlaceholderLeaderBuildTime,PlaceholderReplicaProposalTime,PlaceholderQcTime,"
                + "ProposalBroadcastToQuorumTime,QuorumToQcBuiltTime,RealProposalToQcTime,RealProposalToQcCount,"
                + "Dummy1ToQcTime,Dummy1ToQcCount,Dummy2ToQcTime,Dummy2ToQcCount,Dummy3ToQcTime,Dummy3ToQcCount,"
                + "SegmentConsensusTime,SegmentConsensusCount,TailQcToContiguousCommitTime,TailQcToContiguousCommitCount,"
                + "EpochGateWaitTime,EpochGateWaitCount,DummyPerRealProposalRatio,SegmentCompletionRate,RealQcRate,"
                + "ProcessingRatio,FixedProcessingRatio,PerTransactionProcessingRatio,PerVoteProcessingRatio,"
                + "RealBlockProcessingRatio,DummyProcessingRatio,DefaultParallelLeaders,CurrentRealLeaders,"
                + "CurrentBarrierMembers,MembershipVersion,StartedJoinEventCount,CompletedJoinEventCount,"
                + "StartedShrinkEventCount,CompletedShrinkEventCount,SuppressedMembershipTriggerCount";
    }

    public static void reset(long endTime) {
        configuredEndTime = Math.max(1L, endTime);
        AGGREGATES.clear();
        PROPOSAL_LIFECYCLES.clear();
        SEGMENT_LIFECYCLES.clear();
        COMMITTED_TRANSACTION_IDS.clear();
        pendingAreaLastTime = 0L;
        pendingTransactionCount = 0L;
        dumped = false;

        // ExperimentC measures only the offered-load threshold when the full-block QC target is
        // reached. Its result does not consume the per-block lifecycle, per-segment lifecycle or
        // pending-area diagnosis table, and retaining those objects grows with P * Epoch for an
        // experiment with no time limit. Disable this diagnostic-only collector before any event
        // is recorded; it has no role in proposal validity, QC formation, local finality or load
        // ramp control. Normal A/B experiments keep the complete diagnosis unchanged.
        if (ExperimentCLoadController.isActive()) {
            globalAggregates = null;
            initialized = false;
            return;
        }
        globalAggregates = new GlobalIntervalAggregate[INTERVAL_BUCKET_COUNT];
        for (int index = 0; index < INTERVAL_BUCKET_COUNT; index++) {
            globalAggregates[index] = new GlobalIntervalAggregate();
        }
        initialized = true;
    }

    /**
     * 记录一段本地处理，并把同一段真实处理时间拆成互斥的数学成分。
     *
     * 对每个 overlap，先按原始公式权重分配 per-tx / per-vote，剩余部分全部归 fixed。
     * 这种“最后一项吃掉整数除法余数”的做法保证每个区间严格满足：
     * ProcessingTime = FixedProcessingTime + PerTransactionProcessingTime + PerVoteProcessingTime。
     */
    public static void recordProcessingSpan(
            String protocol,
            int nodeId,
            ConsensusProcessingStage stage,
            ConsensusProcessingSubject subject,
            int transactionCount,
            int voteCount,
            long startInclusive,
            long endExclusive
    ) {
        if (!initialized || stage == null || endExclusive <= startInclusive) {
            return;
        }
        // commit/执行故意不进入 ProcessingRatio，本 collector 与当前主图口径保持一致。
        if (stage == ConsensusProcessingStage.REPLICA_COMMIT_EXECUTE) {
            return;
        }
        long fixedCost = fixedCost(stage);
        long transactionCost = transactionCost(stage, Math.max(0, transactionCount));
        long voteCost = voteCost(stage, Math.max(0, voteCount));
        long modeledTotal = fixedCost + transactionCost + voteCost;
        if (modeledTotal <= 0L) {
            return;
        }
        ConsensusProcessingSubject effectiveSubject = subject == null
                ? ConsensusProcessingSubject.OTHER
                : subject;
        addNodeSpan(protocol, nodeId, startInclusive, endExclusive, (aggregate, overlap) -> {
            long transactionOverlap = proportionalPart(overlap, transactionCost, modeledTotal);
            long voteOverlap = proportionalPart(overlap, voteCost, modeledTotal);
            long fixedOverlap = overlap - transactionOverlap - voteOverlap;
            aggregate.fixedProcessingTime += fixedOverlap;
            aggregate.perTransactionProcessingTime += transactionOverlap;
            aggregate.perVoteProcessingTime += voteOverlap;
            switch (stage) {
                case LEADER_BUILD_BLOCK -> {
                    aggregate.leaderBuildFixedTime += fixedOverlap;
                    aggregate.leaderBuildPerTransactionTime += transactionOverlap;
                }
                case REPLICA_PROCESS_PROPOSAL -> {
                    aggregate.replicaProposalFixedTime += fixedOverlap;
                    aggregate.replicaProposalPerTransactionTime += transactionOverlap;
                }
                case LEADER_BUILD_QC -> {
                    aggregate.leaderQcFixedTime += fixedOverlap;
                    aggregate.leaderQcPerVoteTime += voteOverlap;
                }
                default -> {
                }
            }
            recordSubjectStageTime(aggregate, effectiveSubject, stage, overlap);
            switch (effectiveSubject) {
                case REAL -> aggregate.realBlockProcessingTime += overlap;
                case TAIL_DUMMY -> aggregate.dummyProcessingTime += overlap;
                case TIMEOUT_PLACEHOLDER -> aggregate.timeoutPlaceholderProcessingTime += overlap;
                case OTHER -> aggregate.otherProcessingTime += overlap;
            }
        });
    }

    public static void recordProposalBroadcast(
            String protocol,
            int nodeId,
            int blockId,
            ConsensusProcessingSubject subject,
            int transactionCount,
            int epoch,
            int segmentId,
            int dummyIndex,
            long broadcastTime
    ) {
        if (!initialized || nodeId <= 0) {
            return;
        }
        ConsensusProcessingSubject effectiveSubject = subject == null
                ? ConsensusProcessingSubject.OTHER
                : subject;
        ProposalLifecycle lifecycle = new ProposalLifecycle(
                protocol,
                nodeId,
                blockId,
                effectiveSubject,
                Math.max(0, transactionCount),
                epoch,
                segmentId,
                dummyIndex,
                broadcastTime
        );
        PROPOSAL_LIFECYCLES.putIfAbsent(proposalKey(protocol, blockId), lifecycle);
        IntervalAggregate aggregate = aggregateAt(protocol, nodeId, broadcastTime);
        switch (effectiveSubject) {
            case REAL -> {
                aggregate.realProposalCount++;
                aggregate.realProposalTransactionCount += Math.max(0, transactionCount);
                if (transactionCount >= MAX_TRANSACTIONS_PER_BLOCK) {
                    aggregate.fullRealBlockCount++;
                }
            }
            case TAIL_DUMMY -> aggregate.tailDummyProposalCount++;
            case TIMEOUT_PLACEHOLDER -> aggregate.timeoutPlaceholderCount++;
            case OTHER -> {
            }
        }
    }

    /** 阈值票第一次满足时调用；调用点位于 QC build in-flight guard 成功之后。 */
    public static void recordQuorumReached(String protocol, int nodeId, int blockId, long quorumReachedTime) {
        ProposalLifecycle lifecycle = PROPOSAL_LIFECYCLES.get(proposalKey(protocol, blockId));
        if (lifecycle == null || lifecycle.quorumReachedTime >= 0L) {
            return;
        }
        lifecycle.quorumReachedTime = quorumReachedTime;
        addNodeSpan(
                protocol,
                lifecycle.nodeId,
                lifecycle.broadcastTime,
                quorumReachedTime,
                (aggregate, overlap) -> aggregate.proposalBroadcastToQuorumTime += overlap
        );
    }

    /** QC 真正构造完成时调用；同一个 block 只允许完成一次。 */
    public static void recordQcBuilt(String protocol, int nodeId, int blockId, long qcBuiltTime) {
        ProposalLifecycle lifecycle = PROPOSAL_LIFECYCLES.get(proposalKey(protocol, blockId));
        if (lifecycle == null || lifecycle.qcBuiltTime >= 0L) {
            return;
        }
        lifecycle.qcBuiltTime = qcBuiltTime;
        long quorumTime = lifecycle.quorumReachedTime >= 0L ? lifecycle.quorumReachedTime : qcBuiltTime;
        addNodeSpan(
                protocol,
                lifecycle.nodeId,
                quorumTime,
                qcBuiltTime,
                (aggregate, overlap) -> aggregate.quorumToQcBuiltTime += overlap
        );
        IntervalAggregate completionAggregate = aggregateAt(protocol, lifecycle.nodeId, qcBuiltTime);
        if (lifecycle.subject == ConsensusProcessingSubject.REAL) {
            completionAggregate.realQcCount++;
            addNodeSpan(
                    protocol,
                    lifecycle.nodeId,
                    lifecycle.broadcastTime,
                    qcBuiltTime,
                    (aggregate, overlap) -> aggregate.realProposalToQcTime += overlap
            );
            completionAggregate.realProposalToQcCount++;
        } else if (lifecycle.subject == ConsensusProcessingSubject.TAIL_DUMMY) {
            completionAggregate.tailDummyQcCount++;
            addNodeSpan(protocol, lifecycle.nodeId, lifecycle.broadcastTime, qcBuiltTime, (aggregate, overlap) -> {
                switch (lifecycle.dummyIndex) {
                    case 1 -> aggregate.dummy1ToQcTime += overlap;
                    case 2 -> aggregate.dummy2ToQcTime += overlap;
                    case 3 -> aggregate.dummy3ToQcTime += overlap;
                    default -> aggregate.unclassifiedDummyToQcTime += overlap;
                }
            });
            switch (lifecycle.dummyIndex) {
                case 1 -> completionAggregate.dummy1ToQcCount++;
                case 2 -> completionAggregate.dummy2ToQcCount++;
                case 3 -> completionAggregate.dummy3ToQcCount++;
                default -> completionAggregate.unclassifiedDummyToQcCount++;
            }
        }
    }

    public static void recordSegmentStarted(
            String protocol,
            int nodeId,
            int epoch,
            int segmentId,
            long startTime
    ) {
        if (!initialized) {
            return;
        }
        SEGMENT_LIFECYCLES.putIfAbsent(
                segmentKey(protocol, nodeId, epoch, segmentId),
                new SegmentLifecycle(protocol, nodeId, epoch, segmentId, startTime)
        );
    }

    /** 最后一个 tail dummy 的 QC 完成，表示 segment 的共识尾链已经补齐。 */
    public static void recordSegmentConsensusCompleted(
            String protocol,
            int nodeId,
            int epoch,
            int segmentId,
            long completionTime
    ) {
        SegmentLifecycle lifecycle = SEGMENT_LIFECYCLES.get(segmentKey(protocol, nodeId, epoch, segmentId));
        if (lifecycle == null || lifecycle.consensusCompletedTime >= 0L) {
            return;
        }
        lifecycle.consensusCompletedTime = completionTime;
        addNodeSpan(
                protocol,
                nodeId,
                lifecycle.startTime,
                completionTime,
                (aggregate, overlap) -> aggregate.segmentConsensusTime += overlap
        );
        aggregateAt(protocol, nodeId, completionTime).completedSegmentCount++;
        finishTailQcToCommitIfPossible(lifecycle);
    }

    /**
     * 本地连续前缀已经跨过该 segment 最后一个真实 slot。
     * 3-chain 实现中 commit 可能早于最后一个 dummy QC；此时在 QC 完成后记录 0，
     * 表示 final dummy QC 没有再额外等待 contiguous commit，而不是产生负时间。
     */
    public static void recordSegmentCommitReady(
            String protocol,
            int nodeId,
            int epoch,
            int segmentId,
            long commitReadyTime
    ) {
        SegmentLifecycle lifecycle = SEGMENT_LIFECYCLES.get(segmentKey(protocol, nodeId, epoch, segmentId));
        if (lifecycle == null || lifecycle.commitReadyTime >= 0L) {
            return;
        }
        lifecycle.commitReadyTime = commitReadyTime;
        finishTailQcToCommitIfPossible(lifecycle);
    }

    public static void recordEpochGateSpan(
            String protocol,
            int nodeId,
            long waitStartTime,
            long launchTime
    ) {
        if (waitStartTime < 0L || launchTime < waitStartTime) {
            return;
        }
        addNodeSpan(
                protocol,
                nodeId,
                waitStartTime,
                launchTime,
                (aggregate, overlap) -> aggregate.epochGateWaitTime += overlap
        );
        aggregateAt(protocol, nodeId, launchTime).epochGateWaitCount++;
    }

    /** 全局唯一交易在 ingress 生成时调用。 */
    public static void recordTransactionGenerated(int transactionId, long time) {
        if (!initialized) {
            return;
        }
        advancePendingArea(time);
        pendingTransactionCount++;
        globalAggregateAt(time).generatedTransactionCount++;
    }

    /**
     * 任意节点首次最终提交某交易时调用。静态集合负责全局去重，避免 100 个副本重复扣减 backlog。
     */
    public static void recordTransactionCommitted(int transactionId, long time) {
        if (!initialized || !COMMITTED_TRANSACTION_IDS.add(transactionId)) {
            return;
        }
        advancePendingArea(time);
        pendingTransactionCount = Math.max(0L, pendingTransactionCount - 1L);
        globalAggregateAt(time).committedTransactionCount++;
    }

    public static void dumpCsv(PrintWriter writer) {
        if (!initialized || dumped || writer == null) {
            return;
        }
        advancePendingArea(configuredEndTime);
        for (Map.Entry<String, Map<Integer, IntervalAggregate[]>> protocolEntry : AGGREGATES.entrySet()) {
            String protocol = protocolEntry.getKey();
            // OLGR keeps the historical ISS-oriented CSV name, but its metadata must describe the
            // active OLGR experiment rather than the unrelated ISS defaults.
            int parallelLeaders = "OLGR-BFT".equals(protocol)
                    ? OLGRDynamicMembershipManager.getInstance().currentP()
                    : ISS_PARALLEL_LEADER_COUNT;
            int segmentSize = "OLGR-BFT".equals(protocol) ? OLGR_YEAR_SIZE : ISS_SEGMENT_SIZE;
            OLGRDynamicMembershipManager membership = OLGRDynamicMembershipManager.getInstance();
            boolean olgr = "OLGR-BFT".equals(protocol);
            int defaultParallelLeaders = olgr ? membership.defaultP() : ISS_PARALLEL_LEADER_COUNT;
            int currentRealLeaders = olgr ? membership.currentP() : ISS_PARALLEL_LEADER_COUNT;
            int currentBarrierMembers = olgr ? membership.currentBarrierMemberCount() : ISS_PARALLEL_LEADER_COUNT;
            long currentMembershipVersion = olgr ? membership.membershipVersion() : 0L;
            Map<Integer, IntervalAggregate[]> nodeMap = new TreeMap<>(protocolEntry.getValue());
            for (Map.Entry<Integer, IntervalAggregate[]> nodeEntry : nodeMap.entrySet()) {
                int nodeId = nodeEntry.getKey();
                for (int intervalIndex = 0; intervalIndex < INTERVAL_BUCKET_COUNT; intervalIndex++) {
                    long intervalStart = intervalStart(intervalIndex);
                    long intervalEnd = intervalEnd(intervalIndex);
                    long intervalDuration = Math.max(1L, intervalEnd - intervalStart);
                    double intervalSeconds = intervalDuration / 1_000_000.0;
                    IntervalAggregate aggregate = nodeEntry.getValue()[intervalIndex];
                    GlobalIntervalAggregate global = globalAggregates[intervalIndex];
                    long processingTime = aggregate.processingTime();
                    double averageRealBlockTransactions = aggregate.realProposalCount == 0L
                            ? 0.0
                            : (double) aggregate.realProposalTransactionCount / aggregate.realProposalCount;
                    double fullBlockRatio = aggregate.realProposalCount == 0L
                            ? 0.0
                            : (double) aggregate.fullRealBlockCount / aggregate.realProposalCount;
                    double dummyPerRealRatio = aggregate.realProposalCount == 0L
                            ? 0.0
                            : (double) aggregate.tailDummyProposalCount / aggregate.realProposalCount;
                    writer.println(new StringBuilder()
                            .append(protocol).append(',')
                            .append(nodeId).append(',')
                            .append(intervalIndex).append(',')
                            .append(intervalStart).append(',')
                            .append(intervalEnd).append(',')
                            .append(parallelLeaders).append(',')
                            .append(segmentSize).append(',')
                            .append(EXPERIMENT_RUN_SEED).append(',')
                            .append(csvSafe(STUDY_RUN_TAG)).append(',')
                            .append(aggregate.realProposalCount).append(',')
                            .append(aggregate.realProposalTransactionCount).append(',')
                            .append(averageRealBlockTransactions).append(',')
                            .append(aggregate.fullRealBlockCount).append(',')
                            .append(fullBlockRatio).append(',')
                            .append(aggregate.tailDummyProposalCount).append(',')
                            .append(aggregate.tailDummyQcCount).append(',')
                            .append(aggregate.timeoutPlaceholderCount).append(',')
                            .append(aggregate.realQcCount).append(',')
                            .append(aggregate.completedSegmentCount).append(',')
                            .append(global.generatedTransactionCount).append(',')
                            .append(global.committedTransactionCount).append(',')
                            .append((double) global.pendingTransactionArea / intervalDuration).append(',')
                            .append(aggregate.fixedProcessingTime).append(',')
                            .append(aggregate.perTransactionProcessingTime).append(',')
                            .append(aggregate.perVoteProcessingTime).append(',')
                            .append(processingTime).append(',')
                            .append(aggregate.realBlockProcessingTime).append(',')
                            .append(aggregate.dummyProcessingTime).append(',')
                            .append(aggregate.timeoutPlaceholderProcessingTime).append(',')
                            .append(aggregate.otherProcessingTime).append(',')
                            .append(aggregate.leaderBuildFixedTime).append(',')
                            .append(aggregate.leaderBuildPerTransactionTime).append(',')
                            .append(aggregate.replicaProposalFixedTime).append(',')
                            .append(aggregate.replicaProposalPerTransactionTime).append(',')
                            .append(aggregate.leaderQcFixedTime).append(',')
                            .append(aggregate.leaderQcPerVoteTime).append(',')
                            .append(aggregate.realLeaderBuildTime).append(',')
                            .append(aggregate.realReplicaProposalTime).append(',')
                            .append(aggregate.realQcTime).append(',')
                            .append(aggregate.dummyLeaderBuildTime).append(',')
                            .append(aggregate.dummyReplicaProposalTime).append(',')
                            .append(aggregate.dummyQcTime).append(',')
                            .append(aggregate.placeholderLeaderBuildTime).append(',')
                            .append(aggregate.placeholderReplicaProposalTime).append(',')
                            .append(aggregate.placeholderQcTime).append(',')
                            .append(aggregate.proposalBroadcastToQuorumTime).append(',')
                            .append(aggregate.quorumToQcBuiltTime).append(',')
                            .append(aggregate.realProposalToQcTime).append(',')
                            .append(aggregate.realProposalToQcCount).append(',')
                            .append(aggregate.dummy1ToQcTime).append(',')
                            .append(aggregate.dummy1ToQcCount).append(',')
                            .append(aggregate.dummy2ToQcTime).append(',')
                            .append(aggregate.dummy2ToQcCount).append(',')
                            .append(aggregate.dummy3ToQcTime).append(',')
                            .append(aggregate.dummy3ToQcCount).append(',')
                            .append(aggregate.segmentConsensusTime).append(',')
                            .append(aggregate.completedSegmentCount).append(',')
                            .append(aggregate.tailQcToContiguousCommitTime).append(',')
                            .append(aggregate.tailQcToContiguousCommitCount).append(',')
                            .append(aggregate.epochGateWaitTime).append(',')
                            .append(aggregate.epochGateWaitCount).append(',')
                            .append(dummyPerRealRatio).append(',')
                            .append(intervalSeconds <= 0.0 ? 0.0 : aggregate.completedSegmentCount / intervalSeconds).append(',')
                            .append(intervalSeconds <= 0.0 ? 0.0 : aggregate.realQcCount / intervalSeconds).append(',')
                            .append((double) processingTime / intervalDuration).append(',')
                            .append((double) aggregate.fixedProcessingTime / intervalDuration).append(',')
                            .append((double) aggregate.perTransactionProcessingTime / intervalDuration).append(',')
                            .append((double) aggregate.perVoteProcessingTime / intervalDuration).append(',')
                            .append((double) aggregate.realBlockProcessingTime / intervalDuration).append(',')
                            .append((double) aggregate.dummyProcessingTime / intervalDuration).append(',')
                            .append(defaultParallelLeaders).append(',')
                            .append(currentRealLeaders).append(',')
                            .append(currentBarrierMembers).append(',')
                            .append(currentMembershipVersion).append(',')
                            .append(olgr ? membership.startedJoinEventCount() : 0L).append(',')
                            .append(olgr ? membership.completedJoinEventCount() : 0L).append(',')
                            .append(olgr ? membership.startedShrinkEventCount() : 0L).append(',')
                            .append(olgr ? membership.completedShrinkEventCount() : 0L).append(',')
                            .append(olgr ? membership.suppressedTriggerCount() : 0L));
                }
            }
        }
        dumped = true;
    }

    private static void finishTailQcToCommitIfPossible(SegmentLifecycle lifecycle) {
        if (lifecycle.tailQcToCommitRecorded
                || lifecycle.consensusCompletedTime < 0L
                || lifecycle.commitReadyTime < 0L) {
            return;
        }
        lifecycle.tailQcToCommitRecorded = true;
        long endTime = Math.max(lifecycle.consensusCompletedTime, lifecycle.commitReadyTime);
        addNodeSpan(
                lifecycle.protocol,
                lifecycle.nodeId,
                lifecycle.consensusCompletedTime,
                endTime,
                (aggregate, overlap) -> aggregate.tailQcToContiguousCommitTime += overlap
        );
        aggregateAt(lifecycle.protocol, lifecycle.nodeId, endTime).tailQcToContiguousCommitCount++;
    }

    private static void advancePendingArea(long targetTime) {
        long clippedTarget = Math.max(pendingAreaLastTime, Math.min(configuredEndTime, targetTime));
        if (clippedTarget <= pendingAreaLastTime) {
            return;
        }
        addGlobalSpan(pendingAreaLastTime, clippedTarget, (aggregate, overlap) ->
                aggregate.pendingTransactionArea += pendingTransactionCount * overlap);
        pendingAreaLastTime = clippedTarget;
    }

    private static long fixedCost(ConsensusProcessingStage stage) {
        return switch (stage) {
            case LEADER_BUILD_BLOCK -> CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME;
            case REPLICA_PROCESS_PROPOSAL -> CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME;
            case LEADER_BUILD_QC -> CONSENSUS_LEADER_BUILD_QC_BASE_TIME;
            case PBFT_REPLICA_PROCESS_VOTE -> PBFT_REPLICA_PROCESS_VOTE_BASE_TIME;
            case REPLICA_COMMIT_EXECUTE -> 0L;
        };
    }

    private static long transactionCost(ConsensusProcessingStage stage, int transactionCount) {
        return switch (stage) {
            case LEADER_BUILD_BLOCK -> CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME * (long) transactionCount;
            case REPLICA_PROCESS_PROPOSAL -> CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME * (long) transactionCount;
            default -> 0L;
        };
    }

    private static long voteCost(ConsensusProcessingStage stage, int voteCount) {
        return stage == ConsensusProcessingStage.LEADER_BUILD_QC
                ? CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME * (long) voteCount
                : 0L;
    }

    private static long proportionalPart(long overlap, long component, long total) {
        if (component <= 0L || total <= 0L) {
            return 0L;
        }
        return (long) Math.floor((double) overlap * component / total);
    }

    private static void recordSubjectStageTime(
            IntervalAggregate aggregate,
            ConsensusProcessingSubject subject,
            ConsensusProcessingStage stage,
            long overlap
    ) {
        if (subject == ConsensusProcessingSubject.REAL) {
            switch (stage) {
                case LEADER_BUILD_BLOCK -> aggregate.realLeaderBuildTime += overlap;
                case REPLICA_PROCESS_PROPOSAL -> aggregate.realReplicaProposalTime += overlap;
                case LEADER_BUILD_QC -> aggregate.realQcTime += overlap;
                default -> {
                }
            }
        } else if (subject == ConsensusProcessingSubject.TAIL_DUMMY) {
            switch (stage) {
                case LEADER_BUILD_BLOCK -> aggregate.dummyLeaderBuildTime += overlap;
                case REPLICA_PROCESS_PROPOSAL -> aggregate.dummyReplicaProposalTime += overlap;
                case LEADER_BUILD_QC -> aggregate.dummyQcTime += overlap;
                default -> {
                }
            }
        } else if (subject == ConsensusProcessingSubject.TIMEOUT_PLACEHOLDER) {
            switch (stage) {
                case LEADER_BUILD_BLOCK -> aggregate.placeholderLeaderBuildTime += overlap;
                case REPLICA_PROCESS_PROPOSAL -> aggregate.placeholderReplicaProposalTime += overlap;
                case LEADER_BUILD_QC -> aggregate.placeholderQcTime += overlap;
                default -> {
                }
            }
        }
    }

    private static void addNodeSpan(
            String protocol,
            int nodeId,
            long startInclusive,
            long endExclusive,
            NodeSpanMutator mutator
    ) {
        if (!initialized || nodeId <= 0 || endExclusive <= startInclusive) {
            return;
        }
        long clippedStart = Math.max(0L, startInclusive);
        long clippedEnd = Math.min(configuredEndTime, endExclusive);
        if (clippedEnd <= clippedStart) {
            return;
        }
        IntervalAggregate[] aggregates = aggregatesFor(protocol, nodeId);
        for (int index = 0; index < INTERVAL_BUCKET_COUNT; index++) {
            long overlapStart = Math.max(clippedStart, intervalStart(index));
            long overlapEnd = Math.min(clippedEnd, intervalEnd(index));
            if (overlapEnd > overlapStart) {
                mutator.apply(aggregates[index], overlapEnd - overlapStart);
            }
        }
    }

    private static void addGlobalSpan(long startInclusive, long endExclusive, GlobalSpanMutator mutator) {
        long clippedStart = Math.max(0L, startInclusive);
        long clippedEnd = Math.min(configuredEndTime, endExclusive);
        for (int index = 0; index < INTERVAL_BUCKET_COUNT; index++) {
            long overlapStart = Math.max(clippedStart, intervalStart(index));
            long overlapEnd = Math.min(clippedEnd, intervalEnd(index));
            if (overlapEnd > overlapStart) {
                mutator.apply(globalAggregates[index], overlapEnd - overlapStart);
            }
        }
    }

    private static IntervalAggregate aggregateAt(String protocol, int nodeId, long time) {
        return aggregatesFor(protocol, nodeId)[intervalIndexFor(time)];
    }

    private static GlobalIntervalAggregate globalAggregateAt(long time) {
        return globalAggregates[intervalIndexFor(time)];
    }

    private static IntervalAggregate[] aggregatesFor(String protocol, int nodeId) {
        Map<Integer, IntervalAggregate[]> byNode = AGGREGATES.computeIfAbsent(
                protocol == null ? "UNKNOWN" : protocol,
                ignored -> new LinkedHashMap<>()
        );
        return byNode.computeIfAbsent(nodeId, ignored -> {
            IntervalAggregate[] values = new IntervalAggregate[INTERVAL_BUCKET_COUNT];
            for (int index = 0; index < INTERVAL_BUCKET_COUNT; index++) {
                values[index] = new IntervalAggregate();
            }
            return values;
        });
    }

    private static long intervalStart(int intervalIndex) {
        return configuredEndTime * intervalIndex / INTERVAL_BUCKET_COUNT;
    }

    private static long intervalEnd(int intervalIndex) {
        return intervalIndex == INTERVAL_BUCKET_COUNT - 1
                ? configuredEndTime
                : configuredEndTime * (intervalIndex + 1L) / INTERVAL_BUCKET_COUNT;
    }

    private static int intervalIndexFor(long time) {
        long clipped = Math.max(0L, Math.min(configuredEndTime - 1L, time));
        return (int) Math.min(
                INTERVAL_BUCKET_COUNT - 1L,
                clipped * INTERVAL_BUCKET_COUNT / configuredEndTime
        );
    }

    private static String proposalKey(String protocol, int blockId) {
        // HotStuff 的 proposal broadcaster 与下一 view 的 QC builder 可能是不同节点，
        // 因此生命周期必须按全局唯一 blockId 关联，不能把当前处理节点写进 key。
        return protocol + ':' + blockId;
    }

    private static String segmentKey(String protocol, int nodeId, int epoch, int segmentId) {
        return protocol + ':' + nodeId + ':' + epoch + ':' + segmentId;
    }

    private static String csvSafe(String value) {
        return value == null ? "" : value.replace(',', '_').replace('\n', '_').replace('\r', '_');
    }

    private interface NodeSpanMutator {
        void apply(IntervalAggregate aggregate, long overlap);
    }

    private interface GlobalSpanMutator {
        void apply(GlobalIntervalAggregate aggregate, long overlap);
    }

    private static final class ProposalLifecycle {
        private final String protocol;
        private final int nodeId;
        private final int blockId;
        private final ConsensusProcessingSubject subject;
        private final int transactionCount;
        private final int epoch;
        private final int segmentId;
        private final int dummyIndex;
        private final long broadcastTime;
        private long quorumReachedTime = -1L;
        private long qcBuiltTime = -1L;

        private ProposalLifecycle(
                String protocol,
                int nodeId,
                int blockId,
                ConsensusProcessingSubject subject,
                int transactionCount,
                int epoch,
                int segmentId,
                int dummyIndex,
                long broadcastTime
        ) {
            this.protocol = protocol;
            this.nodeId = nodeId;
            this.blockId = blockId;
            this.subject = subject;
            this.transactionCount = transactionCount;
            this.epoch = epoch;
            this.segmentId = segmentId;
            this.dummyIndex = dummyIndex;
            this.broadcastTime = broadcastTime;
        }
    }

    private static final class SegmentLifecycle {
        private final String protocol;
        private final int nodeId;
        private final int epoch;
        private final int segmentId;
        private final long startTime;
        private long consensusCompletedTime = -1L;
        private long commitReadyTime = -1L;
        private boolean tailQcToCommitRecorded = false;

        private SegmentLifecycle(String protocol, int nodeId, int epoch, int segmentId, long startTime) {
            this.protocol = protocol;
            this.nodeId = nodeId;
            this.epoch = epoch;
            this.segmentId = segmentId;
            this.startTime = startTime;
        }
    }

    private static final class GlobalIntervalAggregate {
        private long generatedTransactionCount;
        private long committedTransactionCount;
        private long pendingTransactionArea;
    }

    private static final class IntervalAggregate {
        private long realProposalCount;
        private long realProposalTransactionCount;
        private long fullRealBlockCount;
        private long tailDummyProposalCount;
        private long tailDummyQcCount;
        private long timeoutPlaceholderCount;
        private long realQcCount;
        private long completedSegmentCount;

        private long fixedProcessingTime;
        private long perTransactionProcessingTime;
        private long perVoteProcessingTime;
        private long realBlockProcessingTime;
        private long dummyProcessingTime;
        private long timeoutPlaceholderProcessingTime;
        private long otherProcessingTime;

        private long leaderBuildFixedTime;
        private long leaderBuildPerTransactionTime;
        private long replicaProposalFixedTime;
        private long replicaProposalPerTransactionTime;
        private long leaderQcFixedTime;
        private long leaderQcPerVoteTime;
        private long realLeaderBuildTime;
        private long realReplicaProposalTime;
        private long realQcTime;
        private long dummyLeaderBuildTime;
        private long dummyReplicaProposalTime;
        private long dummyQcTime;
        private long placeholderLeaderBuildTime;
        private long placeholderReplicaProposalTime;
        private long placeholderQcTime;

        private long proposalBroadcastToQuorumTime;
        private long quorumToQcBuiltTime;
        private long realProposalToQcTime;
        private long realProposalToQcCount;
        private long dummy1ToQcTime;
        private long dummy1ToQcCount;
        private long dummy2ToQcTime;
        private long dummy2ToQcCount;
        private long dummy3ToQcTime;
        private long dummy3ToQcCount;
        private long unclassifiedDummyToQcTime;
        private long unclassifiedDummyToQcCount;
        private long segmentConsensusTime;
        private long tailQcToContiguousCommitTime;
        private long tailQcToContiguousCommitCount;
        private long epochGateWaitTime;
        private long epochGateWaitCount;

        private long processingTime() {
            return fixedProcessingTime + perTransactionProcessingTime + perVoteProcessingTime;
        }
    }
}
