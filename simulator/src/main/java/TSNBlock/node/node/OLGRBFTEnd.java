package TSNBlock.node.node;

import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.HotStuffBlock;
import TSNBlock.node.structure.OLGRBFTBlock;
import TSNBlock.node.structure.QuorumCertificate;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.ConsensusProcessingStage;
import TSNBlock.node.task.ConsensusProcessingSubject;
import TSNBlock.node.task.OLGRBFTProposalTask;
import TSNBlock.node.task.OLGRBFTMembershipTask;
import TSNBlock.node.task.OLGRBFTSegmentTimeoutTask;
import TSNBlock.node.task.OLGRBFTStartYearTask;
import TSNBlock.node.task.OLGRBFTVoteTask;
import TSNBlock.node.task.OLGRBFTYearQcAnnouncementTask;
import TSNBlock.node.node.protocol.OLGRBlockKind;
import TSNBlock.node.node.protocol.OLGRDynamicMembershipManager;
import TSNBlock.node.node.protocol.OLGRMembershipView;
import TSNBlock.node.node.protocol.BlockchainTransactionPool;
import TSNBlock.simulator.ConsensusTimeBreakdownCollector;
import TSNBlock.simulator.ExperimentCLoadController;
import TSNBlock.simulator.ISSProcessingRatioDiagnosisCollector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static TSNBlock.settings.SimulationConfiguration.DATA_SIZE_C;
import static TSNBlock.settings.SimulationConfiguration.BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME;
import static TSNBlock.settings.SimulationConfiguration.BEST_EFFORT_WAIT_MIN_TRANSACTIONS;
import static TSNBlock.settings.SimulationConfiguration.Block_Consensus_Mode;
import static TSNBlock.settings.SimulationConfiguration.ENABLE_HOTSTUFF_LOG;
import static TSNBlock.settings.SimulationConfiguration.MESSAGESCHEDULEDMODE;
import static TSNBlock.settings.SimulationConfiguration.MAX_TRANSACTIONS_PER_BLOCK;
import static TSNBlock.settings.SimulationConfiguration.OLGR_MODE;
import static TSNBlock.settings.SimulationConfiguration.OLGR_DYNAMIC_MEMBERSHIP_ENABLED;
import static TSNBlock.settings.SimulationConfiguration.OLGR_PARALLEL_LEADER_COUNT;
import static TSNBlock.settings.SimulationConfiguration.OLGR_SEGMENT_PROGRESS_TIMEOUT;
import static TSNBlock.settings.SimulationConfiguration.OLGR_TS_QUOTA_DUMMY_MAX_COUNT;
import static TSNBlock.settings.SimulationConfiguration.NUM_OF_NODES;
import static TSNBlock.settings.SimulationConfiguration.getEffectiveBlockStopHeightLimit;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;
import static TSNBlock.simulator.Main.HOTSTUFF_COMMIT_SUMMARY_FILE;
import static TSNBlock.simulator.Main.OLGR_YEAR_LAUNCH_SUMMARY_FILE;
import static TSNBlock.simulator.Main.OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE;
import static TSNBlock.simulator.Main.OLGR_SEQUENCE_GAP_SUMMARY_FILE;
import static TSNBlock.simulator.Main.OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * OLGR-BFT 共识终端。
 *
 * <p>OLGR-BFT 在类型上继承 ISSHotStuffEnd，但刻意不修改 ISSHotStuffEnd 已经稳定的私有 Epoch
 * 状态机。原因是两种协议的轮次边界本质不同：</p>
 *
 * <ul>
 *     <li>ISSHotStuff 的 Segment 链局限在一个 Epoch 内，依靠固定 tail dummy 把真实块冲刷到
 *     Three-Chain 提交深度，并以连续逻辑提交前缀作为下一 Epoch 条件；</li>
 *     <li>OLGR-BFT 移除 tail dummy，让同一个 Segment 的 parent/QC 链跨 Year 延续，并以当前
 *     Year 全部 Segment QC 作为下一 Year 条件。</li>
 * </ul>
 *
 * <p>本类复用 HotStuffEnd 提供的安全投票、proposal 本地处理、QC 聚合、Three-Chain 判定、
 * NonBlock commit 和真实网络发送公共骨架；只在子类中维护 OLGR 专属的 Segment/Year/屏障状态。</p>
 */
public class OLGRBFTEnd extends ISSHotStuffEnd {
    private static OLGRBFTBlock sharedGenesisBlock;
    private static final OLGRDynamicMembershipManager MEMBERSHIP =
            OLGRDynamicMembershipManager.getInstance();
    /** 每个节点分别维护所有 Segment 的长期 HotStuff 链状态；key 为 segmentId。 */
    private final Map<Integer, SegmentChainState> segmentChains = new HashMap<>();
    /**
     * 某个 Segment 在某个 Year 内的一次性 round 状态。
     *
     * 与跨 Year 持久化的 SegmentChainState 分开保存，避免构块/QC 幂等标记被误当成链状态带入下一 Year。
     */
    private final Map<String, SegmentRoundState> segmentRounds = new HashMap<>();
    /** owner leader 本地观察到的全 Year QC 集合；非 owner 节点不会收到 QC 通告。 */
    private final Map<Integer, YearBarrierState> yearBarriers = new HashMap<>();
    /** 每个 owner 独立维护的 Year gate；只决定本 owner 何时启动自己的 Segment。 */
    private final Map<Integer, YearLaunchState> yearLaunchStates = new HashMap<>();
    /** 区分真实交易广播和 proposal 被动导入，避免 imported 交易误触发 BEST_EFFORT_WAIT。 */
    private final Map<Integer, TransactionObservationSource> pendingTransactionSources = new HashMap<>();
    /** 同一 Year 内 transactionId -> proposalBlockId，防止不同 Segment 重复提同一交易。 */
    private final Map<Integer, Map<Integer, Integer>> proposedTxnOwnerByYear = new HashMap<>();
    /** 逻辑提交可能按 Segment 乱序到达，先按全局 sequence 缓冲，再推进连续前缀。 */
    private final Map<Integer, OLGRBFTBlock> committedLog = new HashMap<>();
    private final Map<Integer, Integer> committedSequenceToBlockId = new HashMap<>();
    private final Map<Integer, Integer> committedTxnIdToSequence = new HashMap<>();
    private final Set<Integer> printedCommitSequences = new HashSet<>();
    /** owner 侧 lifecycle proposal 的真实广播起点，用于把 join/drain 成本归入 DummyConsensusTime。 */
    private final Map<Integer, Long> lifecycleDummyBroadcastStartTimes = new HashMap<>();
    /**
     * TS mode Segment 0 can locally extend an already certified Year REAL block while the next
     * BEST_EFFORT_WAIT gate is closed. This state is deliberately separate from SegmentRoundState:
     * a Year still has exactly one REAL/barrier/sequence slot, whereas quota dummies have neither.
     */
    private final Map<Integer, TsQuotaDummyState> tsQuotaDummyStates = new HashMap<>();
    private int tsQuotaCompletionCount;
    private int tsQuotaDummyProposalCount;
    private int tsQuotaDummyQcCount;
    private int tsQuotaGateOpenedBeforeMaxCount;

    private int lastContiguousCommittedSequenceNumber = 0;
    private int latestContiguousCommittedYear = 0;
    private int lastReportedGapSequence = -1;
    private int lastReportedGapBufferedCount = -1;
    /** fresh Segment owner 独有的 G-D1-D2-D3 启动状态；同一时刻全局锁只允许一个。 */
    private JoinBootstrapState joinBootstrapState;

    public OLGRBFTEnd(
            int nodeID,
            int numConnection,
            int regionID,
            String routingTableName,
            String consensusAlgoName
    ) {
        super(nodeID, numConnection, regionID, routingTableName, consensusAlgoName);
    }

    @Override
    public void reset() {
        super.reset();
        segmentChains.clear();
        segmentRounds.clear();
        yearBarriers.clear();
        yearLaunchStates.clear();
        pendingTransactionSources.clear();
        proposedTxnOwnerByYear.clear();
        committedLog.clear();
        committedSequenceToBlockId.clear();
        committedTxnIdToSequence.clear();
        printedCommitSequences.clear();
        lifecycleDummyBroadcastStartTimes.clear();
        tsQuotaDummyStates.clear();
        tsQuotaCompletionCount = 0;
        tsQuotaDummyProposalCount = 0;
        tsQuotaDummyQcCount = 0;
        tsQuotaGateOpenedBeforeMaxCount = 0;
        lastContiguousCommittedSequenceNumber = 0;
        latestContiguousCommittedYear = 0;
        lastReportedGapSequence = -1;
        lastReportedGapBufferedCount = -1;
        joinBootstrapState = null;
        if (this.nodeID == 1) {
            sharedGenesisBlock = null;
            MEMBERSHIP.reset(
                    OLGR_PARALLEL_LEADER_COUNT,
                    NUM_OF_NODES,
                    OLGR_MODE,
                    System.getProperty("tsn.study.olgrDynamicLeaderIds", ""),
                    OLGR_DYNAMIC_MEMBERSHIP_ENABLED
            );
        }
    }

    @Override
    protected String consensusTimeBreakdownProtocolLabel() {
        return "OLGR-BFT";
    }

    @Override
    protected boolean isBestEffortProposalLeader() {
        return isOwnerLeader();
    }

    @Override
    protected void onTransactionObservedFromReceivePath(Transaction transaction) {
        if (transaction == null) {
            return;
        }
        if (committedTxnSet.contains(transaction)) {
            pendingTransactionSources.remove(transaction.getId());
            return;
        }
        TransactionObservationSource previous = pendingTransactionSources.put(
                transaction.getId(),
                TransactionObservationSource.RAW_ARRIVAL
        );
        // 先由 proposal 导入、后由正常广播补到的交易不会再次触发 onTransactionAccepted，
        // 因此来源升级时必须主动唤醒 Year gate 和正在等 bucket 交易的 Segment。
        if (previous == TransactionObservationSource.PROPOSAL_IMPORTED) {
            wakeOlgrTransactionGates(transaction);
        }
    }

    @Override
    protected void onTransactionImportedByProposal(Block sourceBlock, Transaction transaction) {
        if (transaction == null
                || committedTxnSet.contains(transaction)) {
            return;
        }
        pendingTransactionSources.putIfAbsent(
                transaction.getId(),
                TransactionObservationSource.PROPOSAL_IMPORTED
        );
    }

    @Override
    protected void onTransactionCommittedLocally(Transaction transaction) {
        if (transaction != null) {
            pendingTransactionSources.remove(transaction.getId());
        }
    }

    @Override
    protected void onTransactionAccepted(Transaction transaction) {
        wakeOlgrTransactionGates(transaction);
    }

    @Override
    public int getConsensusProgressIndex() {
        return lastContiguousCommittedSequenceNumber;
    }

    @Override
    public void genesisBlock() {
        if (MESSAGESCHEDULEDMODE) {
            throw new UnsupportedOperationException("OLGR-BFT does not support MESSAGESCHEDULEDMODE");
        }
        MEMBERSHIP.reset(
                OLGR_PARALLEL_LEADER_COUNT,
                NUM_OF_NODES,
                OLGR_MODE,
                System.getProperty("tsn.study.olgrDynamicLeaderIds", ""),
                OLGR_DYNAMIC_MEMBERSHIP_ENABLED
        );
        OLGRBFTBlock genesis = (OLGRBFTBlock) this.consensusAlgo.genesisBlock();
        sharedGenesisBlock = genesis;
        registerConsensusBlock(genesis);

        // reset() 在标准实验路径中会先执行；这里再校验一次初始布局，保证单元/smoke 直接调用
        // genesisBlock() 时也不会继承上一轮动态成员状态。
        OLGRMembershipView initialLayout = MEMBERSHIP.layout(0);
        if (initialLayout == null) {
            throw new IllegalStateException("OLGR initial membership layout is unavailable");
        }

        // 和 ISS 的分布式本地 Epoch manager 一样，node1 只负责创建共享 genesis，并把 Year 0
        // 启动事件分发给各 owner；后续 Year 不再经过 node1，而由每个 owner 本地 QC 屏障独立触发。
        for (int leaderId : initialLayout.ownerNodeIds()) {
            OLGRBFTEnd owner = (OLGRBFTEnd) NODE_MAP.get(leaderId);
            if (owner != null) {
                putTaskAbsoluteTime(new OLGRBFTStartYearTask(owner, 0, getCurrentTime()), getCurrentTime());
            }
        }
    }

    @Override
    public void nextBlock() {
        // OLGR 的后续 Year 只由 onQuorumCertificateBuilt -> Year QC 屏障驱动。
    }

    @Override
    public void receiveMessage(AbstractMessageTask message) {
        if (message instanceof OLGRBFTProposalTask) {
            handleProposal((OLGRBFTProposalTask) message);
            return;
        }
        if (message instanceof OLGRBFTVoteTask) {
            handleVote((OLGRBFTVoteTask) message);
            return;
        }
        if (message instanceof OLGRBFTYearQcAnnouncementTask) {
            handleYearQcAnnouncement((OLGRBFTYearQcAnnouncementTask) message);
            return;
        }
        if (message instanceof OLGRBFTMembershipTask) {
            handleMembershipMessage((OLGRBFTMembershipTask) message);
            return;
        }
        // 背景流量等非 OLGR 共识消息只消费网络资源，不进入状态机。
    }

    private boolean isTransitionJoinOwnerAuthorized(int year, int segmentId) {
        OLGRDynamicMembershipManager.EventSnapshot event = MEMBERSHIP.currentEvent();
        return event != null
                && event.type() == OLGRDynamicMembershipManager.LockState.JOINING
                && event.firstNormalYear() == year
                && event.changedSegmentId() == segmentId
                && event.ownerNodeId() == this.nodeID;
    }

    /** 每个正常 validator 完成完整 proposal 校验后都会调用；manager 按 blockId 全局幂等。 */
    private void observeDynamicMembershipTrigger(OLGRBFTBlock proposalBlock) {
        OLGRDynamicMembershipManager.TriggerResult result;
        try {
            result = MEMBERSHIP.observeValidatedProposal(proposalBlock, getCurrentTime());
        } catch (RuntimeException exception) {
            // 容量耗尽必须 fail-fast，但先把触发块和成员状态写入 CSV，避免异常退出后只剩堆栈。
            flushMembershipDiagnostics();
            throw exception;
        }
        flushMembershipDiagnostics();
        if (result.outcome() != OLGRDynamicMembershipManager.TriggerOutcome.SHRINK_STARTED
                || result.event() == null) {
            return;
        }
        // 成员决定是全局确定的；node1 只负责把缩容 notice/ACK 通过真实网络跑一遍，
        // 不负责 Year 推进，也不承担新 leader 交易同步。
        OLGRBFTEnd coordinator = (OLGRBFTEnd) NODE_MAP.get(1);
        if (coordinator != null) {
            coordinator.broadcastShrinkNotice(result.event());
        }
    }

    private void broadcastShrinkNotice(OLGRDynamicMembershipManager.EventSnapshot event) {
        handleMembershipAction(MEMBERSHIP.recordShrinkAck(this.nodeID, event.eventId(), getCurrentTime()));
        for (int nodeId = 1; nodeId <= NUM_OF_NODES; nodeId++) {
            if (nodeId == this.nodeID) {
                continue;
            }
            sendMembershipTask(
                    (OLGRBFTEnd) NODE_MAP.get(nodeId),
                    OLGRBFTMembershipTask.Kind.SHRINK_NOTICE,
                    event
            );
        }
        flushMembershipDiagnostics();
    }

    private void handleMembershipMessage(OLGRBFTMembershipTask task) {
        if (task.getKind() == OLGRBFTMembershipTask.Kind.SHRINK_NOTICE) {
            OLGRDynamicMembershipManager.EventSnapshot event = MEMBERSHIP.currentEvent();
            if (event == null || event.eventId() != task.getEventId()) {
                return;
            }
            OLGRBFTEnd coordinator = (OLGRBFTEnd) NODE_MAP.get(1);
            sendMembershipTask(coordinator, OLGRBFTMembershipTask.Kind.SHRINK_ACK, event);
            return;
        }
        if (task.getKind() == OLGRBFTMembershipTask.Kind.SHRINK_ACK && this.nodeID == 1) {
            handleMembershipAction(
                    MEMBERSHIP.recordShrinkAck(
                            task.getFrom().getNodeID(),
                            task.getEventId(),
                            getCurrentTime()
                    )
            );
            flushMembershipDiagnostics();
        }
    }

    private void sendMembershipTask(
            OLGRBFTEnd destination,
            OLGRBFTMembershipTask.Kind kind,
            OLGRDynamicMembershipManager.EventSnapshot event
    ) {
        if (destination == null) {
            return;
        }
        RouteSelection routeSelection = selectConsensusRoute(destination.getNodeID());
        OLGRBFTMembershipTask task = new OLGRBFTMembershipTask(
                this,
                destination,
                DATA_SIZE_C,
                getCurrentTime(),
                kind,
                event.eventId(),
                event.triggerYear(),
                event.changedSegmentId(),
                routeSelection.peerSP,
                routeSelection.allocatedSPLabel
        );
        dispatchConsensusTask(task, routeSelection);
    }

    private void handleMembershipAction(OLGRDynamicMembershipManager.MembershipAction action) {
        if (action == null || action.type() == OLGRDynamicMembershipManager.ActionType.NONE
                || action.type() == OLGRDynamicMembershipManager.ActionType.WAIT) {
            return;
        }
        if (action.type() == OLGRDynamicMembershipManager.ActionType.START_FRESH_JOIN
                && action.event() != null) {
            OLGRBFTEnd owner = (OLGRBFTEnd) NODE_MAP.get(action.event().ownerNodeId());
            if (owner != null) {
                owner.startFreshJoinBootstrap(action.event());
            }
            return;
        }
        if (action.type() == OLGRDynamicMembershipManager.ActionType.START_NEXT_YEAR_FOR_ALL) {
            scheduleYearForAllOwners(action.nextYear());
        }
    }

    private void scheduleYearForAllOwners(int year) {
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        if (layout == null) {
            throw new IllegalStateException("OLGR cannot schedule unavailable Year " + year);
        }
        long scheduledTime = getCurrentTime();
        for (Integer ownerId : layout.ownerNodeIds()) {
            OLGRBFTEnd owner = (OLGRBFTEnd) NODE_MAP.get(ownerId);
            if (owner != null) {
                putTaskAbsoluteTime(new OLGRBFTStartYearTask(owner, year, scheduledTime), scheduledTime);
            }
        }
    }

    private void startFreshJoinBootstrap(OLGRDynamicMembershipManager.EventSnapshot event) {
        if (event == null
                || !event.freshJoin()
                || event.ownerNodeId() != this.nodeID
                || MEMBERSHIP.currentEvent() == null
                || MEMBERSHIP.currentEvent().eventId() != event.eventId()) {
            return;
        }
        SegmentChainState existing = segmentChains.get(event.changedSegmentId());
        if (existing != null && existing.highQC != null) {
            throw new IllegalStateException("Fresh OLGR Segment already has a QC chain: " + event.changedSegmentId());
        }
        segmentChains.putIfAbsent(
                event.changedSegmentId(),
                new SegmentChainState(event.changedSegmentId(), event.ownerNodeId())
        );
        joinBootstrapState = new JoinBootstrapState(
                event.eventId(),
                event.triggerYear(),
                event.changedSegmentId()
        );
        scheduleJoinLifecycleBuild(OLGRBlockKind.SEGMENT_GENESIS);
    }

    /**
     * Fresh Segment 的 genesis 与三个 join dummy 都是真实广播、真实投票和真实 QC；这里只绕过
     * Year gate/global sequence，不绕过 HotStuff 处理。每个块必须等前一个 QC 成为 highQC 后才构造。
     */
    private void scheduleJoinLifecycleBuild(OLGRBlockKind kind) {
        JoinBootstrapState bootstrap = joinBootstrapState;
        if (bootstrap == null || bootstrap.buildScheduled) {
            return;
        }
        SegmentChainState chainState = segmentChains.get(bootstrap.segmentId);
        if (chainState == null) {
            throw new IllegalStateException("Missing OLGR fresh Segment chain " + bootstrap.segmentId);
        }
        if (kind == OLGRBlockKind.JOIN_DUMMY && chainState.highQC == null) {
            throw new IllegalStateException("OLGR join dummy cannot precede genesis QC");
        }
        bootstrap.buildScheduled = true;
        long proposalStartTime = getCurrentTime();
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.LEADER_BUILD_BLOCK,
                ConsensusProcessingSubject.TAIL_DUMMY,
                0,
                0,
                "OLGR join lifecycle build event=" + bootstrap.eventId
                        + " segment=" + bootstrap.segmentId
                        + " kind=" + kind,
                () -> finishJoinLifecycleBuild(kind, proposalStartTime)
        );
    }

    private void finishJoinLifecycleBuild(OLGRBlockKind kind, long proposalStartTime) {
        JoinBootstrapState bootstrap = joinBootstrapState;
        if (bootstrap == null) {
            return;
        }
        bootstrap.buildScheduled = false;
        OLGRDynamicMembershipManager.EventSnapshot event = MEMBERSHIP.currentEvent();
        if (event == null
                || event.eventId() != bootstrap.eventId
                || event.ownerNodeId() != this.nodeID) {
            return;
        }
        SegmentChainState chainState = segmentChains.get(bootstrap.segmentId);
        OLGRBFTBlock parent = kind == OLGRBlockKind.SEGMENT_GENESIS
                ? null
                : (OLGRBFTBlock) chainState.highQC.getCertifiedBlock();
        QuorumCertificate justify = kind == OLGRBlockKind.SEGMENT_GENESIS ? null : chainState.highQC;
        long chainHeight = Math.max(1L, chainState.currentView);
        OLGRBFTBlock lifecycleBlock = new OLGRBFTBlock(
                parent,
                this,
                proposalStartTime,
                kind == OLGRBlockKind.SEGMENT_GENESIS
                        ? TSNBlock.simulator.Main.GENESIS_SIZE
                        : Block.calculatePackedBlockSize(0),
                Collections.emptySet(),
                chainHeight,
                justify,
                bootstrap.year,
                bootstrap.segmentId,
                -1,
                -1,
                false,
                MEMBERSHIP.membershipVersion(),
                chainHeight,
                kind,
                bootstrap.eventId
        );
        if (!validateProposal(lifecycleBlock)) {
            throw new IllegalStateException("OLGR owner created invalid join lifecycle block " + lifecycleBlock.getId());
        }
        MEMBERSHIP.recordLifecyclePhase(
                bootstrap.eventId,
                getCurrentTime(),
                "LIFECYCLE_PROPOSAL_BUILT",
                kind + "_BLOCK_" + lifecycleBlock.getId()
        );
        flushMembershipDiagnostics();
        chainState.proposedViews.add(chainHeight);
        chainState.currentView = chainHeight;
        chainState.blockIdsByHeight.put(chainHeight, lifecycleBlock.getId());
        registerKnownBlock(chainState, lifecycleBlock);
        lifecycleDummyBroadcastStartTimes.put(lifecycleBlock.getId(), getCurrentTime());
        broadcastProposal(lifecycleBlock);
        scheduleProposalProcessingAndVote(
                chainState,
                lifecycleBlock,
                () -> sendVoteToOwner(lifecycleBlock),
                () -> isProposalStillRelevant(lifecycleBlock),
                "OLGR join lifecycle self-process event=" + bootstrap.eventId
                        + " segment=" + bootstrap.segmentId
        );
    }

    private void flushMembershipDiagnostics() {
        for (OLGRDynamicMembershipManager.DiagnosticRecord record : MEMBERSHIP.drainDiagnostics()) {
            if (OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE == null) {
                continue;
            }
            OLGR_MEMBERSHIP_EVENT_SUMMARY_FILE.println(new StringBuilder()
                    .append(record.eventId()).append(',')
                    .append(record.time()).append(',')
                    .append(record.eventType()).append(',')
                    .append(record.phase()).append(',')
                    .append(record.triggerYear()).append(',')
                    .append(record.triggerSegmentId()).append(',')
                    .append(record.triggerBlockId()).append(',')
                    .append(record.triggerTransactionCount()).append(',')
                    .append(record.oldP()).append(',')
                    .append(record.newP()).append(',')
                    .append(record.membershipVersion()).append(',')
                    .append(record.changedSegmentId()).append(',')
                    .append(record.ownerNodeId()).append(',')
                    .append(record.lockState()).append(',')
                    .append(record.reason()).append(',')
                    .append(record.ackCount()).append(',')
                    .append(record.requiredAckCount()).append(',')
                    .append(record.yearReportCount()).append(',')
                    .append(record.requiredYearReportCount()).append(',')
                    .append(record.cooldownOrigin()).append(',')
                    .append(record.cooldownBaselineYear()).append(',')
                    .append(record.cooldownFirstProtectedYear()).append(',')
                    .append(record.cooldownReleaseYear()).append(',')
                    .append(record.cooldownCompletedYears()).append(',')
                    .append(record.cooldownRemainingYears()).append(',')
                    .append(record.shrinkStreak()).append(',')
                    .append(record.requiredShrinkYears()).append(',')
                    .append(record.lowNormalBlockThresholdExclusive()).append(',')
                    .append(record.yearTotalTxnCount()).append(',')
                    .append(record.yearTxnThreshold()));
        }
    }

    /**
     * 检查并启动本 owner 负责的 Year。
     *
     * Y0-Y2 是跨 Year Three-Chain 的 bootstrap，允许零交易真实块直接提出；Y3 起先经过 Year gate，
     * gate 打开后还要单独检查本 Segment owned buckets 是否至少有一笔可打包交易。
     */
    public void startYear(int year) {
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        if (layout == null || year < 0) {
            return;
        }
        int segmentId = layout.segmentOwnedBy(this.nodeID);
        if (segmentId < 0) {
            return;
        }
        if (year > 0
                && !isYearBarrierComplete(year - 1)
                && !isTransitionJoinOwnerAuthorized(year, segmentId)) {
            return;
        }
        int sequenceNumber = layout.sequenceNumber(segmentId);
        if (sequenceNumber > getEffectiveBlockStopHeightLimit()) {
            return;
        }

        // 缩容后的三个 Year 中，退出 owner 不再读取交易池，而是各提出一个不占全局 sequence、
        // 但仍参加本 Year barrier 的 DRAIN dummy。其它真实成员继续走下方原有 Year gate。
        if (layout.isDrainingMember(segmentId)) {
            SegmentRoundState drainRound = segmentRound(year, segmentId);
            if (!drainRound.buildScheduled && drainRound.proposalBlockId == null && !drainRound.qcBuilt) {
                beginProposalBuild(
                        drainRound,
                        segmentChain(segmentId),
                        Collections.emptySet(),
                        OLGRBlockKind.DRAIN_DUMMY,
                        "DRAIN_DUMMY_" + layout.drainStage()
                );
            }
            return;
        }

        YearLaunchState launchState = yearLaunchState(year);
        if (launchState.nextScheduledCheckTime >= 0L
                && launchState.nextScheduledCheckTime <= getCurrentTime()) {
            launchState.nextScheduledCheckTime = -1L;
        }
        if (!launchState.gateOpened) {
            if (year <= 2) {
                openYearGate(
                        launchState,
                        year == 0 ? "GENESIS_BOOTSTRAP" : "FIRST_THREE_YEARS_ALL_QC"
                );
            } else if (isBestEffortWaitMode()) {
                initializeYearGateWaitIfNeeded(launchState);
                String gateReason = yearGateTriggerReason(launchState);
                if (gateReason == null) {
                    scheduleYearStart(
                            year,
                            launchState,
                            launchState.waitStartTime + BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME
                    );
                    return;
                }
                openYearGate(launchState, gateReason);
            } else {
                // BEST_EFFORT 在全 QC 后立即开闸；历史非 WAIT 模式也沿用直接开闸兼容语义。
                openYearGate(launchState, "BEST_EFFORT_ALL_QC");
            }
        }

        tryStartYearProposal(year, launchState);
    }

    private void tryStartYearProposal(int year, YearLaunchState launchState) {
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        if (layout == null) {
            return;
        }
        int segmentId = layout.segmentOwnedBy(this.nodeID);
        if (segmentId < 0 || !layout.isRealMember(segmentId)) {
            return;
        }
        // A next-Year REAL must never race an already constructed same-Year TS quota dummy.
        // Waiting for its QC makes the last dummy the deterministic parent of the REAL proposal.
        if (segmentId == 0 && isTsQuotaDummyChainInFlightForPreviousYear(year)) {
            return;
        }
        SegmentRoundState yearState = segmentRound(year, segmentId);
        if (!launchState.gateOpened
                || yearState.buildScheduled
                || yearState.proposalBlockId != null
                || yearState.qcBuilt
                || yearState.timedOut) {
            return;
        }

        SegmentChainState chainState = segmentChain(segmentId);
        if (expectedParent(chainState, year) == null) {
            return;
        }

        Set<Transaction> selectedTransactions = selectTransactionsForYear(year, segmentId);
        if (year >= 3 && isBestEffortLikeMode() && selectedTransactions.isEmpty()) {
            yearState.waitingForTransaction = true;
            scheduleSegmentProgressTimeoutIfNeeded(yearState);
            return;
        }

        yearState.waitingForTransaction = false;
        beginProposalBuild(
                yearState,
                chainState,
                selectedTransactions,
                OLGRBlockKind.REAL,
                year <= 2 ? "BOOTSTRAP_DIRECT" : "SEGMENT_TRANSACTION_READY"
        );
    }

    /** Starts the bounded private QC chain immediately after a Y>=3 TS REAL reaches quorum. */
    private void startTsQuotaDummyChainIfNeeded(OLGRBFTBlock realBlock) {
        if (OLGR_MODE != TSNBlock.node.node.protocol.OLGRBFTMode.TS
                || realBlock.getBlockKind() != OLGRBlockKind.REAL
                || realBlock.getYear() < 3
                || realBlock.getSegmentId() != 0
                || realBlock.getProposer().getNodeID() != this.nodeID) {
            return;
        }
        TsQuotaDummyState existing = tsQuotaDummyStates.get(realBlock.getYear());
        if (existing != null) {
            return;
        }
        TsQuotaDummyState state = new TsQuotaDummyState(
                realBlock.getYear(), realBlock.getId(), getCurrentTime(), realBlock.getId()
        );
        tsQuotaDummyStates.put(realBlock.getYear(), state);
        tsQuotaCompletionCount++;
        logTsQuotaDummy(state, 0, "QUOTA_COMPLETED", getCurrentTime(), null);
        scheduleNextTsQuotaDummyIfNeeded(state);
    }

    /** Builds D1-D3 only while the next Year has not opened its local BEST_EFFORT_WAIT gate. */
    private void scheduleNextTsQuotaDummyIfNeeded(TsQuotaDummyState state) {
        if (state == null || state.stopped || state.buildScheduled || state.inFlightBlockId != null) {
            return;
        }
        if (isNextYearGateOpened(state.year)) {
            stopTsQuotaDummyChain(state, "NEXT_YEAR_GATE_OPENED");
            return;
        }
        if (state.certifiedDummyCount >= OLGR_TS_QUOTA_DUMMY_MAX_COUNT) {
            stopTsQuotaDummyChain(state, "MAX_DUMMY_COUNT_REACHED");
            return;
        }
        SegmentChainState chainState = segmentChain(0);
        if (!(chainState.highQC != null && chainState.highQC.getCertifiedBlock() instanceof OLGRBFTBlock)) {
            return;
        }
        OLGRBFTBlock parent = (OLGRBFTBlock) chainState.highQC.getCertifiedBlock();
        if (parent.getId() != state.lastCertifiedBlockId) {
            throw new IllegalStateException(
                    "TS quota dummy parent drift: year=" + state.year
                            + " expected=" + state.lastCertifiedBlockId + " actual=" + parent.getId()
            );
        }
        long view = Math.max(1L, chainState.currentView);
        if (!chainState.proposedViews.add(view)) {
            return;
        }
        state.buildScheduled = true;
        state.reservedView = view;
        long proposalStartTime = getCurrentTime();
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.LEADER_BUILD_BLOCK,
                ConsensusProcessingSubject.TAIL_DUMMY,
                0,
                0,
                "OLGR TS quota dummy build year=" + state.year
                        + " index=" + (state.certifiedDummyCount + 1),
                () -> finishTsQuotaDummyBuild(state.year, proposalStartTime)
        );
    }

    private void finishTsQuotaDummyBuild(int year, long proposalStartTime) {
        TsQuotaDummyState state = tsQuotaDummyStates.get(year);
        if (state == null) {
            return;
        }
        state.buildScheduled = false;
        if (state.stopped || isNextYearGateOpened(year)) {
            // D2/D3 may have reserved a view while its build-delay task was in flight. If the
            // next Year gate wins before broadcast, return that reservation so the next REAL can
            // reuse the exact view rather than silently failing proposedViews.add(view).
            releaseTsQuotaDummyReservedView(state);
            stopTsQuotaDummyChain(state, "NEXT_YEAR_GATE_OPENED_BEFORE_BUILD");
            return;
        }
        SegmentChainState chainState = segmentChain(0);
        if (state.inFlightBlockId != null || chainState.highQC == null
                || !(chainState.highQC.getCertifiedBlock() instanceof OLGRBFTBlock)) {
            return;
        }
        OLGRBFTBlock parent = (OLGRBFTBlock) chainState.highQC.getCertifiedBlock();
        if (parent.getId() != state.lastCertifiedBlockId) {
            return;
        }
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        if (layout == null || layout.ownerNodeId(0) != this.nodeID) {
            return;
        }
        long chainHeight = Math.max(1L, chainState.currentView);
        OLGRBFTBlock dummy = new OLGRBFTBlock(
                parent,
                this,
                proposalStartTime,
                Block.calculatePackedBlockSize(0),
                Collections.emptySet(),
                chainHeight,
                chainState.highQC,
                year,
                0,
                -1,
                -1,
                false,
                layout.membershipVersion(),
                chainHeight,
                OLGRBlockKind.TS_QUOTA_DUMMY,
                -1L
        );
        if (!validateProposal(dummy)) {
            throw new IllegalStateException("Owner created invalid TS quota dummy: block=" + dummy.getId());
        }
        state.inFlightBlockId = dummy.getId();
        state.inFlightDummyIndex = state.certifiedDummyCount + 1;
        state.reservedView = -1L;
        chainState.blockIdsByHeight.put(chainHeight, dummy.getId());
        chainState.currentView = Math.max(chainState.currentView, chainHeight);
        registerKnownBlock(chainState, dummy);
        lifecycleDummyBroadcastStartTimes.put(dummy.getId(), getCurrentTime());
        tsQuotaDummyProposalCount++;
        logTsQuotaDummy(state, state.inFlightDummyIndex, "DUMMY_PROPOSED", getCurrentTime(), dummy);
        broadcastProposal(dummy);
        scheduleProposalProcessingAndVote(
                chainState,
                dummy,
                () -> sendVoteToOwner(dummy),
                () -> isProposalStillRelevant(dummy),
                "OLGR TS quota dummy self-process year=" + year
                        + " index=" + state.inFlightDummyIndex
        );
    }

    private void onTsQuotaDummyQcBuilt(OLGRBFTBlock dummy) {
        TsQuotaDummyState state = tsQuotaDummyStates.get(dummy.getYear());
        if (state == null || !Objects.equals(state.inFlightBlockId, dummy.getId())) {
            return;
        }
        Long broadcastStart = lifecycleDummyBroadcastStartTimes.remove(dummy.getId());
        if (broadcastStart != null) {
            ConsensusTimeBreakdownCollector.recordDummyConsensusSpan(
                    consensusTimeBreakdownProtocolLabel(), this.getNodeID(), broadcastStart, getCurrentTime()
            );
        }
        state.lastCertifiedBlockId = dummy.getId();
        state.inFlightBlockId = null;
        state.certifiedDummyCount++;
        tsQuotaDummyQcCount++;
        logTsQuotaDummy(state, state.certifiedDummyCount, "DUMMY_QC_BUILT", getCurrentTime(), dummy);
        if (state.stopAfterInFlightQc || isNextYearGateOpened(state.year)) {
            stopTsQuotaDummyChain(state, "NEXT_YEAR_GATE_OPENED");
        } else {
            scheduleNextTsQuotaDummyIfNeeded(state);
        }
    }

    private void onTsNextYearGateOpened(int year) {
        TsQuotaDummyState state = tsQuotaDummyStates.get(year - 1);
        if (state == null || state.stopped) {
            return;
        }
        state.nextYearGateOpenTime = getCurrentTime();
        if (state.certifiedDummyCount < OLGR_TS_QUOTA_DUMMY_MAX_COUNT) {
            tsQuotaGateOpenedBeforeMaxCount++;
        }
        if (state.inFlightBlockId == null && !state.buildScheduled) {
            stopTsQuotaDummyChain(state, "NEXT_YEAR_GATE_OPENED");
        } else {
            // An already broadcast proposal remains valid; its QC is the safe parent hand-off point.
            state.stopAfterInFlightQc = true;
            logTsQuotaDummy(state, state.inFlightDummyIndex, "GATE_OPEN_WAITING_IN_FLIGHT_DUMMY", getCurrentTime(), null);
        }
    }

    private void stopTsQuotaDummyChain(TsQuotaDummyState state, String reason) {
        if (state == null || state.stopped) {
            return;
        }
        state.stopped = true;
        state.stopReason = reason;
        logTsQuotaDummy(state, state.certifiedDummyCount, "CHAIN_STOPPED", getCurrentTime(), null);
        YearLaunchState nextYear = yearLaunchStates.get(state.year + 1);
        if (nextYear != null && nextYear.gateOpened) {
            scheduleYearStart(state.year + 1, nextYear, getCurrentTime());
        }
    }

    private void releaseTsQuotaDummyReservedView(TsQuotaDummyState state) {
        if (state.reservedView < 0L) {
            return;
        }
        SegmentChainState chainState = segmentChains.get(0);
        if (chainState != null) {
            chainState.proposedViews.remove(state.reservedView);
        }
        state.reservedView = -1L;
    }

    private boolean isNextYearGateOpened(int year) {
        YearLaunchState nextYear = yearLaunchStates.get(year + 1);
        return nextYear != null && nextYear.gateOpened;
    }

    private boolean isTsQuotaDummyChainInFlightForPreviousYear(int year) {
        TsQuotaDummyState state = tsQuotaDummyStates.get(year - 1);
        return state != null && !state.stopped && (state.buildScheduled || state.inFlightBlockId != null);
    }

    private void logTsQuotaDummy(
            TsQuotaDummyState state,
            int dummyIndex,
            String event,
            long eventTime,
            OLGRBFTBlock dummy
    ) {
        if (OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE == null || state == null) {
            return;
        }
        OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE.println(new StringBuilder()
                .append(state.year).append(',')
                .append(0).append(',')
                .append(state.triggerRealBlockId).append(',')
                .append(state.quotaCompletionTime).append(',')
                .append(dummyIndex).append(',')
                .append(event).append(',')
                .append(eventTime).append(',')
                .append(dummy == null ? "" : dummy.getId()).append(',')
                .append(dummy == null ? "" : dummy.getSegmentChainHeight()).append(',')
                .append(state.nextYearGateOpenTime >= 0L).append(',')
                .append(state.nextYearGateOpenTime >= 0L ? state.nextYearGateOpenTime : "").append(',')
                .append(state.stopReason).append(',')
                .append(state.certifiedDummyCount));
        OLGR_TS_QUOTA_DUMMY_SUMMARY_FILE.flush();
    }

    private void beginProposalBuild(
            SegmentRoundState yearState,
            SegmentChainState chainState,
            Set<Transaction> selectedTransactions,
            OLGRBlockKind blockKind,
            String proposalReason
    ) {
        if (yearState.buildScheduled || yearState.proposalBlockId != null || yearState.qcBuilt) {
            return;
        }
        long view = Math.max(1L, chainState.currentView);
        if (!chainState.proposedViews.add(view)) {
            return;
        }
        yearState.buildScheduled = true;
        yearState.currentPackableTxnCountAtProposal = selectedTransactions.size();
        long proposalStartTime = getCurrentTime();
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.LEADER_BUILD_BLOCK,
                blockKind == OLGRBlockKind.TIMEOUT_PLACEHOLDER
                        ? ConsensusProcessingSubject.TIMEOUT_PLACEHOLDER
                        : blockKind == OLGRBlockKind.DRAIN_DUMMY
                        ? ConsensusProcessingSubject.TAIL_DUMMY
                        : ConsensusProcessingSubject.REAL,
                selectedTransactions.size(),
                0,
                "OLGR leader build block year=" + yearState.year
                        + " segment=" + yearState.segmentId
                        + " sequence=" + yearState.sequenceNumber
                        + " node=" + this.getNodeID(),
                () -> finishProposalBuild(
                        yearState,
                        chainState,
                        proposalStartTime,
                        selectedTransactions,
                        blockKind,
                        proposalReason
                )
        );
    }

    private void finishProposalBuild(
            SegmentRoundState yearState,
            SegmentChainState chainState,
            long proposalStartTime,
            Set<Transaction> selectedTransactions,
            OLGRBlockKind blockKind,
            String proposalReason
    ) {
        yearState.buildScheduled = false;
        OLGRMembershipView layout = MEMBERSHIP.layout(yearState.year);
        if (layout == null
                || yearState.proposalBlockId != null
                || this.nodeID != layout.ownerNodeId(yearState.segmentId)) {
            return;
        }
        if (yearState.year > 0
                && !isYearBarrierComplete(yearState.year - 1)
                && !isTransitionJoinOwnerAuthorized(yearState.year, yearState.segmentId)) {
            return;
        }
        OLGRBFTBlock parent = expectedParent(chainState, yearState.year);
        if (parent == null) {
            return;
        }

        OLGRBFTBlock proposalBlock = new OLGRBFTBlock(
                parent,
                this,
                proposalStartTime,
                Block.calculatePackedBlockSize(selectedTransactions.size()),
                selectedTransactions,
                Math.max(1L, chainState.currentView),
                chainState.highQC,
                yearState.year,
                yearState.segmentId,
                yearState.sequenceNumber,
                blockKind == OLGRBlockKind.DRAIN_DUMMY
                        ? -1
                        : primaryAssignedBucket(yearState.year, yearState.segmentId),
                blockKind == OLGRBlockKind.TIMEOUT_PLACEHOLDER,
                layout.membershipVersion(),
                Math.max(1L, chainState.currentView),
                blockKind,
                blockKind == OLGRBlockKind.DRAIN_DUMMY && MEMBERSHIP.currentEvent() != null
                        ? MEMBERSHIP.currentEvent().eventId()
                        : -1L
        );
        if (!validateProposal(proposalBlock)) {
            throw new IllegalStateException("OLGR owner created an invalid proposal: block=" + proposalBlock.getId());
        }

        yearState.proposalBlockId = proposalBlock.getId();
        chainState.blockIdsByHeight.put(proposalBlock.getSegmentChainHeight(), proposalBlock.getId());
        chainState.currentView = Math.max(chainState.currentView, proposalBlock.getView());
        registerKnownBlock(chainState, proposalBlock);
        registerProposalOwnership(proposalBlock);
        if (proposalBlock.getBlockKind() == OLGRBlockKind.REAL) {
            lockTransactionsForBlock(proposalBlock);
        }
        ISSProcessingRatioDiagnosisCollector.recordProposalBroadcast(
                consensusTimeBreakdownProtocolLabel(),
                this.getNodeID(),
                proposalBlock.getId(),
                blockKind == OLGRBlockKind.TIMEOUT_PLACEHOLDER
                        ? ConsensusProcessingSubject.TIMEOUT_PLACEHOLDER
                        : blockKind == OLGRBlockKind.DRAIN_DUMMY
                        ? ConsensusProcessingSubject.TAIL_DUMMY
                        : ConsensusProcessingSubject.REAL,
                proposalBlock.getTransactionCount(),
                proposalBlock.getYear(),
                proposalBlock.getSegmentId(),
                0,
                getCurrentTime()
        );
        if (blockKind == OLGRBlockKind.DRAIN_DUMMY) {
            lifecycleDummyBroadcastStartTimes.put(proposalBlock.getId(), getCurrentTime());
        }
        broadcastProposal(proposalBlock);
        observeDynamicMembershipTrigger(proposalBlock);
        scheduleProposalProcessingAndVote(
                chainState,
                proposalBlock,
                () -> sendVoteToOwner(proposalBlock),
                () -> isProposalStillRelevant(proposalBlock),
                "OLGR owner self-process proposal year=" + proposalBlock.getYear()
                        + " segment=" + proposalBlock.getSegmentId()
        );
        yearState.proposalReason = proposalReason;
        logYearLaunch(proposalBlock, yearLaunchState(yearState.year), proposalReason);
    }

    /** Y>=3 的 owner-side progress timeout；原 owner 直接用 placeholder 为自己的 Segment 收口。 */
    public void onSegmentProgressTimeout(int year, int segmentId) {
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        if (layout == null
                || layout.ownerNodeId(segmentId) != this.nodeID
                || !layout.isRealMember(segmentId)
                || year < 3) {
            return;
        }
        SegmentRoundState yearState = segmentRound(year, segmentId);
        yearState.progressTimeoutScheduled = false;
        if (yearState.proposalBlockId != null
                || yearState.buildScheduled
                || yearState.qcBuilt
                || yearState.timedOut
                || !yearLaunchState(year).gateOpened) {
            return;
        }
        yearState.timedOut = true;
        yearState.waitingForTransaction = false;
        beginProposalBuild(
                yearState,
                segmentChain(segmentId),
                Collections.emptySet(),
                OLGRBlockKind.TIMEOUT_PLACEHOLDER,
                "SEGMENT_PROGRESS_TIMEOUT_PLACEHOLDER"
        );
    }

    private void scheduleSegmentProgressTimeoutIfNeeded(SegmentRoundState yearState) {
        if (yearState.progressTimeoutScheduled
                || yearState.timedOut
                || yearState.proposalBlockId != null
                || yearState.buildScheduled) {
            return;
        }
        yearState.progressTimeoutScheduled = true;
        yearState.progressTimeoutAt = getCurrentTime() + OLGR_SEGMENT_PROGRESS_TIMEOUT;
        putTaskAbsoluteTime(
                new OLGRBFTSegmentTimeoutTask(
                        this,
                        yearState.year,
                        yearState.segmentId,
                        yearState.progressTimeoutAt
                ),
                yearState.progressTimeoutAt
        );
    }

    private void wakeOlgrTransactionGates(Transaction transaction) {
        if (!isOwnerLeader() || transaction == null) {
            return;
        }
        for (YearLaunchState launchState : yearLaunchStates.values()) {
            if (launchState.year < 3 || launchState.gateOpened || launchState.waitStartTime < 0L) {
                continue;
            }
            trackYearGateTransactionIfEligible(launchState, transaction);
            if (yearGateTriggerReason(launchState) != null) {
                scheduleYearStart(launchState.year, launchState, getCurrentTime());
            }
        }
        for (SegmentRoundState yearState : segmentRounds.values()) {
            if (!yearState.waitingForTransaction
                    || yearState.timedOut
                    || yearState.proposalBlockId != null
                    || MEMBERSHIP.layout(yearState.year) == null
                    || MEMBERSHIP.layout(yearState.year).ownerNodeId(yearState.segmentId) != this.nodeID
                    || !belongsToOwnedBucket(yearState.year, yearState.segmentId, transaction)) {
                continue;
            }
            if (!selectTransactionsForYear(yearState.year, yearState.segmentId).isEmpty()) {
                scheduleYearStart(yearState.year, yearLaunchState(yearState.year), getCurrentTime());
            }
        }
    }

    private void initializeYearGateWaitIfNeeded(YearLaunchState launchState) {
        if (launchState.waitStartTime < 0L) {
            launchState.waitStartTime = getCurrentTime();
        }
        if (launchState.snapshotInitialized) {
            return;
        }
        for (Transaction transaction : TxnPool) {
            trackYearGateTransactionIfEligible(launchState, transaction);
        }
        launchState.snapshotInitialized = true;
    }

    private void trackYearGateTransactionIfEligible(
            YearLaunchState launchState,
            Transaction transaction
    ) {
        if (!isNetPendingRawTransaction(transaction)) {
            return;
        }
        if (launchState.gateTxnIds.add(transaction.getId()) && transaction.isTimeSensitive()) {
            launchState.gateTimeSensitiveTxnIds.add(transaction.getId());
        }
    }

    private boolean isNetPendingRawTransaction(Transaction transaction) {
        return transaction != null
                && TxnPool.contains(transaction)
                && !committedTxnSet.contains(transaction)
                && !lockedTxnPool.contains(transaction)
                && !globallyLockedTxnIds.contains(transaction.getId())
                && !BlockchainTransactionPool.contains(transaction)
                && pendingTransactionSources.get(transaction.getId()) == TransactionObservationSource.RAW_ARRIVAL;
    }

    private String yearGateTriggerReason(YearLaunchState launchState) {
        OLGRMembershipView layout = MEMBERSHIP.layout(launchState.year);
        if (layout == null) {
            return null;
        }
        int currentP = layout.realMemberCount();
        if (launchState.gateTimeSensitiveTxnIds.size() >= currentP) {
            return "TIME_SENSITIVE_THRESHOLD_READY";
        }
        if (launchState.gateTxnIds.size()
                >= currentP * BEST_EFFORT_WAIT_MIN_TRANSACTIONS) {
            return "TRANSACTION_THRESHOLD_READY";
        }
        if (launchState.waitStartTime >= 0L
                && getCurrentTime() - launchState.waitStartTime >= BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME) {
            return "GST_MINUS_10S_TIMEOUT_READY";
        }
        return null;
    }

    private void openYearGate(YearLaunchState launchState, String gateReason) {
        if (launchState.gateOpened) {
            return;
        }
        if (launchState.waitStartTime >= 0L) {
            ISSProcessingRatioDiagnosisCollector.recordEpochGateSpan(
                    consensusTimeBreakdownProtocolLabel(),
                    this.nodeID,
                    launchState.waitStartTime,
                    getCurrentTime()
            );
        }
        launchState.gateOpened = true;
        launchState.gateReason = gateReason;
        launchState.gateTxnCountAtOpen = launchState.gateTxnIds.size();
        launchState.gateTimeSensitiveTxnCountAtOpen = launchState.gateTimeSensitiveTxnIds.size();
        launchState.waitStartTime = -1L;
        launchState.nextScheduledCheckTime = -1L;
        if (this.nodeID == 1 && launchState.year > 0) {
            onTsNextYearGateOpened(launchState.year);
        }
    }

    private void scheduleYearStart(int year, YearLaunchState launchState, long scheduledTime) {
        long targetTime = Math.max(getCurrentTime(), scheduledTime);
        if (launchState.nextScheduledCheckTime >= 0L
                && launchState.nextScheduledCheckTime <= targetTime) {
            return;
        }
        launchState.nextScheduledCheckTime = targetTime;
        putTaskAbsoluteTime(new OLGRBFTStartYearTask(this, year, targetTime), targetTime);
    }

    private YearLaunchState yearLaunchState(int year) {
        return yearLaunchStates.computeIfAbsent(year, YearLaunchState::new);
    }

    private void handleProposal(OLGRBFTProposalTask proposalTask) {
        OLGRBFTBlock proposalBlock = proposalTask.getProposalBlock();
        if (!validateProposal(proposalBlock)) {
            if (proposalBlock != null
                    && (proposalBlock.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                    || proposalBlock.getBlockKind() == OLGRBlockKind.JOIN_DUMMY)
                    && (this.nodeID == 1 || this.nodeID == NUM_OF_NODES)) {
                MEMBERSHIP.recordLifecyclePhase(
                        proposalBlock.getLifecycleEventId(),
                        getCurrentTime(),
                        "LIFECYCLE_PROPOSAL_REJECTED",
                        proposalBlock.getBlockKind() + "_AT_NODE_" + this.nodeID
                );
                flushMembershipDiagnostics();
            }
            return;
        }
        if ((proposalBlock.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                || proposalBlock.getBlockKind() == OLGRBlockKind.JOIN_DUMMY)
                && (this.nodeID == 1 || this.nodeID == NUM_OF_NODES)) {
            MEMBERSHIP.recordLifecyclePhase(
                    proposalBlock.getLifecycleEventId(),
                    getCurrentTime(),
                    "LIFECYCLE_PROPOSAL_ACCEPTED",
                    proposalBlock.getBlockKind() + "_AT_NODE_" + this.nodeID
            );
            flushMembershipDiagnostics();
        }
        SegmentChainState chainState = segmentChain(proposalBlock.getSegmentId());
        if (proposalBlock.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                || proposalBlock.getBlockKind() == OLGRBlockKind.JOIN_DUMMY) {
            chainState.blockIdsByHeight.put(proposalBlock.getSegmentChainHeight(), proposalBlock.getId());
            chainState.currentView = Math.max(chainState.currentView, proposalBlock.getSegmentChainHeight());
            registerKnownBlock(chainState, proposalBlock);
            scheduleProposalProcessingAndVote(
                    chainState,
                    proposalBlock,
                    () -> sendVoteToOwner(proposalBlock),
                    () -> isProposalStillRelevant(proposalBlock),
                    "OLGR replica process join lifecycle event=" + proposalBlock.getLifecycleEventId()
            );
            return;
        }
        if (proposalBlock.getBlockKind() == OLGRBlockKind.TS_QUOTA_DUMMY) {
            Integer existingAtHeight = chainState.blockIdsByHeight.putIfAbsent(
                    proposalBlock.getSegmentChainHeight(), proposalBlock.getId()
            );
            if (existingAtHeight != null && existingAtHeight != proposalBlock.getId()) {
                throw new IllegalStateException(
                        "Conflicting TS quota dummy at chain height=" + proposalBlock.getSegmentChainHeight()
                );
            }
            chainState.currentView = Math.max(chainState.currentView, proposalBlock.getView());
            registerKnownBlock(chainState, proposalBlock);
            scheduleProposalProcessingAndVote(
                    chainState,
                    proposalBlock,
                    () -> sendVoteToOwner(proposalBlock),
                    () -> isProposalStillRelevant(proposalBlock),
                    "OLGR replica process TS quota dummy year=" + proposalBlock.getYear()
            );
            return;
        }
        SegmentRoundState yearState = segmentRound(proposalBlock.getYear(), proposalBlock.getSegmentId());
        if (yearState.proposalBlockId != null && yearState.proposalBlockId != proposalBlock.getId()) {
            throw new IllegalStateException(
                    "OLGR conflicting proposal for the same Year/Segment: year=" + proposalBlock.getYear()
                            + " segment=" + proposalBlock.getSegmentId()
                            + " firstBlock=" + yearState.proposalBlockId
                            + " secondBlock=" + proposalBlock.getId()
            );
        }
        yearState.proposalBlockId = proposalBlock.getId();
        chainState.blockIdsByHeight.put(proposalBlock.getSegmentChainHeight(), proposalBlock.getId());
        chainState.currentView = Math.max(chainState.currentView, proposalBlock.getView());
        registerKnownBlock(chainState, proposalBlock);
        registerProposalOwnership(proposalBlock);
        observeDynamicMembershipTrigger(proposalBlock);
        scheduleProposalProcessingAndVote(
                chainState,
                proposalBlock,
                () -> sendVoteToOwner(proposalBlock),
                () -> isProposalStillRelevant(proposalBlock),
                "OLGR replica process proposal year=" + proposalBlock.getYear()
                        + " segment=" + proposalBlock.getSegmentId()
        );
    }

    private void handleVote(OLGRBFTVoteTask voteTask) {
        OLGRBFTBlock votedBlock = voteTask.getVotedBlock();
        if (votedBlock == null || this.nodeID != votedBlock.getProposer().getNodeID()) {
            return;
        }
        SegmentChainState existingChain = segmentChains.get(votedBlock.getSegmentId());
        if (existingChain != null && existingChain.quorumCertificates.containsKey(votedBlock.getId())) {
            // QC 已形成后的晚到票只做幂等丢弃。尤其 fresh D3 会立即提升 membershipVersion，
            // 不能再把迟到票误记成“新成员版本下的非法 proposal”。
            return;
        }
        if (!validateProposal(votedBlock)) {
            if (votedBlock.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                    || votedBlock.getBlockKind() == OLGRBlockKind.JOIN_DUMMY) {
                MEMBERSHIP.recordLifecyclePhase(
                        votedBlock.getLifecycleEventId(),
                        getCurrentTime(),
                        "LIFECYCLE_VOTE_REJECTED",
                        votedBlock.getBlockKind() + "_FROM_NODE_" + voteTask.getFrom().getNodeID()
                );
                flushMembershipDiagnostics();
            }
            return;
        }
        SegmentChainState chainState = segmentChain(votedBlock.getSegmentId());
        registerKnownBlock(chainState, votedBlock);
        Set<Integer> voters = chainState.voteCollectors.computeIfAbsent(votedBlock.getId(), ignored -> new HashSet<>());
        if (!voters.add(voteTask.getFrom().getNodeID())) {
            return;
        }
        if ((votedBlock.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                || votedBlock.getBlockKind() == OLGRBlockKind.JOIN_DUMMY)
                && (voters.size() == 1 || voters.size() == quorumSize() - 1 || voters.size() == quorumSize())) {
            MEMBERSHIP.recordLifecyclePhase(
                    votedBlock.getLifecycleEventId(),
                    getCurrentTime(),
                    "LIFECYCLE_VOTE_COUNT",
                    votedBlock.getBlockKind() + "_VOTES_" + voters.size()
            );
            flushMembershipDiagnostics();
        }
        scheduleQcBuildIfReady(chainState, votedBlock);
    }

    private void handleYearQcAnnouncement(OLGRBFTYearQcAnnouncementTask announcementTask) {
        OLGRMembershipView layout = MEMBERSHIP.layout(announcementTask.getYear());
        if (layout == null || layout.segmentOwnedBy(this.nodeID) < 0) {
            return;
        }
        OLGRBFTBlock certifiedBlock = announcementTask.getCertifiedBlock();
        if (certifiedBlock == null
                || announcementTask.getFrom().getNodeID() != layout.ownerNodeId(announcementTask.getSegmentId())
                || announcementTask.getYear() != certifiedBlock.getYear()
                || announcementTask.getSegmentId() != certifiedBlock.getSegmentId()) {
            return;
        }
        registerYearQc(announcementTask.getYear(), announcementTask.getSegmentId(), announcementTask.getQuorumCertificate());
    }

    @Override
    protected boolean isProposalProcessingStillRelevant(HotStuffCoreState state, HotStuffBlock proposalBlock) {
        if (!(state instanceof SegmentChainState) || !(proposalBlock instanceof OLGRBFTBlock)) {
            return super.isProposalProcessingStillRelevant(state, proposalBlock);
        }
        return isProposalStillRelevant((OLGRBFTBlock) proposalBlock);
    }

    @Override
    protected ConsensusProcessingSubject processingSubjectForBlock(HotStuffBlock proposalBlock) {
        if (proposalBlock instanceof OLGRBFTBlock) {
            OLGRBlockKind kind = ((OLGRBFTBlock) proposalBlock).getBlockKind();
            if (kind == OLGRBlockKind.TIMEOUT_PLACEHOLDER) {
                return ConsensusProcessingSubject.TIMEOUT_PLACEHOLDER;
            }
            if (kind == OLGRBlockKind.SEGMENT_GENESIS
                    || kind == OLGRBlockKind.JOIN_DUMMY
                    || kind == OLGRBlockKind.DRAIN_DUMMY
                    || kind == OLGRBlockKind.TS_QUOTA_DUMMY) {
                return ConsensusProcessingSubject.TAIL_DUMMY;
            }
        }
        return ConsensusProcessingSubject.REAL;
    }

    @Override
    protected boolean isQcBuildStillRelevant(HotStuffCoreState state, HotStuffBlock votedBlock) {
        if (!(state instanceof SegmentChainState) || !(votedBlock instanceof OLGRBFTBlock)) {
            return super.isQcBuildStillRelevant(state, votedBlock);
        }
        OLGRBFTBlock block = (OLGRBFTBlock) votedBlock;
        if (block.getBlockKind() == OLGRBlockKind.TS_QUOTA_DUMMY) {
            TsQuotaDummyState quotaState = tsQuotaDummyStates.get(block.getYear());
            return quotaState != null
                    && Objects.equals(quotaState.inFlightBlockId, block.getId())
                    && !state.quorumCertificates.containsKey(block.getId());
        }
        if (block.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                || block.getBlockKind() == OLGRBlockKind.JOIN_DUMMY) {
            OLGRDynamicMembershipManager.EventSnapshot event = MEMBERSHIP.currentEvent();
            return event != null
                    && event.eventId() == block.getLifecycleEventId()
                    && !state.quorumCertificates.containsKey(block.getId());
        }
        SegmentRoundState yearState = segmentRound(block.getYear(), block.getSegmentId());
        return Objects.equals(yearState.proposalBlockId, block.getId()) && !yearState.qcBuilt;
    }

    @Override
    protected boolean shouldFinalizeCommitBeforeExecution(HotStuffCoreState state, HotStuffBlock committedBlock) {
        if (state instanceof SegmentChainState && committedBlock instanceof OLGRBFTBlock) {
            // OLGR 与当前 NonBlock ISS 一样：Three-Chain 一旦证明 logical commit，就立即登记 finality；
            // Tcommit(n) 仍在后台运行，但绝不能成为 Year QC 屏障或下一 Year 的前置条件。
            return true;
        }
        return super.shouldFinalizeCommitBeforeExecution(state, committedBlock);
    }

    @Override
    protected void onQuorumCertificateBuilt(
            HotStuffCoreState state,
            HotStuffBlock votedBlock,
            QuorumCertificate qc
    ) {
        if (!(state instanceof SegmentChainState) || !(votedBlock instanceof OLGRBFTBlock)) {
            super.onQuorumCertificateBuilt(state, votedBlock, qc);
            return;
        }
        SegmentChainState chainState = (SegmentChainState) state;
        OLGRBFTBlock olgrBlock = (OLGRBFTBlock) votedBlock;
        // Join/drain lifecycle blocks have valid QCs but never represent user throughput capacity.
        if (olgrBlock.getBlockKind() == OLGRBlockKind.REAL
                && olgrBlock.getTransactionCount() == MAX_TRANSACTIONS_PER_BLOCK) {
            ExperimentCLoadController.recordFullBlockQc(olgrBlock.getId(), getCurrentTime());
        }
        chainState.currentView = Math.max(chainState.currentView, olgrBlock.getSegmentChainHeight() + 1L);
        pruneCompletedChainIndexes(chainState, olgrBlock.getSegmentChainHeight());

        if (olgrBlock.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                || olgrBlock.getBlockKind() == OLGRBlockKind.JOIN_DUMMY
                || olgrBlock.getBlockKind() == OLGRBlockKind.DRAIN_DUMMY) {
            Long broadcastStart = lifecycleDummyBroadcastStartTimes.remove(olgrBlock.getId());
            if (broadcastStart != null) {
                ConsensusTimeBreakdownCollector.recordDummyConsensusSpan(
                        consensusTimeBreakdownProtocolLabel(),
                        this.getNodeID(),
                        broadcastStart,
                        getCurrentTime()
                );
            }
        }

        if (olgrBlock.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                || olgrBlock.getBlockKind() == OLGRBlockKind.JOIN_DUMMY) {
            onJoinLifecycleQcBuilt(olgrBlock);
            return;
        }

        if (olgrBlock.getBlockKind() == OLGRBlockKind.TS_QUOTA_DUMMY) {
            onTsQuotaDummyQcBuilt(olgrBlock);
            return;
        }
        SegmentRoundState yearState = segmentRound(olgrBlock.getYear(), olgrBlock.getSegmentId());
        yearState.qcBuilt = true;

        startTsQuotaDummyChainIfNeeded(olgrBlock);

        if (olgrBlock.getBlockKind() == OLGRBlockKind.DRAIN_DUMMY) {
            OLGRMembershipView layout = MEMBERSHIP.layout(olgrBlock.getYear());
            if (layout != null && layout.drainStage() == 3) {
                handleMembershipAction(MEMBERSHIP.completeDrainD3(
                        olgrBlock.getLifecycleEventId(),
                        olgrBlock.getSegmentId(),
                        getCurrentTime()
                ));
                flushMembershipDiagnostics();
            }
        }

        // 本 owner 先登记自己的 QC，再通过真实网络向其它 owner 通告。每个 owner 都独立收齐 P 个 QC，
        // 因而没有 node1 中央调度；同时任何 owner 都无法在本地屏障不完整时提前进入下一 Year。
        registerYearQc(olgrBlock.getYear(), olgrBlock.getSegmentId(), qc);
        broadcastYearQc(olgrBlock, qc);
    }

    private void onJoinLifecycleQcBuilt(OLGRBFTBlock block) {
        JoinBootstrapState bootstrap = joinBootstrapState;
        if (bootstrap == null
                || bootstrap.eventId != block.getLifecycleEventId()
                || bootstrap.segmentId != block.getSegmentId()) {
            return;
        }
        MEMBERSHIP.recordLifecyclePhase(
                bootstrap.eventId,
                getCurrentTime(),
                "LIFECYCLE_QC_BUILT",
                block.getBlockKind() + "_BLOCK_" + block.getId()
        );
        flushMembershipDiagnostics();
        if (block.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS) {
            scheduleJoinLifecycleBuild(OLGRBlockKind.JOIN_DUMMY);
            return;
        }
        bootstrap.completedDummyCount++;
        if (bootstrap.completedDummyCount < 3) {
            scheduleJoinLifecycleBuild(OLGRBlockKind.JOIN_DUMMY);
            return;
        }
        OLGRDynamicMembershipManager.MembershipAction action = MEMBERSHIP.completeFreshJoin(
                bootstrap.eventId,
                bootstrap.segmentId,
                getCurrentTime()
        );
        joinBootstrapState = null;
        handleMembershipAction(action);
        flushMembershipDiagnostics();
    }

    @Override
    protected void onCommittedBlockFinalized(
            HotStuffCoreState state,
            HotStuffBlock committedBlock,
            HotStuffBlock proposalBlock,
            long consensusTime
    ) {
        if (!(state instanceof SegmentChainState)
                || !(committedBlock instanceof OLGRBFTBlock)
                || !(proposalBlock instanceof OLGRBFTBlock)) {
            super.onCommittedBlockFinalized(state, committedBlock, proposalBlock, consensusTime);
            return;
        }
        OLGRBFTBlock olgrCommittedBlock = (OLGRBFTBlock) committedBlock;
        if (!retainHistoricalConsensusDiagnostics()) {
            return;
        }
        registerConsensusBlock(olgrCommittedBlock);
        // OLGR 不等待交易即可持续产生零交易真实块，3 分钟内可能出现十万级提交。
        // NodeConsensus 只是旧版逐节点诊断输出，不参与协议、Year 屏障或两张主图；只保留 P 个 owner
        // 的 finality 样本即可观察并行主节点，同时避免保存 N*Blocks 份完全重复的 Map entry。
        OLGRMembershipView committedLayout = olgrCommittedBlock.getYear() < 0
                ? null
                : MEMBERSHIP.layout(olgrCommittedBlock.getYear());
        if (committedLayout != null && committedLayout.segmentOwnedBy(this.nodeID) >= 0) {
            NodeConsensus.get(olgrCommittedBlock).putIfAbsent(this, consensusTime);
        }
        if (this.nodeID == 1) {
            BlockConsensus.put(olgrCommittedBlock, Math.toIntExact(consensusTime));
        }
    }

    @Override
    public void receiveBlock(Block received) {
        if (!(received instanceof OLGRBFTBlock)) {
            super.receiveBlock(received);
            return;
        }
        if (acceptedBlock.contains(received)) {
            return;
        }
        acceptedBlock.add(received);
        acceptBlock(received);
    }

    @Override
    protected void acceptBlock(Block accepted) {
        if (!(accepted instanceof OLGRBFTBlock)) {
            super.acceptBlock(accepted);
            return;
        }
        OLGRBFTBlock committedBlock = (OLGRBFTBlock) accepted;
        addToChain(committedBlock);
        commitTransactionsForBlock(committedBlock);
        printAddBlock(committedBlock);
        if (committedBlock.getSequenceNumber() <= 0) {
            return;
        }
        OLGRBFTBlock previous = committedLog.putIfAbsent(committedBlock.getSequenceNumber(), committedBlock);
        if (previous != null && previous.getId() != committedBlock.getId()) {
            throw new IllegalStateException(
                    "OLGR duplicate committed sequence with different blocks: sequence="
                            + committedBlock.getSequenceNumber()
                            + " firstBlock=" + previous.getId()
                            + " secondBlock=" + committedBlock.getId()
            );
        }
        advanceContiguousCommit();
    }

    private void advanceContiguousCommit() {
        while (true) {
            OLGRBFTBlock delivered = committedLog.remove(lastContiguousCommittedSequenceNumber + 1);
            if (delivered == null) {
                break;
            }
            assertCommitConsistency(delivered);
            lastContiguousCommittedSequenceNumber++;
            latestContiguousCommittedYear = Math.max(latestContiguousCommittedYear, delivered.getYear());
            // End.block 只用于通用输出；这里把它锚定到连续前缀，而不是某条较快 Segment 的乱序提交点。
            addToChain(delivered);
            if (this.nodeID == 1) {
                recordContiguousCommitSummary(delivered);
                OLGRMembershipView deliveredLayout = MEMBERSHIP.layout(delivered.getYear());
                if (deliveredLayout != null
                        && delivered.getSequenceNumber()
                        == deliveredLayout.sequenceBase() + deliveredLayout.sequenceMembers().size()) {
                    // Only the final sequence-bearing member closes a Year. Join/drain blocks do
                    // not occupy these slots, so lifecycle traffic cannot create a false cycle.
                    ExperimentCLoadController.recordCompletedCycle(
                            "OLGR_YEAR_" + delivered.getYear(), getCurrentTime());
                }
            }
        }
        int earliestActiveYear = Math.max(0, latestContiguousCommittedYear - 2);
        proposedTxnOwnerByYear.keySet().removeIf(year -> year < earliestActiveYear);
        segmentRounds.entrySet().removeIf(entry -> entry.getValue().year < earliestActiveYear);
        yearBarriers.keySet().removeIf(year -> year < earliestActiveYear);
        yearLaunchStates.keySet().removeIf(year -> year < earliestActiveYear);
        recordSequenceGapIfNeeded();
    }

    private void recordSequenceGapIfNeeded() {
        if (this.nodeID != 1 || OLGR_SEQUENCE_GAP_SUMMARY_FILE == null) {
            return;
        }
        if (committedLog.isEmpty()) {
            if (lastReportedGapSequence > 0) {
                OLGR_SEQUENCE_GAP_SUMMARY_FILE.println(new StringBuilder()
                        .append(getCurrentTime()).append(',')
                        .append(MEMBERSHIP.membershipVersion()).append(',')
                        .append(latestContiguousCommittedYear).append(',')
                        .append(lastContiguousCommittedSequenceNumber).append(',')
                        .append("").append(',')
                        .append(0).append(',')
                        .append(-1).append(',')
                        .append("").append(',')
                        .append("GAP_CLEARED"));
                lastReportedGapSequence = -1;
                lastReportedGapBufferedCount = -1;
            }
            return;
        }
        int blockingSequence = lastContiguousCommittedSequenceNumber + 1;
        int smallestBuffered = Collections.min(committedLog.keySet());
        if (smallestBuffered <= blockingSequence
                || (blockingSequence == lastReportedGapSequence
                && committedLog.size() == lastReportedGapBufferedCount)) {
            return;
        }
        OLGRDynamicMembershipManager.SequenceSlot slot = MEMBERSHIP.sequenceSlot(blockingSequence);
        int blockingYear = slot == null ? -1 : slot.year();
        int blockingSegment = slot == null ? -1 : slot.segmentId();
        OLGRMembershipView view = blockingYear < 0 ? null : MEMBERSHIP.layout(blockingYear);
        String kind = view != null && view.isDrainingMember(blockingSegment)
                ? OLGRBlockKind.DRAIN_DUMMY.name()
                : "UNKNOWN";
        OLGR_SEQUENCE_GAP_SUMMARY_FILE.println(new StringBuilder()
                .append(getCurrentTime()).append(',')
                .append(MEMBERSHIP.membershipVersion()).append(',')
                .append(blockingYear).append(',')
                .append(lastContiguousCommittedSequenceNumber).append(',')
                .append(smallestBuffered).append(',')
                .append(committedLog.size()).append(',')
                .append(blockingSegment).append(',')
                .append(kind).append(',')
                .append("WAITING_FOR_THREE_CHAIN"));
        lastReportedGapSequence = blockingSequence;
        lastReportedGapBufferedCount = committedLog.size();
    }

    private void assertCommitConsistency(OLGRBFTBlock committedBlock) {
        // 所有正常节点按同一全局 sequence 提交；节点 1 观察到完整提交流，因此由它集中执行
        // “sequence 冲突/交易重复”fail-fast 检查即可覆盖全局错误。其它 99 个副本不再各复制一份
        // 十万级诊断 Map；这只压缩监测状态，不改变每个节点的 committedTxnSet 和协议处理。
        if (this.nodeID != 1) {
            return;
        }
        Integer previousBlockId = committedSequenceToBlockId.putIfAbsent(
                committedBlock.getSequenceNumber(),
                committedBlock.getId()
        );
        if (previousBlockId != null && previousBlockId != committedBlock.getId()) {
            throw new IllegalStateException("OLGR sequence committed twice: sequence=" + committedBlock.getSequenceNumber());
        }
        for (Transaction transaction : committedBlock.getTransactions()) {
            Integer previousSequence = committedTxnIdToSequence.putIfAbsent(
                    transaction.getId(),
                    committedBlock.getSequenceNumber()
            );
            if (previousSequence != null && previousSequence != committedBlock.getSequenceNumber()) {
                throw new IllegalStateException(
                        "OLGR transaction committed in multiple sequences: transaction=" + transaction.getId()
                                + " firstSequence=" + previousSequence
                                + " secondSequence=" + committedBlock.getSequenceNumber()
                );
            }
        }
    }

    private void recordContiguousCommitSummary(OLGRBFTBlock committedBlock) {
        if (!ENABLE_HOTSTUFF_LOG || !printedCommitSequences.add(committedBlock.getSequenceNumber())) {
            return;
        }
        long commitTime = getCurrentTime();
        // CSV 仍逐块完整记录；控制台只打印启动样本和每 1000 个 sequence 的进度点，
        // 避免高速空块阶段的十万行终端 I/O 扭曲实验墙钟时间。
        if (committedBlock.getSequenceNumber() <= 20
                || committedBlock.getSequenceNumber() % 1000 == 0) {
            System.out.println(new StringBuilder("OLGR-BFT Commit SN:")
                    .append(committedBlock.getSequenceNumber())
                    .append(" Time:").append(commitTime)
                    .append(" TxnCount:").append(committedBlock.getTransactionCount())
                    .append(" Year:").append(committedBlock.getYear())
                    .append(" Segment:").append(committedBlock.getSegmentId())
                    .append(" Block:").append(committedBlock.getId()));
        }
        if (HOTSTUFF_COMMIT_SUMMARY_FILE != null) {
            int timeSensitiveTxnCount = countTimeSensitiveTransactions(committedBlock);
            HOTSTUFF_COMMIT_SUMMARY_FILE.println(new StringBuilder()
                    .append(committedBlock.getSequenceNumber()).append(',')
                    .append(commitTime).append(',')
                    .append(committedBlock.getTransactionCount()).append(',')
                    .append(committedBlock.getYear()).append(',')
                    .append(committedBlock.getSegmentId()).append(',')
                    .append(segmentType(committedBlock.getSegmentId())).append(',')
                    .append(committedBlock.getBucketId()).append(',')
                    .append(timeSensitiveTxnCount).append(',')
                    .append(committedBlock.getTransactionCount() - timeSensitiveTxnCount).append(',')
                    .append(OLGR_MODE).append(',')
                    .append(committedBlock.getMembershipVersion()).append(',')
                    .append(committedBlock.getSegmentChainHeight()).append(',')
                    .append(committedBlock.getBlockKind()).append(',')
                    .append(committedBlock.getLifecycleEventId()).append(',')
                    .append(MEMBERSHIP.layout(committedBlock.getYear()).realMemberCount()).append(',')
                    .append(MEMBERSHIP.layout(committedBlock.getYear()).barrierMemberCount()));
        }
    }

    private void registerYearQc(int year, int segmentId, QuorumCertificate qc) {
        if (!isValidYearQc(year, segmentId, qc)) {
            return;
        }
        YearBarrierState barrierState = yearBarriers.computeIfAbsent(year, YearBarrierState::new);
        QuorumCertificate existing = barrierState.qcsBySegment.putIfAbsent(segmentId, qc);
        if (existing != null
                && existing.getCertifiedBlock().getId() != qc.getCertifiedBlock().getId()) {
            throw new IllegalStateException(
                    "OLGR conflicting QCs for Year/Segment: year=" + year
                            + " segment=" + segmentId
                            + " firstBlock=" + existing.getCertifiedBlock().getId()
                            + " secondBlock=" + qc.getCertifiedBlock().getId()
            );
        }
        SegmentChainState announcedChain = segmentChain(segmentId);
        registerKnownBlock(announcedChain, (OLGRBFTBlock) qc.getCertifiedBlock());
        announcedChain.quorumCertificates.putIfAbsent(qc.getCertifiedBlock().getId(), qc);
        adoptQC(announcedChain, qc);
        maybeScheduleNextYear(barrierState);
    }

    private boolean isValidYearQc(int year, int segmentId, QuorumCertificate qc) {
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        if (layout == null || year < 0 || !layout.isBarrierMember(segmentId) || qc == null) {
            return false;
        }
        if (!(qc.getCertifiedBlock() instanceof OLGRBFTBlock) || qc.getVoterIds().size() < quorumSize()) {
            return false;
        }
        OLGRBFTBlock block = (OLGRBFTBlock) qc.getCertifiedBlock();
        return block.getYear() == year
                && block.getSegmentId() == segmentId
                && block.getMembershipVersion() == layout.membershipVersion()
                && block.getSequenceNumber() == layout.sequenceNumber(segmentId)
                && block.getProposer().getNodeID() == layout.ownerNodeId(segmentId)
                && qc.getView() == block.getView()
                && validateChainStructure(block);
    }

    private void maybeScheduleNextYear(YearBarrierState barrierState) {
        OLGRMembershipView layout = MEMBERSHIP.layout(barrierState.year);
        if (layout == null || layout.segmentOwnedBy(this.nodeID) < 0 || barrierState.nextYearLaunchScheduled) {
            return;
        }
        for (Integer segmentId : layout.barrierMembers()) {
            if (!barrierState.qcsBySegment.containsKey(segmentId)) {
                return;
            }
        }
        barrierState.nextYearLaunchScheduled = true;
        int reportingSegmentId = layout.segmentOwnedBy(this.nodeID);
        OLGRDynamicMembershipManager.MembershipAction action = MEMBERSHIP.recordBarrierComplete(
                barrierState.year,
                reportingSegmentId,
                getCurrentTime()
        );
        handleMembershipAction(action);
        flushMembershipDiagnostics();
        // 屏障一旦完整，早于当前 Year 两轮的 QC 集合不再参与任何启动判断；及时释放 Map 节点，
        // 避免“不等待交易”的高速空块实验在 3 分钟内积累数十万份历史 YearBarrierState。
        yearBarriers.keySet().removeIf(year -> year < barrierState.year - 2);
        if (action.type() == OLGRDynamicMembershipManager.ActionType.START_FRESH_JOIN
                || action.type() == OLGRDynamicMembershipManager.ActionType.START_NEXT_YEAR_FOR_ALL
                || MEMBERSHIP.blocksAdvanceAfter(barrierState.year)) {
            return;
        }
        long scheduledTime = getCurrentTime();
        putTaskAbsoluteTime(new OLGRBFTStartYearTask(this, barrierState.year + 1, scheduledTime), scheduledTime);
    }

    private boolean isYearBarrierComplete(int year) {
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        YearBarrierState barrierState = yearBarriers.get(year);
        if (layout == null || barrierState == null) {
            return false;
        }
        for (Integer segmentId : layout.barrierMembers()) {
            if (!barrierState.qcsBySegment.containsKey(segmentId)) {
                return false;
            }
        }
        return true;
    }

    private void broadcastProposal(OLGRBFTBlock proposalBlock) {
        List<End> peers = new ArrayList<>(getPeers());
        Collections.sort(peers);
        for (End peer : peers) {
            if (peer.getNodeID() == this.getNodeID()) {
                continue;
            }
            OLGRBFTEnd olgrPeer = (OLGRBFTEnd) peer;
            RouteSelection routeSelection = selectConsensusRoute(olgrPeer.getNodeID());
            OLGRBFTProposalTask task = new OLGRBFTProposalTask(
                    this,
                    olgrPeer,
                    proposalPayloadSize(proposalBlock),
                    proposalBlock,
                    proposalBlock.getTime(),
                    proposalBlock.getView(),
                    proposalBlock.getSegmentId(),
                    proposalBlock.getSequenceNumber(),
                    routeSelection.peerSP,
                    routeSelection.allocatedSPLabel
            );
            dispatchConsensusTask(task, routeSelection);
        }
    }

    private void sendVoteToOwner(OLGRBFTBlock proposalBlock) {
        int ownerId = proposalBlock.getProposer().getNodeID();
        if (ownerId == this.nodeID) {
            OLGRBFTVoteTask selfVote = new OLGRBFTVoteTask(
                    this,
                    this,
                    DATA_SIZE_C,
                    proposalBlock,
                    proposalBlock.getTime(),
                    proposalBlock.getView(),
                    proposalBlock.getSegmentId(),
                    proposalBlock.getSequenceNumber(),
                    null,
                    null
            );
            handleVote(selfVote);
            return;
        }
        OLGRBFTEnd owner = (OLGRBFTEnd) NODE_MAP.get(ownerId);
        RouteSelection routeSelection = selectConsensusRoute(ownerId);
        OLGRBFTVoteTask task = new OLGRBFTVoteTask(
                this,
                owner,
                DATA_SIZE_C,
                proposalBlock,
                proposalBlock.getTime(),
                proposalBlock.getView(),
                proposalBlock.getSegmentId(),
                proposalBlock.getSequenceNumber(),
                routeSelection.peerSP,
                routeSelection.allocatedSPLabel
        );
        dispatchConsensusTask(task, routeSelection);
    }

    private void broadcastYearQc(OLGRBFTBlock certifiedBlock, QuorumCertificate qc) {
        OLGRMembershipView layout = MEMBERSHIP.layout(certifiedBlock.getYear());
        if (layout == null) {
            return;
        }
        for (int ownerId : layout.ownerNodeIds()) {
            if (ownerId == this.nodeID) {
                continue;
            }
            OLGRBFTEnd owner = (OLGRBFTEnd) NODE_MAP.get(ownerId);
            if (owner == null) {
                continue;
            }
            RouteSelection routeSelection = selectConsensusRoute(ownerId);
            OLGRBFTYearQcAnnouncementTask task = new OLGRBFTYearQcAnnouncementTask(
                    this,
                    owner,
                    DATA_SIZE_C,
                    getCurrentTime(),
                    certifiedBlock.getYear(),
                    certifiedBlock.getSegmentId(),
                    qc,
                    routeSelection.peerSP,
                    routeSelection.allocatedSPLabel
            );
            dispatchConsensusTask(task, routeSelection);
        }
    }

    private boolean validateProposal(OLGRBFTBlock proposalBlock) {
        if (proposalBlock == null
                || proposalBlock.isTailDummy()
                || proposalBlock.getYear() < 0
                || proposalBlock.getSegmentId() < 0
                || proposalBlock.getView() != proposalBlock.getSegmentChainHeight()) {
            return false;
        }
        if (proposalBlock.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                || proposalBlock.getBlockKind() == OLGRBlockKind.JOIN_DUMMY) {
            return validateJoinLifecycleProposal(proposalBlock);
        }
        OLGRMembershipView layout = MEMBERSHIP.layout(proposalBlock.getYear());
        if (layout == null
                || !layout.isBarrierMember(proposalBlock.getSegmentId())
                || proposalBlock.getMembershipVersion() != layout.membershipVersion()
                || proposalBlock.getProposer().getNodeID() != layout.ownerNodeId(proposalBlock.getSegmentId())
                || !validateChainStructure(proposalBlock)) {
            return false;
        }
        if (proposalBlock.getBlockKind() == OLGRBlockKind.TS_QUOTA_DUMMY) {
            return OLGR_MODE == TSNBlock.node.node.protocol.OLGRBFTMode.TS
                    && proposalBlock.getYear() >= 3
                    && proposalBlock.getSegmentId() == 0
                    && layout.isRealMember(0)
                    && proposalBlock.getSequenceNumber() == -1
                    && proposalBlock.getBucketId() == -1
                    && proposalBlock.getTransactions().isEmpty()
                    && proposalBlock.getLifecycleEventId() == -1L;
        }
        if (proposalBlock.getSequenceNumber() != layout.sequenceNumber(proposalBlock.getSegmentId())) {
            return false;
        }
        if (proposalBlock.getBlockKind() == OLGRBlockKind.DRAIN_DUMMY) {
            return layout.isDrainingMember(proposalBlock.getSegmentId())
                    && proposalBlock.getBucketId() == -1
                    && proposalBlock.getTransactions().isEmpty()
                    && proposalBlock.getLifecycleEventId() > 0L;
        }
        if (!layout.isRealMember(proposalBlock.getSegmentId())
                || proposalBlock.getBucketId() != layout.primaryAssignedBucket(proposalBlock.getSegmentId())) {
            return false;
        }
        if (proposalBlock.getBlockKind() == OLGRBlockKind.TIMEOUT_PLACEHOLDER) {
            return proposalBlock.getTransactions().isEmpty();
        }
        if (proposalBlock.getBlockKind() != OLGRBlockKind.REAL) {
            return false;
        }
        // Y0-Y2 是建立跨 Year Three-Chain 的 bootstrap，允许零交易真实块；正式策略从 Y3 开始，
        // BEST_EFFORT / BEST_EFFORT_WAIT 下的普通真实块必须至少携带一笔 owned-bucket 交易。
        if (proposalBlock.getYear() >= 3
                && isBestEffortLikeMode()
                && proposalBlock.getTransactions().isEmpty()) {
            return false;
        }
        Map<Integer, Integer> yearOwners = proposedTxnOwnerByYear.computeIfAbsent(
                proposalBlock.getYear(),
                ignored -> new HashMap<>()
        );
        for (Transaction transaction : proposalBlock.getTransactions()) {
            if (!belongsToOwnedBucket(proposalBlock.getYear(), proposalBlock.getSegmentId(), transaction)
                    || committedTxnSet.contains(transaction)
                    || BlockchainTransactionPool.contains(transaction)) {
                return false;
            }
            Integer existingOwner = yearOwners.get(transaction.getId());
            if (existingOwner != null && existingOwner != proposalBlock.getId()) {
                return false;
            }
            Set<Integer> globalOwners = globalTransactionLockOwnerIds.get(transaction.getId());
            if (globalOwners != null && !globalOwners.isEmpty() && !globalOwners.contains(proposalBlock.getId())) {
                return false;
            }
        }
        return true;
    }

    private boolean validateJoinLifecycleProposal(OLGRBFTBlock block) {
        OLGRDynamicMembershipManager.EventSnapshot event = MEMBERSHIP.currentEvent();
        if (event == null
                || event.type() != OLGRDynamicMembershipManager.LockState.JOINING
                || !event.freshJoin()
                || event.eventId() != block.getLifecycleEventId()
                || event.triggerYear() != block.getYear()
                || event.changedSegmentId() != block.getSegmentId()
                || event.ownerNodeId() != block.getProposer().getNodeID()
                || block.getMembershipVersion() != MEMBERSHIP.membershipVersion()
                || block.getSequenceNumber() != -1
                || block.getBucketId() != -1
                || !block.getTransactions().isEmpty()) {
            return false;
        }
        if (block.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS) {
            return block.getParent() == null
                    && block.getJustifyQC() == null
                    && block.getSegmentChainHeight() == 1L;
        }
        return validateChainStructure(block)
                && block.getParent().getYear() == block.getYear()
                && block.getParent().getLifecycleEventId() == block.getLifecycleEventId();
    }

    private boolean validateChainStructure(OLGRBFTBlock block) {
        QuorumCertificate justifyQC = block.getJustifyQC();
        OLGRBFTBlock parent = block.getParent();
        if (block.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS) {
            return parent == null && justifyQC == null && block.getSegmentChainHeight() == 1L;
        }
        if (parent == null || justifyQC == null || justifyQC.getCertifiedBlock() == null) {
            return false;
        }
        if (justifyQC.getCertifiedBlock().getId() != parent.getId()) {
            return false;
        }
        if (parent.getSegmentChainHeight() + 1L != block.getSegmentChainHeight()) {
            return false;
        }
        if (block.getBlockKind() == OLGRBlockKind.JOIN_DUMMY) {
            return parent.getSegmentId() == block.getSegmentId()
                    && parent.getYear() == block.getYear();
        }
        if (block.getBlockKind() == OLGRBlockKind.TS_QUOTA_DUMMY) {
            return parent.getSegmentId() == 0
                    && parent.getYear() == block.getYear()
                    && (parent.getBlockKind() == OLGRBlockKind.REAL
                    || parent.getBlockKind() == OLGRBlockKind.TS_QUOTA_DUMMY);
        }
        if (block.getYear() == 0) {
            return parent.getSequenceNumber() < 0 && parent.getSegmentId() < 0;
        }
        if (parent.getSegmentId() != block.getSegmentId() || parent.getYear() >= block.getYear()) {
            return false;
        }
        OLGRMembershipView previousLayout = MEMBERSHIP.layout(block.getYear() - 1);
        return previousLayout == null
                || !previousLayout.isBarrierMember(block.getSegmentId())
                || parent.getYear() == block.getYear() - 1;
    }

    private boolean isProposalStillRelevant(OLGRBFTBlock block) {
        if (block.getBlockKind() == OLGRBlockKind.SEGMENT_GENESIS
                || block.getBlockKind() == OLGRBlockKind.JOIN_DUMMY) {
            OLGRDynamicMembershipManager.EventSnapshot event = MEMBERSHIP.currentEvent();
            return event != null && event.eventId() == block.getLifecycleEventId();
        }
        if (block.getBlockKind() == OLGRBlockKind.TS_QUOTA_DUMMY) {
            TsQuotaDummyState quotaState = tsQuotaDummyStates.get(block.getYear());
            // Replicas do not own the state machine; structural validation above is their safety gate.
            return quotaState == null || Objects.equals(quotaState.inFlightBlockId, block.getId());
        }
        SegmentRoundState yearState = segmentRound(block.getYear(), block.getSegmentId());
        return yearState.proposalBlockId == null || yearState.proposalBlockId == block.getId();
    }

    private void registerProposalOwnership(OLGRBFTBlock block) {
        if (block == null || block.isDummy() || block.getTransactions().isEmpty()) {
            return;
        }
        Map<Integer, Integer> yearOwners = proposedTxnOwnerByYear.computeIfAbsent(
                block.getYear(),
                ignored -> new HashMap<>()
        );
        for (Transaction transaction : block.getTransactions()) {
            Integer existingOwner = yearOwners.putIfAbsent(transaction.getId(), block.getId());
            if (existingOwner != null && existingOwner != block.getId()) {
                throw new IllegalStateException(
                        "OLGR transaction proposed by multiple blocks in the same Year: year=" + block.getYear()
                                + " transaction=" + transaction.getId()
                );
            }
        }
    }

    private Set<Transaction> selectTransactionsForYear(int year, int segmentId) {
        List<Transaction> candidates = packableTransactionsSnapshot(
                transaction -> belongsToOwnedBucket(year, segmentId, transaction)
                        && !isTransactionProposedInYear(year, transaction)
        );
        LinkedHashSet<Transaction> selected = new LinkedHashSet<>();
        candidates.sort(Transaction::compareTo);
        for (Transaction transaction : candidates) {
            if (selected.size() >= TSNBlock.settings.SimulationConfiguration.MAX_TRANSACTIONS_PER_BLOCK) {
                break;
            }
            selected.add(transaction);
        }
        return selected;
    }

    private boolean isTransactionProposedInYear(int year, Transaction transaction) {
        Map<Integer, Integer> owners = proposedTxnOwnerByYear.get(year);
        return transaction != null && owners != null && owners.containsKey(transaction.getId());
    }

    private boolean belongsToOwnedBucket(int year, int segmentId, Transaction transaction) {
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        return transaction != null
                && layout != null
                && layout.belongsToSegment(segmentId, transaction.getId(), transaction.isTimeSensitive());
    }

    private int primaryAssignedBucket(int year, int segmentId) {
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        return layout == null ? -1 : layout.primaryAssignedBucket(segmentId);
    }

    private OLGRBFTBlock expectedParent(SegmentChainState chainState, int year) {
        if (chainState.highQC == null || !(chainState.highQC.getCertifiedBlock() instanceof OLGRBFTBlock)) {
            return null;
        }
        OLGRBFTBlock parent = (OLGRBFTBlock) chainState.highQC.getCertifiedBlock();
        if (year == 0) {
            return parent.getSequenceNumber() < 0 ? parent : null;
        }
        if (parent.getSegmentId() != chainState.segmentId || parent.getYear() >= year) {
            return null;
        }
        OLGRMembershipView previousLayout = MEMBERSHIP.layout(year - 1);
        if (previousLayout != null
                && previousLayout.isBarrierMember(chainState.segmentId)
                && parent.getYear() != year - 1) {
            return null;
        }
        return parent;
    }

    private void pruneCompletedChainIndexes(SegmentChainState chainState, long newestCertifiedHeight) {
        long pruneBeforeHeight = newestCertifiedHeight - 4;
        if (pruneBeforeHeight < 0) {
            return;
        }
        List<Long> obsoleteHeights = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : chainState.blockIdsByHeight.entrySet()) {
            if (entry.getKey() > pruneBeforeHeight) {
                continue;
            }
            int blockId = entry.getValue();
            chainState.knownBlocks.remove(blockId);
            chainState.voteCollectors.remove(blockId);
            chainState.quorumCertificates.remove(blockId);
            chainState.qcBuildScheduledBlockIds.remove(blockId);
            obsoleteHeights.add(entry.getKey());
        }
        for (Long obsoleteHeight : obsoleteHeights) {
            chainState.blockIdsByHeight.remove(obsoleteHeight);
            chainState.proposedViews.remove(obsoleteHeight);
            chainState.certifiedViews.remove(obsoleteHeight);
        }
    }

    private SegmentChainState segmentChain(int segmentId) {
        SegmentChainState existing = segmentChains.get(segmentId);
        if (existing != null) {
            return existing;
        }
        OLGRDynamicMembershipManager.EventSnapshot event = MEMBERSHIP.currentEvent();
        if (event != null
                && event.type() == OLGRDynamicMembershipManager.LockState.JOINING
                && event.freshJoin()
                && event.changedSegmentId() == segmentId) {
            SegmentChainState fresh = new SegmentChainState(segmentId, event.ownerNodeId());
            fresh.currentView = 1L;
            segmentChains.put(segmentId, fresh);
            return fresh;
        }
        OLGRBFTBlock genesis = sharedGenesis();
        SegmentChainState created = new SegmentChainState(segmentId, ownerLeaderId(segmentId));
        QuorumCertificate genesisQC = new QuorumCertificate(
                genesis,
                0L,
                Collections.singleton(created.ownerLeaderId)
        );
        created.highQC = genesisQC;
        created.lockedQC = genesisQC;
        created.currentView = 1L;
        created.quorumCertificates.put(genesis.getId(), genesisQC);
        registerKnownBlock(created, genesis);
        segmentChains.put(segmentId, created);
        return created;
    }

    private SegmentRoundState segmentRound(int year, int segmentId) {
        return segmentRounds.computeIfAbsent(
                year + ":" + segmentId,
                ignored -> {
                    OLGRMembershipView layout = MEMBERSHIP.layout(year);
                    // 正常 REAL/placeholder 同时属于 barrier 与 sequence；退出 Segment 的
                    // DRAIN_DUMMY 只属于 barrier，sequenceNumber 固定为 -1，但仍需要独立 round
                    // 保存 proposal/QC 状态并参加 D1-D3 缩容屏障。
                    if (layout == null || !layout.isBarrierMember(segmentId)) {
                        throw new IllegalStateException(
                                "OLGR round requested outside barrier layout: year=" + year
                                        + " segment=" + segmentId
                        );
                    }
                    return new SegmentRoundState(year, segmentId, layout.sequenceNumber(segmentId));
                }
        );
    }

    private OLGRBFTBlock sharedGenesis() {
        if (sharedGenesisBlock == null) {
            sharedGenesisBlock = (OLGRBFTBlock) this.consensusAlgo.genesisBlock();
            registerConsensusBlock(sharedGenesisBlock);
        }
        return sharedGenesisBlock;
    }

    private int sequenceNumber(int year, int segmentId) {
        OLGRMembershipView layout = MEMBERSHIP.layout(year);
        return layout == null ? -1 : layout.sequenceNumber(segmentId);
    }

    private boolean isOwnerLeader() {
        return MEMBERSHIP.isCurrentOwnerNode(this.nodeID);
    }

    private int localOwnerSegmentId() {
        return MEMBERSHIP.currentSegmentForOwner(this.nodeID);
    }

    private int ownerLeaderId(int segmentId) {
        return MEMBERSHIP.ownerForSegment(segmentId);
    }

    private String segmentType(int segmentId) {
        return OLGR_MODE == TSNBlock.node.node.protocol.OLGRBFTMode.TS && segmentId == 0
                ? "TS"
                : "NORMAL";
    }

    private int countTimeSensitiveTransactions(OLGRBFTBlock block) {
        int count = 0;
        for (Transaction transaction : block.getTransactions()) {
            if (transaction.isTimeSensitive()) {
                count++;
            }
        }
        return count;
    }

    private void logYearLaunch(
            OLGRBFTBlock block,
            YearLaunchState launchState,
            String proposalReason
    ) {
        if (OLGR_YEAR_LAUNCH_SUMMARY_FILE != null) {
            // 处理 Y2 proposal 时，Three-Chain 首次确认的是共享 Genesis；从 Y3 开始才是普通 Y-3。
            // CSV 使用字符串而不是强行写成 -1，避免把 Genesis 误解成一个真实 Year。
            String committedAncestorYear = block.getYear() < 2
                    ? ""
                    : block.getYear() == 2 ? "Genesis" : Integer.toString(block.getYear() - 3);
            int selectedTimeSensitiveTxnCount = countTimeSensitiveTransactions(block);
            OLGRMembershipView layout = MEMBERSHIP.layout(block.getYear());
            OLGR_YEAR_LAUNCH_SUMMARY_FILE.println(new StringBuilder()
                    .append(block.getYear()).append(',')
                    .append(getCurrentTime()).append(',')
                    .append(this.nodeID).append(',')
                    .append(block.getSegmentId()).append(',')
                    .append(block.getYear() == 0 ? 0 : layout.barrierMemberCount()).append(',')
                    .append(layout.barrierMemberCount()).append(',')
                    .append(committedAncestorYear).append(',')
                    .append(launchState.gateTxnCountAtOpen).append(',')
                    .append(launchState.gateTimeSensitiveTxnCountAtOpen).append(',')
                    .append(segmentRound(block.getYear(), block.getSegmentId()).currentPackableTxnCountAtProposal).append(',')
                    .append(block.getTransactionCount()).append(',')
                    .append(block.getBlockKind() == OLGRBlockKind.REAL
                            && block.getTransactionCount() == 0).append(',')
                    .append(block.isTimeoutPlaceholder()).append(',')
                    .append(launchState.gateReason).append(',')
                    .append(proposalReason).append(',')
                    .append(OLGR_MODE).append(',')
                    .append(segmentType(block.getSegmentId())).append(',')
                    .append(block.getBucketId()).append(',')
                    .append(selectedTimeSensitiveTxnCount).append(',')
                    .append(block.getTransactionCount() - selectedTimeSensitiveTxnCount).append(',')
                    .append(block.getMembershipVersion()).append(',')
                    .append(layout.realMemberCount()).append(',')
                    .append(layout.barrierMemberCount()).append(',')
                    .append(layout.sequenceBase()).append(',')
                    .append(block.getBlockKind()).append(',')
                    .append(block.getLifecycleEventId()));
        }
    }

    /** 在 stop/abort 时输出简短状态，重点检查是否卡在缺失的 Year QC。 */
    public void dumpOlgrStateSummary(String reason) {
        int ownerSegment = localOwnerSegmentId();
        int highestCompleteBarrier = -1;
        int highestObservedBarrier = -1;
        int highestObservedQcCount = 0;
        for (YearBarrierState state : yearBarriers.values()) {
            highestObservedBarrier = Math.max(highestObservedBarrier, state.year);
            if (state.year == highestObservedBarrier) {
                highestObservedQcCount = state.qcsBySegment.size();
            }
            OLGRMembershipView layout = MEMBERSHIP.layout(state.year);
            if (layout != null && state.qcsBySegment.size() == layout.barrierMemberCount()) {
                highestCompleteBarrier = Math.max(highestCompleteBarrier, state.year);
            }
        }
        OLGRDynamicMembershipManager.CooldownSnapshot cooldown = MEMBERSHIP.currentCooldown();
        String line = "OLGR StateSummary Reason:" + reason
                + " Node:" + this.nodeID
                + " OwnerSegment:" + ownerSegment
                + " Chains:" + segmentChains.size()
                + " YearStates:" + segmentRounds.size()
                + " HighestObservedYear:" + highestObservedBarrier
                + " HighestObservedQcCount:" + highestObservedQcCount
                + " HighestCompleteBarrier:" + highestCompleteBarrier
                + " ContiguousCommitSN:" + lastContiguousCommittedSequenceNumber
                + " LocalTxnPoolTxnIds:" + TxnPool.size()
                + " LocalPackableTxnIds:" + countPackableTransactionsForBlock()
                + " LocalLockedTxnIds:" + lockedTxnPool.size()
                + " ProposalImportedTxnIds:" + countProposalImportedTransactions()
                + " LocalCommittedTxnIds:" + committedTxnSet.size()
                + " GlobalCommittedTxnIds:" + BlockchainTransactionPool.size()
                + " DynamicMembershipEnabled:" + MEMBERSHIP.dynamicMembershipEnabled()
                + " DefaultP:" + MEMBERSHIP.defaultP()
                + " CurrentP:" + MEMBERSHIP.currentP()
                + " BarrierMembers:" + MEMBERSHIP.currentBarrierMemberCount()
                + " MembershipVersion:" + MEMBERSHIP.membershipVersion()
                + " MembershipLock:" + MEMBERSHIP.lockState()
                + " CooldownOrigin:" + (cooldown == null ? "NONE" : cooldown.origin())
                + " CooldownBaselineYear:" + (cooldown == null ? -1 : cooldown.baselineYear())
                + " CooldownFirstProtectedYear:" + (cooldown == null ? -1 : cooldown.firstProtectedYear())
                + " CooldownReleaseYear:" + (cooldown == null ? -1 : cooldown.releaseYear())
                + " CooldownCompletedYears:" + (cooldown == null ? 0 : cooldown.completedYears())
                + " CooldownRemainingYears:" + (cooldown == null ? 0 : cooldown.remainingYears())
                + " JoinEvents:" + MEMBERSHIP.startedJoinEventCount()
                + "/" + MEMBERSHIP.completedJoinEventCount()
                + " ShrinkEvents:" + MEMBERSHIP.startedShrinkEventCount()
                + "/" + MEMBERSHIP.completedShrinkEventCount()
                + " ShrinkStreak:" + MEMBERSHIP.currentShrinkStreak()
                + "/" + OLGRDynamicMembershipManager.SCALE_DOWN_CONSECUTIVE_YEARS
                + " LastEvaluatedShrinkYear:" + MEMBERSHIP.lastEvaluatedShrinkYear()
                + " SuppressedMembershipTriggers:" + MEMBERSHIP.suppressedTriggerCount()
                + " TsQuotaDummyEnabled:" + (OLGR_MODE == TSNBlock.node.node.protocol.OLGRBFTMode.TS)
                + " TsQuotaDummyMaxCount:" + OLGR_TS_QUOTA_DUMMY_MAX_COUNT
                + " TsQuotaCompletionCount:" + tsQuotaCompletionCount
                + " TsQuotaDummyProposalCount:" + tsQuotaDummyProposalCount
                + " TsQuotaDummyQcCount:" + tsQuotaDummyQcCount
                + " TsQuotaGateOpenedBeforeMaxCount:" + tsQuotaGateOpenedBeforeMaxCount;
        System.out.println(line);
        if (DEBUGGER_TEXT_FILE != null) {
            DEBUGGER_TEXT_FILE.println(line);
            DEBUGGER_TEXT_FILE.flush();
        }
    }

    private static final class SegmentChainState extends HotStuffCoreState {
        private final int segmentId;
        private final int ownerLeaderId;
        private final Map<Long, Integer> blockIdsByHeight = new HashMap<>();

        private SegmentChainState(int segmentId, int ownerLeaderId) {
            this.segmentId = segmentId;
            this.ownerLeaderId = ownerLeaderId;
        }
    }

    private static final class JoinBootstrapState {
        private final long eventId;
        private final int year;
        private final int segmentId;
        private int completedDummyCount;
        private boolean buildScheduled;

        private JoinBootstrapState(long eventId, int year, int segmentId) {
            this.eventId = eventId;
            this.year = year;
            this.segmentId = segmentId;
        }
    }

    /**
     * Owner-local controller for one TS REAL block's same-Year private dummy chain. The state does
     * not represent a Year slot and must never be used by the global barrier or sequence logic.
     */
    private static final class TsQuotaDummyState {
        private final int year;
        private final int triggerRealBlockId;
        private final long quotaCompletionTime;
        private int lastCertifiedBlockId;
        private int certifiedDummyCount;
        private boolean buildScheduled;
        private Integer inFlightBlockId;
        private int inFlightDummyIndex;
        private boolean stopAfterInFlightQc;
        private boolean stopped;
        private long reservedView = -1L;
        private long nextYearGateOpenTime = -1L;
        private String stopReason = "";

        private TsQuotaDummyState(
                int year,
                int triggerRealBlockId,
                long quotaCompletionTime,
                int lastCertifiedBlockId
        ) {
            this.year = year;
            this.triggerRealBlockId = triggerRealBlockId;
            this.quotaCompletionTime = quotaCompletionTime;
            this.lastCertifiedBlockId = lastCertifiedBlockId;
        }
    }

    /** 单个 Year 内的 Segment round 状态；完成后可以独立回收，不影响跨 Year parent/QC 链。 */
    private static final class SegmentRoundState {
        private final int year;
        private final int segmentId;
        private final int sequenceNumber;
        private boolean buildScheduled;
        private Integer proposalBlockId;
        private boolean qcBuilt;
        private boolean waitingForTransaction;
        private boolean progressTimeoutScheduled;
        private long progressTimeoutAt = -1L;
        private boolean timedOut;
        private int currentPackableTxnCountAtProposal;
        private String proposalReason = "";

        private SegmentRoundState(int year, int segmentId, int sequenceNumber) {
            this.year = year;
            this.segmentId = segmentId;
            this.sequenceNumber = sequenceNumber;
        }
    }

    private static final class YearBarrierState {
        private final int year;
        private final Map<Integer, QuorumCertificate> qcsBySegment = new LinkedHashMap<>();
        private boolean nextYearLaunchScheduled;

        private YearBarrierState(int year) {
            this.year = year;
        }
    }

    /** 本 owner 的 Year gate 状态；不会跨 owner 共享或由 node1 集中修改。 */
    private static final class YearLaunchState {
        private final int year;
        private long waitStartTime = -1L;
        private long nextScheduledCheckTime = -1L;
        private boolean snapshotInitialized;
        private boolean gateOpened;
        private final Set<Integer> gateTxnIds = new HashSet<>();
        private final Set<Integer> gateTimeSensitiveTxnIds = new HashSet<>();
        private int gateTxnCountAtOpen;
        private int gateTimeSensitiveTxnCountAtOpen;
        private String gateReason = "";

        private YearLaunchState(int year) {
            this.year = year;
        }
    }

    private enum TransactionObservationSource {
        RAW_ARRIVAL,
        PROPOSAL_IMPORTED
    }
}
