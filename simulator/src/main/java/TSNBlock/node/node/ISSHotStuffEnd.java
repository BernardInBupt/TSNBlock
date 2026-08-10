package TSNBlock.node.node;

import TSNBlock.node.structure.HotStuffBlock;
import TSNBlock.node.structure.ISSHotStuffBlock;
import TSNBlock.node.structure.QuorumCertificate;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.node.protocol.BlockchainTransactionPool;
import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.ConsensusProcessingStage;
import TSNBlock.node.task.ConsensusProcessingSubject;
import TSNBlock.node.task.ISSHotStuffProposalTask;
import TSNBlock.node.task.ISSHotStuffSegmentTimeoutTask;
import TSNBlock.node.task.ISSHotStuffStartEpochTask;
import TSNBlock.node.task.ISSHotStuffStartSegmentTask;
import TSNBlock.node.task.ISSHotStuffVoteTask;
import TSNBlock.simulator.ConsensusTimeBreakdownCollector;
import TSNBlock.simulator.ExperimentCLoadController;
import TSNBlock.simulator.ISSProcessingRatioDiagnosisCollector;

import java.util.*;
import java.util.stream.Collectors;

import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;
import static TSNBlock.simulator.Main.HOTSTUFF_COMMIT_SUMMARY_FILE;
import static TSNBlock.simulator.Main.ISS_EPOCH_LAUNCH_SUMMARY_FILE;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * ISS + Chain HotStuff 的仿真实现。
 *
 * 相比最初“直接用全局 claim 锁兜底”的版本，这里把 ISS 防重复打包的主语义
 * 改成更接近论文的 rotating bucketization：
 * 1. 每笔交易先按 request identity(Transaction.id) 映射到唯一 bucket；
 * 2. 每个 epoch 中 bucket 只归一个 segment；
 * 3. segment 只从自己当前拥有的 bucket 中取交易；
 * 4. 同一 epoch 内一笔交易一旦被某个 block 提过，别的 segment 再提会被显式拒绝；
 * 5. 若某个 real slot 最终被 ⊥ 占位，交易不会在 proposal 阶段出桶，因此下一 epoch 轮转后仍可重试。
 *
 * 当前仿真器仍保留 End 层全局 claim 作为安全网，
 * 但对 ISSHotStuff 来说，防止跨 segment 重复提案的第一道防线已经变成 bucketization 本身。
 */
public class ISSHotStuffEnd extends HotStuffEnd {
    // ISS 长实验的状态心跳固定每 60 个仿真秒打印一次，便于在 OOM 前看到最后一段状态走势。
    private static final long ISS_STATE_SUMMARY_INTERVAL = 60L * 1000 * 1000;

    // 仿真器是单 JVM 事件驱动，所有 ISS segment 可以安全共享同一个 genesis 对象作为链根。
    private static ISSHotStuffBlock sharedGenesisBlock;

    // key 为 "epoch:segmentId"，每个 segment 都有独立的 HotStuff 状态机。
    private final Map<String, SegmentState> segments = new HashMap<>();
    // 本节点已经提交的全局日志，按 ISS sequence number 排序推进连续提交点。
    private final Map<Integer, ISSHotStuffBlock> committedLog = new HashMap<>();
    // ISS 的本地 epoch manager 状态：
    // 每个 owner leader 独立维护“下一轮是否已经开闸、是否正在等待 GST-10s / 交易阈值”等状态，
    // 不再依赖单点统一调度整轮 epoch。
    private final Map<Integer, EpochLaunchState> epochLaunchStates = new HashMap<>();
    // 控制 leader commit 日志每个 SN 只打印一次。
    private final Set<Integer> printedCommitSequences = new HashSet<>();

    /**
     * rotating bucketization 的本地 bucket 队列。
     * key 是 bucketId，value 用 transactionId 做幂等去重并保留稳定顺序。
     *
     * 注意：交易收到时入桶，proposal 时不出桶，只在真正 commit 后删除。
     * 这样如果某个真实 batch 最终没有进入日志，而是同 slot 被 ⊥ 占位，交易仍留在桶里等待下一 epoch 轮转后重试。
     */
    private final Map<Integer, LinkedHashMap<Integer, Transaction>> bucketQueues = new HashMap<>();

    /**
     * epoch 内 proposal ownership 记录。
     * epoch -> (transactionId -> ownerBlockId)
     *
     * 它和 End 层的全局 claim 作用不同：
     * - 全局 claim 是“全协议安全网”，防止 pending block 最终提交前被别处重复选中；
     * - 这里是 ISS 结构化规则本身：同一 epoch 内不同 segment 不允许重复提同一请求。
     */
    private final Map<Integer, Map<Integer, Integer>> proposedTxnOwnerByEpoch = new HashMap<>();

    // 连续交付后的 sequence -> blockId 台账，用于尽早暴露“同一 SN 最终落成两个不同 block”的异常。
    private final Map<Integer, Integer> committedSequenceToBlockId = new HashMap<>();
    // 连续交付后的 transactionId -> sequenceNumber 台账，用于尽早暴露“同一交易进入多个已提交 block”的异常。
    private final Map<Integer, Integer> committedTxnIdToSequenceNumber = new HashMap<>();
    /**
     * 本节点对本地 TxnPool transactionId 的到达来源台账。
     *
     * 这里刻意只关心两类来源：
     * 1. RAW_ARRIVAL：交易真正通过 receiveTransaction() 的正常广播路径到达本节点；
     * 2. PROPOSAL_IMPORTED：交易只是因为观察到别的 leader proposal / proposal-chain，才被动导入本地池。
     *
     * 之所以需要这层区分，是因为：
     * - epoch gate / 启动摘要里真正想看的，是“本节点实际收到并等待处理的交易”；
     * - 不是“为了验证 proposal 而看到、但尚未通过真实交易广播到达本节点的交易”。
     */
    private final Map<Integer, TransactionObservationSource> pendingTransactionSources = new HashMap<>();

    // ISS 的全局可交付位置：只有前缀连续时才推进，并由它触发下一 epoch。
    private int lastContiguousCommittedSequenceNumber = 0;
    private long nextStateSummaryTime = ISS_STATE_SUMMARY_INTERVAL;

    public ISSHotStuffEnd(
            int nodeID,
            int numConnection,
            int regionID,
            String routingTableName,
            String consensusAlgoName
    ) {
        // ISS-HotStuff 使用固定数量的并行 owner leader 集，不使用 PBFT 的候选节点标记。
        super(nodeID, numConnection, regionID, routingTableName, consensusAlgoName);
    }

    @Override
    public void reset() {
        super.reset();
        segments.clear();
        committedLog.clear();
        epochLaunchStates.clear();
        printedCommitSequences.clear();
        bucketQueues.clear();
        proposedTxnOwnerByEpoch.clear();
        committedSequenceToBlockId.clear();
        committedTxnIdToSequenceNumber.clear();
        pendingTransactionSources.clear();
        lastContiguousCommittedSequenceNumber = 0;
        nextStateSummaryTime = ISS_STATE_SUMMARY_INTERVAL;
        if (this.nodeID == 1) {
            sharedGenesisBlock = null;
        }
    }

    @Override
    protected String consensusTimeBreakdownProtocolLabel() {
        return "ISS-HOTSTUFF";
    }

    @Override
    protected boolean isBestEffortProposalLeader() {
        return this.nodeID >= 1 && this.nodeID <= ISS_PARALLEL_LEADER_COUNT;
    }

    @Override
    protected void onTransactionAccepted(Transaction transaction) {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        if (!isBestEffortLikeMode()) {
            return;
        }
        int currentEpoch = currentMinimumActiveEpoch();
        maybeWakeEpochGateOnRawTransaction(transaction);
        // 第二层：如果当前 epoch 已经开闸，但某个 owner segment 的 head slot 正在等“本 bucket 的第一笔可打包交易”，
        // 则在交易到达后立刻再次尝试该 segment。
        int bucketId = bucketOf(transaction);
        for (SegmentState state : segments.values()) {
            if (state.epoch != currentEpoch) {
                continue;
            }
            if (this.nodeID != state.segmentOwnerLeaderId) {
                continue;
            }
            if (!state.assignedBucketIds.contains(bucketId)) {
                continue;
            }
            if (state.bestEffortWaitStartTime < 0) {
                continue;
            }
            if (!shouldWakeBestEffortOnTransactionForSegment(state, transaction)) {
                continue;
            }
            scheduleSegmentBestEffortRetry(state, getCurrentTime(), false);
        }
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
        TransactionObservationSource previousSource = pendingTransactionSources.put(
                transaction.getId(),
                TransactionObservationSource.RAW_ARRIVAL
        );
        // 交易可能先被 proposal 被动导入本地池，后续才真正通过正常广播到达。
        // 这种“来源升级”不会触发 onTransactionAccepted(...)，因此要在这里补一次 epoch gate 唤醒。
        if (previousSource == TransactionObservationSource.PROPOSAL_IMPORTED) {
            maybeWakeEpochGateOnRawTransaction(transaction);
        }
    }

    @Override
    protected void onTransactionImportedByProposal(TSNBlock.node.structure.Block sourceBlock, Transaction transaction) {
        if (transaction == null) {
            return;
        }
        if (committedTxnSet.contains(transaction)) {
            pendingTransactionSources.remove(transaction.getId());
            return;
        }
        // raw arrival 的优先级高于 imported：
        // 一旦本节点真正通过正常交易广播看见过该交易，后续再遇到 proposal 导入也不能把来源降级。
        pendingTransactionSources.putIfAbsent(transaction.getId(), TransactionObservationSource.PROPOSAL_IMPORTED);
    }

    @Override
    protected void onTransactionCommittedLocally(Transaction transaction) {
        if (transaction != null) {
            pendingTransactionSources.remove(transaction.getId());
        }
    }

    @Override
    public void genesisBlock() {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        if (MESSAGESCHEDULEDMODE) {
            throw new UnsupportedOperationException("ISS-HotStuff first version does not support MESSAGESCHEDULEDMODE");
        }
        // 入口节点创建共享 genesis，各 segment leader 后续都从同一个 root 开始扩展。
        ISSHotStuffBlock genesis = (ISSHotStuffBlock) this.consensusAlgo.genesisBlock();
        sharedGenesisBlock = genesis;
        registerConsensusBlock(genesis);
        bootstrapEpochZero();
    }

    @Override
    public void nextBlock() {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        if (MESSAGESCHEDULEDMODE) {
            throw new UnsupportedOperationException("ISS-HotStuff first version does not support MESSAGESCHEDULEDMODE");
        }
        scheduleEpoch(currentMinimumActiveEpoch());
    }

    /**
     * ISS 的本地 epoch manager 入口。
     *
     * 注意它和 startSegment() 的职责不同：
     * 1. startEpoch() 只负责判断“当前 owner leader 是否允许启动下一轮 epoch”；
     * 2. startSegment() 则是在 epoch 已经开闸后，真正进入该 owner segment 的提案流程。
     *
     * 这样可以把“整轮什么时候开始”与“开始之后单个 slot 如何继续推进”拆开，
     * 避免 BEST_EFFORT_WAIT 的 epoch 级门槛与运行期的 timeout/⊥ 补位逻辑相互混淆。
     */
    public void startEpoch(int epoch) {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        if (!isLocalEpochOwner(epoch) || isEpochObsolete(epoch)) {
            return;
        }
        if (epochStartSequence(epoch, leaderIds().size()) > getEffectiveBlockStopHeightLimit()) {
            return;
        }
        EpochLaunchState launchState = epochLaunchState(epoch);
        if (launchState.launchTriggered) {
            return;
        }
        if (launchState.nextScheduledCheckTime >= 0 && launchState.nextScheduledCheckTime <= getCurrentTime()) {
            launchState.nextScheduledCheckTime = -1L;
        }
        if (!isPreviousEpochLocallyCommitted(epoch)) {
            return;
        }
        if (!isBestEffortWaitMode()) {
            launchEpoch(epoch, launchState, "LOCAL_COMMIT_READY");
            return;
        }
        initializeEpochLaunchWaitStateIfNeeded(launchState);
        if (shouldLaunchEpochImmediately(epoch)) {
            launchEpoch(epoch, launchState, buildEpochLaunchReason(epoch));
            return;
        }
        if (!launchState.waitingLogged) {
            launchState.waitingLogged = true;
            logIssEpochEvent(
                    "WAITING_FOR_EPOCH_LAUNCH",
                    epoch,
                    buildEpochLaunchStatusDetails(epoch)
            );
        }
        scheduleEpochLaunchCheck(epoch, launchState.waitStartTime + BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME);
    }

    @Override
    public int getConsensusProgressIndex() {
        // ISS-HotStuff 对外暴露的实验“高度”应是连续交付的全局 SN，而不是任意一条 segment 的局部链高。
        return lastContiguousCommittedSequenceNumber;
    }

    @Override
    public void receiveBlock(TSNBlock.node.structure.Block block) {
        if (!(block instanceof ISSHotStuffBlock)) {
            super.receiveBlock(block);
            return;
        }
        if (acceptedBlock.contains(block)) {
            return;
        }
        // ISS 的已提交块不能再沿用 ElectEnd.receiveBlock() 的“单主链高度竞争”语义。
        //
        // 原因是：
        // 1. 同一个 epoch 里会并行存在多条 segment 链；
        // 2. 它们的 HotStuffBlock.height 只是各自 segment 内部高度，不能互相拿来做“谁覆盖谁”的单链比较；
        // 3. 若继续走单链逻辑，节点往往只会真正 accept 其中一条 segment，剩余 segment 的交易不会完成本地清理。
        //
        // 因此 ISS 在进入“已经形成 3-chain commit 的最终交付块”这条路径后，
        // 必须直接执行一次且仅一次本地 finalization。
        acceptedBlock.add(block);
        acceptBlock(block);
    }

    @Override
    protected void acceptBlock(TSNBlock.node.structure.Block block) {
        super.acceptBlock(block);
        if (!(block instanceof ISSHotStuffBlock)) {
            return;
        }
        ISSHotStuffBlock committedBlock = (ISSHotStuffBlock) block;
        rememberTransactionsInBucketQueues(committedBlock.getTransactions());
        // rotating bucketization 的队列只在最终 commit 后才真正删除交易。
        removeTransactionsFromBucketQueues(committedBlock.getTransactions());
        markCommittedSlot(committedBlock);
    }

    @Override
    public void receiveMessage(AbstractMessageTask message) {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        if (message instanceof ISSHotStuffProposalTask) {
            handleProposal((ISSHotStuffProposalTask) message);
        } else if (message instanceof ISSHotStuffVoteTask) {
            handleVote((ISSHotStuffVoteTask) message);
        } else {
            super.receiveMessage(message);
        }
    }

    /**
     * 由 ISSHotStuffStartSegmentTask 触发。
     * 在当前最小仿真器里：
     * - 正常真实 batch 仍由该 segment 的固定 owner leader 提出；
     * - 若 slot 因请求长期未入日志而超时，则轮转出来的 rescue leader 只允许提 ⊥。
     */
    public void startSegment(int epoch, int segmentId) {
        startSegment(epoch, segmentId, false);
    }

    public void startSegment(int epoch, int segmentId, boolean allowEmptyBlock) {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        if (isEpochObsolete(epoch)) {
            // 连续前缀已经跨过该 epoch 后，迟到的 start task 只会把已清理的旧状态重新 resurrect，直接忽略。
            return;
        }
        SegmentState state = segmentState(epoch, segmentId, sharedGenesis());
        consumePendingSegmentStartTaskIfDue(state);
        ProposalSlot slot = peekProposalSlot(state);
        if (slot == null) {
            return;
        }
        if (this.nodeID != proposerNodeIdForSlot(state, slot)) {
            return;
        }
        // allowEmptyBlock 参数保留为与旧任务签名兼容；
        // 但 ISS 现在的“是否允许启动下一轮”已经由 epoch manager 负责，这里只负责 epoch 已开闸后的 segment 运行期推进。
        proposeNext(state, allowEmptyBlock);
    }

    /**
     * segment 进展超时后，由轮转出来的 rescue leader 触发一次 ⊥ proposal。
     * 这里不直接把交易“重新入桶”，因为交易在 proposal 阶段本来就没有出桶；
     * 它们只是被记成“本 epoch 已经有人试图提过”，到下一 epoch 自然会在轮转后的新 owner 下重新变成可提请求。
     */
    public void onSegmentProgressTimeout(int epoch, int segmentId, int sequenceNumber) {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        if (isEpochObsolete(epoch)) {
            // 旧 epoch 的 timeout task 到达时，该 segment 对应的真实日志槽位已经没有继续推进价值。
            return;
        }
        SegmentState state = segmentState(epoch, segmentId, sharedGenesis());
        SlotState slotState = state.slotStates.computeIfAbsent(sequenceNumber, SlotState::new);
        if (slotState.decided) {
            return;
        }
        if (state.nextRealIndex >= state.realLength) {
            return;
        }
        if (state.sequenceNumberForRealIndex(state.nextRealIndex) != sequenceNumber) {
            return;
        }
        if (slotState.realProposalBlockId != null || slotState.timeoutPlaceholderBlockId != null) {
            return;
        }
        slotState.timedOut = true;
        state.bestEffortWaitStartTime = -1L;
        if (slotState.recoveryLeaderId < 0) {
            slotState.recoveryLeaderId = rescueLeaderId(state);
        }
        logIssSlotEvent(
                "TIMEOUT_TRIGGER_PLACEHOLDER",
                state,
                sequenceNumber,
                " RecoveryLeader:" + slotState.recoveryLeaderId
        );
        ISSHotStuffEnd rescueLeader = (ISSHotStuffEnd) NODE_MAP.get(slotState.recoveryLeaderId);
        rescueLeader.scheduleSegmentStartTask(state, getCurrentTime(), false);
    }

    private void scheduleEpoch(int epoch) {
        if (epoch < 0 || isEpochObsolete(epoch) || !isLocalEpochOwner(epoch)) {
            return;
        }
        List<Integer> leaders = leaderIds();
        int epochStart = epochStartSequence(epoch, leaders.size());
        if (epochStart > getEffectiveBlockStopHeightLimit()) {
            return;
        }
        scheduleEpochLaunchCheck(epoch, getCurrentTime());
    }

    private void proposeNext(SegmentState state, boolean allowEmptyBlock) {
        if (lastContiguousCommittedSequenceNumber >= getEffectiveBlockStopHeightLimit()) {
            return;
        }
        ProposalSlot slot = peekProposalSlot(state);
        if (slot == null) {
            return;
        }
        if (this.nodeID != proposerNodeIdForSlot(state, slot)) {
            return;
        }
        if (slot.isTimeoutPlaceholder()) {
            syncRecoveryProposalStateFromOwner(state, slot.sequenceNumber);
        }

        ISSHotStuffBlock parent = state.highQC == null
                ? state.rootBlock
                : (ISSHotStuffBlock) state.highQC.getCertifiedBlock();
        long view = Math.max(
                parent == null ? 1L : parent.getView() + 1,
                state.currentView + 1
        );
        if (state.proposedViews.contains(view)) {
            return;
        }
        if (slot.isRealRequestSlot()
                && isBestEffortLikeMode()
                && !shouldStartBestEffortSegmentBlock(state, slot, allowEmptyBlock)) {
            return;
        }
        if (!state.proposedViews.add(view)) {
            return;
        }

        Set<Transaction> selectedTransactions = slot.isTailDummy() || slot.isTimeoutPlaceholder()
                ? Collections.emptySet()
                : selectTransactionsForBuckets(state);
        long proposalStartTime = getCurrentTime();
        if (!slot.isTailDummy() && state.diagnosisSegmentStartTime < 0L) {
            state.diagnosisSegmentStartTime = proposalStartTime;
            ISSProcessingRatioDiagnosisCollector.recordSegmentStarted(
                    consensusTimeBreakdownProtocolLabel(),
                    this.getNodeID(),
                    state.epoch,
                    state.segmentId,
                    proposalStartTime
            );
        }
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.LEADER_BUILD_BLOCK,
                processingSubjectForSlot(slot),
                selectedTransactions.size(),
                0,
                "ISS leader build block epoch=" + state.epoch
                        + " segment=" + state.segmentId
                        + " sequence=" + slot.sequenceNumber
                        + " node=" + this.getNodeID(),
                () -> finishIssProposalBuild(state, slot, view, proposalStartTime, selectedTransactions)
        );
    }

    /**
     * ISS 只复用 HotStuff 的“阶段时延框架”，但具体 block 结构、slot 类型和 bucket 选交易仍由自己决定。
     *
     * 因此这里采用两段式：
     * 1. `proposeNext(...)` 先安排共享的 LEADER_BUILD_BLOCK 时延；
     * 2. 时延结束后，再由 ISS 自己按照当前 segment/slot 语义真正构造 `ISSHotStuffBlock`。
     *
     * 同时这里把 block.time 锚定在 `proposalStartTime`，让后续 commit latency 自然包含构块耗时。
     */
    private void finishIssProposalBuild(
            SegmentState state,
            ProposalSlot slot,
            long view,
            long proposalStartTime,
            Set<Transaction> selectedTransactions
    ) {
        if (!isIssProposalBuildStillRelevant(state, slot)) {
            return;
        }
        ISSHotStuffBlock parent = state.highQC == null
                ? state.rootBlock
                : (ISSHotStuffBlock) state.highQC.getCertifiedBlock();
        ISSHotStuffBlock proposalBlock = new ISSHotStuffBlock(
                parent,
                this,
                proposalStartTime,
                ISSHotStuffBlock.calculatePackedBlockSize(selectedTransactions.size()),
                selectedTransactions,
                view,
                state.highQC,
                state.epoch,
                state.segmentId,
                slot.sequenceNumber,
                debugBucketIdForProposal(state, selectedTransactions),
                slot.isTailDummy(),
                slot.isTimeoutPlaceholder()
        );
        if (!validateIssProposalTransactions(state, proposalBlock)) {
            return;
        }
        registerKnownBlock(state, proposalBlock);
        observeAcceptedProposalForSegment(state, proposalBlock);
        registerProposalOwnership(proposalBlock);
        if (!proposalBlock.isDummy()) {
            // 真实 batch 和 50s 兜底空 real block 都属于真实 sequence slot，会锁住它们携带的交易；
            // timeout placeholder 与 tail dummy 不消费交易池。
            lockTransactionsForBlock(proposalBlock);
        }
        if (proposalBlock.isTailDummy()) {
            // dummy 共识时间从“真正开始广播”计时，不包含前面的构块固定开销。
            // 同一个 tail dummy 只登记一次，QC 完成后由 onQuorumCertificateBuilt() 删除并落统计。
            state.tailDummyBroadcastStartTimes.putIfAbsent(proposalBlock.getId(), getCurrentTime());
            state.tailDummyIndexes.putIfAbsent(proposalBlock.getId(), state.dummyProposalCount);
        }
        ISSProcessingRatioDiagnosisCollector.recordProposalBroadcast(
                consensusTimeBreakdownProtocolLabel(),
                this.getNodeID(),
                proposalBlock.getId(),
                processingSubjectForBlock(proposalBlock),
                proposalBlock.getTransactionCount(),
                proposalBlock.getEpoch(),
                proposalBlock.getSegmentId(),
                proposalBlock.isTailDummy() ? state.dummyProposalCount : 0,
                getCurrentTime()
        );
        broadcastProposal(state, proposalBlock);
        onProposalAcceptedLocally(state, proposalBlock);
    }

    /**
     * 构块 continuation 到点时，先重新检查该 slot 是否仍值得继续。
     *
     * 这里的检查只覆盖“明显已经过时”的情况：
     * - 旧 epoch 已被连续前缀跨过；
     * - 同一个真实 slot 在等待期间已经被别的 proposal 推进；
     * - tail dummy 的固定补深已经完成。
     *
     * 这样既能避免 build delay 期间的旧任务继续发无效 proposal，
     * 也不会把 ISS 的 slot/epoch 编排逻辑复制到 HotStuff 公共层里。
     */
    private boolean isIssProposalBuildStillRelevant(SegmentState state, ProposalSlot slot) {
        if (state == null || slot == null || isEpochObsolete(state.epoch)) {
            return false;
        }
        if (slot.isTailDummy()) {
            return state.needsAdditionalTailDummy();
        }
        SlotState slotState = state.slotStates.computeIfAbsent(slot.sequenceNumber, SlotState::new);
        if (slotState.decided || slotState.realProposalBlockId != null || slotState.timeoutPlaceholderBlockId != null) {
            return false;
        }
        if (state.nextRealIndex >= state.realLength) {
            return false;
        }
        if (state.sequenceNumberForRealIndex(state.nextRealIndex) != slot.sequenceNumber) {
            return false;
        }
        if (slot.isTimeoutPlaceholder()) {
            return slotState.timedOut;
        }
        return !slotState.timedOut;
    }

    private ProposalSlot peekProposalSlot(SegmentState state) {
        if (state.realLength > 0 && state.nextRealIndex < state.realLength) {
            int sequenceNumber = state.sequenceNumberForRealIndex(state.nextRealIndex);
            SlotState slotState = state.slotStates.computeIfAbsent(sequenceNumber, SlotState::new);
            // 这里要把“timeout 是否已经到点”也并入 head slot 判定。
            // 否则 owner leader 可能在本地 timeout 时刻已经过去、但还没来得及收到 rescue leader 的 ⊥ proposal 之前，
            // 又因为新交易到达而继续为同一个 real slot 提真实 batch，导致同一 slot 上真实值与 ⊥ 竞争。
            if (!slotState.timedOut
                    && slotState.progressTimeoutAt >= 0
                    && getCurrentTime() >= slotState.progressTimeoutAt
                    && slotState.realProposalBlockId == null) {
                slotState.timedOut = true;
                state.bestEffortWaitStartTime = -1L;
                logIssSlotEvent(
                        "LOCAL_TIMEOUT_EXPIRED",
                        state,
                        sequenceNumber,
                        " TimeoutAt:" + slotState.progressTimeoutAt
                );
            }
            if (slotState.timedOut && slotState.timeoutPlaceholderBlockId == null && slotState.realProposalBlockId == null) {
                // 该真实 slot 已经放弃继续等待真实 batch，后续 leader 只允许提 ⊥。
                return ProposalSlot.timeoutPlaceholder(sequenceNumber);
            }
            return ProposalSlot.realRequestSlot(sequenceNumber);
        }
        if (!state.needsAdditionalTailDummy()) {
            return null;
        }
        // 所有真实 slot 都已至少被 proposal 一次后，继续补 tail dummy 来满足 3-chain 提交深度。
        return ProposalSlot.tailDummy(state.lastRealSequenceNumber());
    }

    private ConsensusProcessingSubject processingSubjectForSlot(ProposalSlot slot) {
        if (slot == null) {
            return ConsensusProcessingSubject.OTHER;
        }
        if (slot.isTailDummy()) {
            return ConsensusProcessingSubject.TAIL_DUMMY;
        }
        if (slot.isTimeoutPlaceholder()) {
            return ConsensusProcessingSubject.TIMEOUT_PLACEHOLDER;
        }
        return ConsensusProcessingSubject.REAL;
    }

    private boolean shouldStartBestEffortSegmentBlock(SegmentState state, ProposalSlot slot, boolean allowEmptyBlock) {
        if (!isBestEffortLikeMode()) {
            return true;
        }
        if (!slot.isRealRequestSlot()) {
            return true;
        }
        SlotState slotState = state.slotStates.computeIfAbsent(slot.sequenceNumber, SlotState::new);
        // 真实 slot 一旦本地已经认定超时，owner 就不应再继续尝试真实提案；
        // 这个 slot 后续只能等待 rescue leader 的 timeout placeholder 收口。
        if (slotState.timedOut || slotState.timeoutPlaceholderBlockId != null) {
            state.bestEffortWaitStartTime = -1L;
            return false;
        }
        // ISS 的 real slot 一旦成为当前 head slot，就应该立即进入 progress-timeout 观测，
        // 即使此刻 bucket 里一笔交易都没有，也不能退化成 HotStuff 的 50s 空块等待。
        scheduleSlotProgressTimeoutIfNeeded(state, slotState, slot.sequenceNumber);
        // 到这里说明“下一轮 epoch 什么时候启动”已经由 epoch manager 层决定完毕；
        // 当前 segment 只负责运行期推进：本 bucket 里一旦出现可打包交易就立刻提真实 batch，
        // 否则继续等待，直到 timeout placeholder 把该 slot 收口。
        if (hasBestEffortTriggeringTransactionsForSegment(state)) {
            state.bestEffortWaitStartTime = -1L;
            logIssSlotEvent(
                    "REAL_BATCH_READY",
                    state,
                    slot.sequenceNumber,
                    " OwnedBucketTxnCount:" + countPackableTransactionsForBlock(
                            transaction -> belongsToSegmentOwnedBuckets(state, transaction)
                                    && !isTransactionProposedInEpoch(state.epoch, transaction)
                    )
            );
            return true;
        }
        if (state.bestEffortWaitStartTime < 0) {
            state.bestEffortWaitStartTime = getCurrentTime();
            logIssSlotEvent(
                    "WAITING_FOR_REAL_BATCH",
                    state,
                    slot.sequenceNumber,
                    " OwnedBucketTxnCount:" + countPackableTransactionsForBlock(
                            transaction -> belongsToSegmentOwnedBuckets(state, transaction)
                                    && !isTransactionProposedInEpoch(state.epoch, transaction)
                    )
            );
        }
        // ISS real slot 在等待真实 batch 时，只依赖两类事件继续推进：
        // 1. 新交易到达后再次唤醒 owner leader；
        // 2. progress timeout 到达后由 rescue leader 提出 ⊥。
        // 这里不再安排 HotStuff 风格的 50s 空块 fallback task，也不再重复复用 epoch 级 WAIT 阈值。
        return false;
    }

    private void scheduleSegmentBestEffortRetry(SegmentState state, long scheduledTime, boolean allowEmptyBlock) {
        ISSHotStuffEnd ownerLeader = (ISSHotStuffEnd) NODE_MAP.get(state.segmentOwnerLeaderId);
        ownerLeader.scheduleSegmentStartTask(state, scheduledTime, allowEmptyBlock);
    }

    private void scheduleSlotProgressTimeoutIfNeeded(SegmentState state, SlotState slotState, int sequenceNumber) {
        if (slotState.progressTimeoutScheduled || slotState.decided || slotState.realProposalBlockId != null || slotState.timeoutPlaceholderBlockId != null) {
            return;
        }
        slotState.progressTimeoutScheduled = true;
        slotState.recoveryLeaderId = rescueLeaderId(state);
        long scheduledTime = getCurrentTime() + ISS_SEGMENT_PROGRESS_TIMEOUT;
        slotState.progressTimeoutAt = scheduledTime;
        logIssSlotEvent(
                "HEAD_SLOT_TIMEOUT_ARMED",
                state,
                sequenceNumber,
                " ScheduledTimeout:" + scheduledTime
                        + " RecoveryLeader:" + slotState.recoveryLeaderId
        );
        ISSHotStuffEnd rescueLeader = (ISSHotStuffEnd) NODE_MAP.get(slotState.recoveryLeaderId);
        putTaskAbsoluteTime(
                new ISSHotStuffSegmentTimeoutTask(rescueLeader, state.epoch, state.segmentId, sequenceNumber, scheduledTime),
                scheduledTime
        );
    }

    private void handleProposal(ISSHotStuffProposalTask proposalTask) {
        ISSHotStuffBlock proposalBlock = proposalTask.getProposalBlock();
        if (proposalBlock == null || isEpochObsolete(proposalBlock.getEpoch())) {
            return;
        }
        rememberTransactionsInBucketQueues(proposalBlock.getTransactions());
        SegmentState state = segmentState(
                proposalBlock.getEpoch(),
                proposalBlock.getSegmentId(),
                rootOf(proposalBlock)
        );
        registerKnownBlock(state, proposalBlock);
        if (!validateIssProposalTransactions(state, proposalBlock)) {
            return;
        }
        registerProposalOwnership(proposalBlock);
        observeAcceptedProposalForSegment(state, proposalBlock);
        state.currentView = Math.max(state.currentView, proposalBlock.getView());
        scheduleProposalProcessingAndVote(
                state,
                proposalBlock,
                () -> sendVoteToSegmentLeader(state, proposalBlock),
                () -> true,
                "ISS replica process proposal epoch=" + proposalBlock.getEpoch()
                        + " segment=" + proposalBlock.getSegmentId()
                        + " sequence=" + proposalBlock.getSequenceNumber()
                        + " view=" + proposalBlock.getView()
        );
    }

    private void handleVote(ISSHotStuffVoteTask voteTask) {
        ISSHotStuffBlock votedBlock = voteTask.getVotedBlock();
        if (votedBlock == null || isEpochObsolete(votedBlock.getEpoch())) {
            return;
        }
        SegmentState state = segmentState(votedBlock.getEpoch(), votedBlock.getSegmentId(), rootOf(votedBlock));
        registerKnownBlock(state, votedBlock);
        collectVote(state, votedBlock, voteTask.getFrom().getNodeID());
    }

    private void onProposalAcceptedLocally(SegmentState state, ISSHotStuffBlock proposalBlock) {
        scheduleProposalProcessingAndVote(
                state,
                proposalBlock,
                () -> sendVoteToSegmentLeader(state, proposalBlock),
                () -> true,
                "ISS leader self-process proposal epoch=" + proposalBlock.getEpoch()
                        + " segment=" + proposalBlock.getSegmentId()
                        + " sequence=" + proposalBlock.getSequenceNumber()
                        + " view=" + proposalBlock.getView()
        );
    }

    private void collectVote(SegmentState state, ISSHotStuffBlock votedBlock, int voterId) {
        if (this.nodeID != state.segmentOwnerLeaderId) {
            return;
        }
        // 当前最小版 ISS 仍沿用“segment owner 聚合 QC”的实现，
        // rotating bucketization 主语义在 request-space 分桶而不是另起一套完整 pacemaker。
        Set<Integer> voters = state.voteCollectors.computeIfAbsent(votedBlock.getId(), ignored -> new HashSet<>());
        if (!voters.add(voterId)) {
            return;
        }
        scheduleQcBuildIfReady(state, votedBlock);
    }

    private void recordISSCommit(SegmentState state, ISSHotStuffBlock committedBlock, long consensusTime) {
        if (retainHistoricalConsensusDiagnostics()) {
            registerConsensusBlock(committedBlock);
            if (!NodeConsensus.get(committedBlock).containsKey(this)) {
                NodeConsensus.get(committedBlock).put(this, consensusTime);
                if (this.nodeID == 1) {
                    BlockConsensus.put(committedBlock, Math.toIntExact(consensusTime));
                }
            }
        }
        state.committedSequenceNumbers.add(committedBlock.getSequenceNumber());
        ISSHotStuffBlock bufferedBlock = committedLog.putIfAbsent(committedBlock.getSequenceNumber(), committedBlock);
        if (bufferedBlock != null && bufferedBlock.getId() != committedBlock.getId()) {
            throw new IllegalStateException(
                    "ISS duplicate committed sequence buffered with different block: sequenceNumber="
                            + committedBlock.getSequenceNumber()
                            + " firstBlockId=" + bufferedBlock.getId()
                            + " secondBlockId=" + committedBlock.getId()
            );
        }
        advanceContiguousCommit();
        recordSegmentCommitReadyIfComplete(state);
    }

    private void recordSegmentCommitReadyIfComplete(SegmentState state) {
        if (state == null
                || state.realLength <= 0
                || state.diagnosisSegmentCommitReadyRecorded
                || lastContiguousCommittedSequenceNumber < state.lastRealSequenceNumber()) {
            return;
        }
        state.diagnosisSegmentCommitReadyRecorded = true;
        ISSProcessingRatioDiagnosisCollector.recordSegmentCommitReady(
                consensusTimeBreakdownProtocolLabel(),
                this.getNodeID(),
                state.epoch,
                state.segmentId,
                getCurrentTime()
        );
    }

    private void advanceContiguousCommit() {
        int cleanupBeforeEpoch = currentMinimumActiveEpoch();
        int previousCleanupBeforeEpoch = cleanupBeforeEpoch;
        while (true) {
            ISSHotStuffBlock deliveredBlock = committedLog.remove(lastContiguousCommittedSequenceNumber + 1);
            if (deliveredBlock == null) {
                break;
            }
            assertContiguousCommitConsistency(deliveredBlock);
            lastContiguousCommittedSequenceNumber++;
            if (this.nodeID == 1) {
                recordContiguousCommitSummary(deliveredBlock);
            }
            cleanupBeforeEpoch = currentMinimumActiveEpoch();
        }
        discardEpochProposalOwnershipBefore(cleanupBeforeEpoch);
        discardObsoleteSegmentsBefore(cleanupBeforeEpoch);
        discardEpochLaunchStatesBefore(cleanupBeforeEpoch);
        if (this.nodeID == 1 && cleanupBeforeEpoch > previousCleanupBeforeEpoch) {
            // Node 1 can advance this boundary only after every real sequence slot in the prior
            // Epoch is delivered contiguously. Tail dummies do not count as an ExperimentC cycle.
            for (int completedEpoch = previousCleanupBeforeEpoch;
                 completedEpoch < cleanupBeforeEpoch;
                 completedEpoch++) {
                ExperimentCLoadController.recordCompletedCycle(
                        "ISS_EPOCH_" + completedEpoch, getCurrentTime());
            }
            dumpIssStateSummary("EPOCH_BOUNDARY_" + cleanupBeforeEpoch);
        }
        if (lastContiguousCommittedSequenceNumber >= getEffectiveBlockStopHeightLimit()) {
            return;
        }
        if (cleanupBeforeEpoch > previousCleanupBeforeEpoch) {
            scheduleEpoch(cleanupBeforeEpoch);
        }
    }

    private void recordContiguousCommitSummary(ISSHotStuffBlock committedBlock) {
        if (!ENABLE_HOTSTUFF_LOG || committedBlock == null) {
            return;
        }
        long commitTime = getCurrentTime();
        System.out.println(new StringBuilder("ISSHotStuff Commit Height:")
                .append(committedBlock.getSequenceNumber())
                .append(" Time:")
                .append(commitTime)
                .append(" TxnCount:")
                .append(committedBlock.getTransactionCount())
                .append(" Segment:")
                .append(committedBlock.getSegmentId())
                .append(" Epoch:")
                .append(committedBlock.getEpoch())
                .append(" TimeoutPlaceholder:")
                .append(committedBlock.isTimeoutPlaceholder())
                .append(" Block:")
                .append(committedBlock.getId()));
        if (HOTSTUFF_COMMIT_SUMMARY_FILE != null) {
            // ISS 摘要在保留 Height / Time / TxnCount 三列的基础上，额外补一个 Epoch。
            // 这样旧脚本仍能继续读取前三列，而新的分析图可以直接聚合“每个 epoch 总交易数”。
            HOTSTUFF_COMMIT_SUMMARY_FILE.println(new StringBuilder()
                    .append(committedBlock.getSequenceNumber())
                    .append(",")
                    .append(commitTime)
                    .append(",")
                    .append(committedBlock.getTransactionCount())
                    .append(",")
                    .append(committedBlock.getEpoch()));
        }
    }

    private void broadcastProposal(SegmentState state, ISSHotStuffBlock proposalBlock) {
        List<End> peers = new ArrayList<>(getPeers());
        Collections.sort(peers);
        for (End peer : peers) {
            if (peer.getNodeID() == this.getNodeID()) {
                continue;
            }
            sendProposalToPeer((ISSHotStuffEnd) peer, state, proposalBlock);
        }
    }

    private void sendProposalToPeer(ISSHotStuffEnd peer, SegmentState state, ISSHotStuffBlock proposalBlock) {
        RouteSelection routeSelection = selectConsensusRoute(peer.getNodeID());
        ISSHotStuffProposalTask task = new ISSHotStuffProposalTask(
                this,
                peer,
                proposalPayloadSize(proposalBlock),
                proposalBlock,
                proposalBlock.getTime(),
                proposalBlock.getView(),
                state.segmentId,
                proposalBlock.getSequenceNumber(),
                routeSelection.peerSP,
                routeSelection.allocatedSPLabel
        );
        dispatchConsensusTask(task, routeSelection);
    }

    private void sendVoteToSegmentLeader(SegmentState state, ISSHotStuffBlock proposalBlock) {
        if (state.segmentOwnerLeaderId == this.getNodeID()) {
            collectVote(state, proposalBlock, this.getNodeID());
            return;
        }
        ISSHotStuffEnd ownerLeader = (ISSHotStuffEnd) NODE_MAP.get(state.segmentOwnerLeaderId);
        RouteSelection routeSelection = selectConsensusRoute(state.segmentOwnerLeaderId);
        ISSHotStuffVoteTask task = new ISSHotStuffVoteTask(
                this,
                ownerLeader,
                DATA_SIZE_C,
                proposalBlock,
                proposalBlock.getTime(),
                proposalBlock.getView(),
                state.segmentId,
                proposalBlock.getSequenceNumber(),
                routeSelection.peerSP,
                routeSelection.allocatedSPLabel
        );
        dispatchConsensusTask(task, routeSelection);
    }

    @Override
    protected boolean isProposalProcessingStillRelevant(HotStuffCoreState state, HotStuffBlock proposalBlock) {
        if (!(state instanceof SegmentState) || !(proposalBlock instanceof ISSHotStuffBlock)) {
            return super.isProposalProcessingStillRelevant(state, proposalBlock);
        }
        ISSHotStuffBlock issProposalBlock = (ISSHotStuffBlock) proposalBlock;
        if (isEpochObsolete(issProposalBlock.getEpoch())) {
            return false;
        }
        SlotState slotState = ((SegmentState) state).slotStates.computeIfAbsent(
                issProposalBlock.getSequenceNumber(),
                SlotState::new
        );
        // proposal 处理时延结束时，如果该真实 slot 已经被别的已提交结果确定，就无需再投票。
        return !slotState.decided;
    }

    @Override
    protected boolean shouldLockTransactionsForProcessedProposal(HotStuffBlock proposalBlock) {
        if (proposalBlock instanceof ISSHotStuffBlock) {
            return !((ISSHotStuffBlock) proposalBlock).isDummy();
        }
        return super.shouldLockTransactionsForProcessedProposal(proposalBlock);
    }

    @Override
    protected boolean isQcBuildStillRelevant(HotStuffCoreState state, HotStuffBlock votedBlock) {
        if (!(state instanceof SegmentState) || !(votedBlock instanceof ISSHotStuffBlock)) {
            return super.isQcBuildStillRelevant(state, votedBlock);
        }
        return !isEpochObsolete(((ISSHotStuffBlock) votedBlock).getEpoch());
    }

    @Override
    protected boolean isCommitExecutionStillRelevant(HotStuffCoreState state, HotStuffBlock committedBlock) {
        if (!(state instanceof SegmentState) || !(committedBlock instanceof ISSHotStuffBlock)) {
            return super.isCommitExecutionStillRelevant(state, committedBlock);
        }
        ISSHotStuffBlock issCommittedBlock = (ISSHotStuffBlock) committedBlock;
        SlotState slotState = ((SegmentState) state).slotStates.computeIfAbsent(
                issCommittedBlock.getSequenceNumber(),
                SlotState::new
        );
        // ISS 会在识别 3-chain commit 时立即调用 finalization；这里负责在那一刻阻止同一 slot 被冲突块定案。
        // 后台 commit/执行任务结束时不会再次走这个判断，也不会再次触发交易登记或 epoch 推进。
        return !slotState.decided || Objects.equals(slotState.committedBlockId, issCommittedBlock.getId());
    }

    @Override
    protected boolean shouldFinalizeCommitBeforeExecution(
            HotStuffCoreState state,
            HotStuffBlock committedBlock
    ) {
        if (!(state instanceof SegmentState) || !(committedBlock instanceof ISSHotStuffBlock)) {
            return super.shouldFinalizeCommitBeforeExecution(state, committedBlock);
        }
        // 默认情况下，ISS 的安全提交判定已经由共享 3-chain 规则完成。此后立即登记 committed transactions、
        // 清理本节点 TxnPool，并在原 Segment leader 上登记全局档案/释放 claim；随后推进连续
        // sequence number，让下一 epoch 获得启动资格，不等待 Tcommit(n)。
        // Tcommit(n) 任务仍由 HotStuffEnd 安排并在后台运行，因此这是“解除 epoch 因果依赖”，不是删除时延。
        //
        // 诊断实验可以显式打开 ISS_COMMIT_EXECUTION_BLOCKS_EPOCH，恢复“执行完成后才 finality”的旧语义。
        // 这里把差异收口成一个策略返回值，避免为了做有阻塞/无阻塞对照而复制两套 commit 状态机。
        return !ISS_COMMIT_EXECUTION_BLOCKS_EPOCH;
    }

    @Override
    protected void onQuorumCertificateBuilt(
            HotStuffCoreState state,
            HotStuffBlock votedBlock,
            QuorumCertificate qc
    ) {
        if (!(state instanceof SegmentState) || !(votedBlock instanceof ISSHotStuffBlock)) {
            super.onQuorumCertificateBuilt(state, votedBlock, qc);
            return;
        }
        SegmentState segmentState = (SegmentState) state;
        ISSHotStuffBlock issVotedBlock = (ISSHotStuffBlock) votedBlock;
        // Lifecycle/empty placeholders can form QCs but cannot demonstrate user transaction capacity.
        if (!issVotedBlock.isTailDummy()
                && !issVotedBlock.isTimeoutPlaceholder()
                && issVotedBlock.getTransactionCount() == MAX_TRANSACTIONS_PER_BLOCK) {
            ExperimentCLoadController.recordFullBlockQc(issVotedBlock.getId(), getCurrentTime());
        }
        if (issVotedBlock.isTailDummy()) {
            Integer dummyIndex = segmentState.tailDummyIndexes.remove(issVotedBlock.getId());
            Long dummyBroadcastStartTime = segmentState.tailDummyBroadcastStartTimes.remove(issVotedBlock.getId());
            if (dummyBroadcastStartTime != null) {
                ConsensusTimeBreakdownCollector.recordDummyConsensusSpan(
                        consensusTimeBreakdownProtocolLabel(),
                        this.getNodeID(),
                        dummyBroadcastStartTime,
                        getCurrentTime()
                );
            }
            if (dummyIndex != null && dummyIndex == ISS_DUMMY_TAIL_LENGTH) {
                segmentState.diagnosisFinalTailQcTime = getCurrentTime();
                ISSProcessingRatioDiagnosisCollector.recordSegmentConsensusCompleted(
                        consensusTimeBreakdownProtocolLabel(),
                        this.getNodeID(),
                        segmentState.epoch,
                        segmentState.segmentId,
                        getCurrentTime()
                );
                // 本实现中最后一个真实块可能在 dummy3 的 proposal-processing 阶段就已 commit，
                // 早于 dummy3 QC；此时该 helper 会把 TailQcToContiguousCommitTime 正确记为 0。
                recordSegmentCommitReadyIfComplete(segmentState);
            }
        }
        segmentState.currentView = Math.max(segmentState.currentView, votedBlock.getView() + 1);
        proposeNext(segmentState, false);
    }

    @Override
    protected void onCommittedBlockFinalized(
            HotStuffCoreState state,
            HotStuffBlock committedBlock,
            HotStuffBlock proposalBlock,
            long consensusTime
    ) {
        if (!(state instanceof SegmentState)
                || !(committedBlock instanceof ISSHotStuffBlock)
                || !(proposalBlock instanceof ISSHotStuffBlock)) {
            super.onCommittedBlockFinalized(state, committedBlock, proposalBlock, consensusTime);
            return;
        }
        ISSHotStuffBlock issCommittedBlock = (ISSHotStuffBlock) committedBlock;
        if (issCommittedBlock.isTailDummy() || issCommittedBlock.getSequenceNumber() <= 0) {
            return;
        }
        SegmentState segmentState = (SegmentState) state;
        recordISSCommit(segmentState, issCommittedBlock, consensusTime);
        printLeaderCommitHeight(segmentState, issCommittedBlock, (ISSHotStuffBlock) proposalBlock, consensusTime);
    }

    private boolean hasBestEffortTriggeringTransactionsForSegment(SegmentState state) {
        // epoch 已经开闸后，slot 运行期不再复用“10 笔 / 1 笔时间敏感”的整轮门槛；
        // 这里的判断只剩下“本 segment 当前是否至少有 1 笔可打包交易”，
        // 否则就继续靠 progress timeout 等待 ⊥ 收口。
        return countPackableTransactionsForBlock(
                transaction -> belongsToSegmentOwnedBuckets(state, transaction)
                        && !isTransactionProposedInEpoch(state.epoch, transaction)
        ) > 0;
    }

    private boolean shouldWakeBestEffortOnTransactionForSegment(SegmentState state, Transaction transaction) {
        if (!belongsToSegmentOwnedBuckets(state, transaction)) {
            return false;
        }
        // 这里同样只保留“当前 head slot 是否已经等到第一笔本 bucket 可打包交易”的判断；
        // epoch 级 WAIT 门槛已经在 startEpoch() 里完成，不再在 slot 层重复放大或重复等待。
        return countPackableTransactionsForBlock(
                candidate -> belongsToSegmentOwnedBuckets(state, candidate)
                        && !isTransactionProposedInEpoch(state.epoch, candidate)
        ) > 0;
    }

    private boolean hasAnyPackableTransactionsForSegment(SegmentState state) {
        return countPackableTransactionsForBlock(transaction -> belongsToSegmentOwnedBuckets(state, transaction) && !isTransactionProposedInEpoch(state.epoch, transaction)) > 0;
    }

    private Set<Transaction> selectTransactionsForBuckets(SegmentState state) {
        Map<Integer, List<Transaction>> candidatesByBucket = new HashMap<>();
        for (Transaction transaction : packableTransactionsSnapshot(
                candidate -> belongsToSegmentOwnedBuckets(state, candidate)
                        && !isTransactionProposedInEpoch(state.epoch, candidate))) {
            candidatesByBucket
                    .computeIfAbsent(bucketOf(transaction), ignored -> new ArrayList<>())
                    .add(transaction);
        }
        for (List<Transaction> candidates : candidatesByBucket.values()) {
            candidates.sort(Transaction::compareTo);
        }
        LinkedHashSet<Transaction> selectedTransactions = new LinkedHashSet<>();
        List<Integer> orderedBuckets = new ArrayList<>(state.assignedBucketIds);
        Collections.sort(orderedBuckets);
        Map<Integer, Integer> nextIndexByBucket = new HashMap<>();
        while (selectedTransactions.size() < MAX_TRANSACTIONS_PER_BLOCK) {
            boolean madeProgress = false;
            for (Integer bucketId : orderedBuckets) {
                List<Transaction> candidates = candidatesByBucket.get(bucketId);
                int nextIndex = nextIndexByBucket.getOrDefault(bucketId, 0);
                if (candidates == null || nextIndex >= candidates.size()) {
                    continue;
                }
                selectedTransactions.add(candidates.get(nextIndex));
                nextIndexByBucket.put(bucketId, nextIndex + 1);
                madeProgress = true;
                if (selectedTransactions.size() >= MAX_TRANSACTIONS_PER_BLOCK) {
                    break;
                }
            }
            if (!madeProgress) {
                break;
            }
        }
        return selectedTransactions;
    }

    private boolean validateIssProposalTransactions(SegmentState state, ISSHotStuffBlock proposalBlock) {
        if (proposalBlock == null) {
            return false;
        }
        if (proposalBlock.isTailDummy()) {
            return proposalBlock.getTransactions().isEmpty();
        }
        SlotState slotState = state.slotStates.computeIfAbsent(proposalBlock.getSequenceNumber(), SlotState::new);
        if (proposalBlock.isTimeoutPlaceholder()) {
            if (!proposalBlock.getTransactions().isEmpty()) {
                return false;
            }
            if (proposalBlock.getProposer().getNodeID() != rescueLeaderId(state)) {
                return false;
            }
            if (slotState.realProposalBlockId != null) {
                return false;
            }
            if (slotState.timeoutPlaceholderBlockId != null
                    && !Objects.equals(slotState.timeoutPlaceholderBlockId, proposalBlock.getId())) {
                return false;
            }
            // timeout placeholder 的合法性以“是不是当前 slot 的确定性 rescue leader”作为主判据，
            // 而不是要求每个副本本地都先跑到 timedOut 状态。
            // 否则 owner/follower 只要还没主动触发一次本地检查，就会把已经在网络里传播的 ⊥ 误判为非法。
            slotState.timedOut = true;
            return true;
        }
        // real slot 一旦进入 timeout 分支，就不能再接受迟到的真实 batch。
        // 这条校验既兜住 owner leader 在本地 timeout 之后的迟到重试，
        // 也兜住网络上晚到的旧 real proposal，避免它们与 ⊥ 决议竞争同一个 sequence slot。
        if (slotState.timedOut || slotState.timeoutPlaceholderBlockId != null) {
            return false;
        }
        if (slotState.realProposalBlockId != null && !Objects.equals(slotState.realProposalBlockId, proposalBlock.getId())) {
            return false;
        }
        for (Transaction transaction : proposalBlock.getTransactions()) {
            if (!belongsToSegmentOwnedBuckets(state, transaction)) {
                return false;
            }
            if (committedTxnSet.contains(transaction)
                    || BlockchainTransactionPool.contains(transaction)) {
                return false;
            }
            Integer ownerBlockId = proposedTxnOwnerByEpoch
                    .computeIfAbsent(proposalBlock.getEpoch(), ignored -> new HashMap<>())
                    .get(transaction.getId());
            if (ownerBlockId != null && ownerBlockId != proposalBlock.getId()) {
                return false;
            }
        }
        return true;
    }

    private void registerProposalOwnership(ISSHotStuffBlock proposalBlock) {
        if (proposalBlock == null || proposalBlock.isDummy() || proposalBlock.getTransactions().isEmpty()) {
            return;
        }
        Map<Integer, Integer> epochOwnership = proposedTxnOwnerByEpoch.computeIfAbsent(
                proposalBlock.getEpoch(),
                ignored -> new HashMap<>()
        );
        for (Transaction transaction : proposalBlock.getTransactions()) {
            epochOwnership.putIfAbsent(transaction.getId(), proposalBlock.getId());
        }
    }

    private void observeAcceptedProposalForSegment(SegmentState state, ISSHotStuffBlock proposalBlock) {
        if (proposalBlock == null) {
            return;
        }
        if (proposalBlock.isTailDummy()) {
            // tail dummy 的职责只是给“该 segment 最后一个真实 slot”补固定深度，
            // 正常情况下补满 ISS_DUMMY_TAIL_LENGTH 个以后就不该继续无限追加。
            //
            // 之前这里写成 Math.max(dummyProposalCount, 1)：
            // 1. 第一个 tail dummy 后计数永远停在 1；
            // 2. peekProposalSlot() 看到计数始终小于 ISS_DUMMY_TAIL_LENGTH，就会一直继续出 dummy；
            // 3. 最终形成“真实 slot 已经提完，但某个 segment 还在疯狂补 dummy”的错误行为，
            //    进而制造海量 proposal / vote / ACK / block 对象，导致 60min 长跑内存膨胀。
            //
            // 这里改成真正的累加计数，并交给 needsAdditionalTailDummy() 严格限流。
            state.dummyProposalCount++;
            return;
        }
        int expectedSequenceNumber = state.currentHeadSequenceNumber();
        if (expectedSequenceNumber != proposalBlock.getSequenceNumber()) {
            // 这里只同步“当前正等待处理的 head slot”，避免乱序消息把本地 real slot 指针跳过。
            return;
        }
        SlotState slotState = state.slotStates.computeIfAbsent(proposalBlock.getSequenceNumber(), SlotState::new);
        if (proposalBlock.isTimeoutPlaceholder()) {
            slotState.timedOut = true;
            slotState.timeoutPlaceholderBlockId = proposalBlock.getId();
            logIssSlotEvent(
                    "TIMEOUT_PLACEHOLDER_PROPOSED",
                    state,
                    proposalBlock.getSequenceNumber(),
                    " Proposer:" + proposalBlock.getProposer().getNodeID()
                            + " BlockId:" + proposalBlock.getId()
            );
        } else {
            slotState.realProposalBlockId = proposalBlock.getId();
            if (slotState.initialProposedTransactions.isEmpty() && !proposalBlock.getTransactions().isEmpty()) {
                slotState.initialProposedTransactions.addAll(proposalBlock.getTransactions());
            }
            logIssSlotEvent(
                    "REAL_BATCH_PROPOSED",
                    state,
                    proposalBlock.getSequenceNumber(),
                    " Proposer:" + proposalBlock.getProposer().getNodeID()
                            + " BlockId:" + proposalBlock.getId()
                            + " TxnCount:" + proposalBlock.getTransactionCount()
            );
        }
        state.nextRealIndex++;
        state.bestEffortWaitStartTime = -1L;
    }

    private void markCommittedSlot(ISSHotStuffBlock committedBlock) {
        if (committedBlock == null || committedBlock.getSequenceNumber() <= 0 || committedBlock.isTailDummy()) {
            return;
        }
        SegmentState state = segmentState(committedBlock.getEpoch(), committedBlock.getSegmentId(), rootOf(committedBlock));
        SlotState slotState = state.slotStates.computeIfAbsent(committedBlock.getSequenceNumber(), SlotState::new);
        if (slotState.decided) {
            if (!Objects.equals(slotState.committedBlockId, committedBlock.getId())) {
                throw new IllegalStateException(
                        "ISS duplicate committed slot with different block: sequenceNumber="
                                + committedBlock.getSequenceNumber()
                                + " firstBlockId=" + slotState.committedBlockId
                                + " secondBlockId=" + committedBlock.getId()
                );
            }
            if (slotState.decidedAsTimeoutPlaceholder != committedBlock.isTimeoutPlaceholder()) {
                throw new IllegalStateException(
                        "ISS committed slot decided both as real batch and timeout placeholder: sequenceNumber="
                                + committedBlock.getSequenceNumber()
                                + " blockId=" + committedBlock.getId()
                );
            }
            return;
        }
        slotState.decided = true;
        slotState.committedBlockId = committedBlock.getId();
        slotState.decidedAsTimeoutPlaceholder = committedBlock.isTimeoutPlaceholder();
        state.committedSequenceNumbers.add(committedBlock.getSequenceNumber());
        logIssSlotEvent(
                committedBlock.isTimeoutPlaceholder() ? "TIMEOUT_PLACEHOLDER_COMMITTED" : "REAL_BATCH_COMMITTED",
                state,
                committedBlock.getSequenceNumber(),
                " BlockId:" + committedBlock.getId()
                        + " TxnCount:" + committedBlock.getTransactionCount()
        );
        if (slotState.decidedAsTimeoutPlaceholder && !slotState.initialProposedTransactions.isEmpty()) {
            // 不需要显式把交易“放回桶”：
            // rotating bucketization 下交易在 proposal 阶段本来就没有从 bucketQueues 删除，
            // 它们只是因为 proposedTxnOwnerByEpoch 在本 epoch 内被标记为“已经有人提过”而暂时不可重提。
            // 下一 epoch 开始后，旧 epoch 的 ownership 记录被清理，这些交易会自然回到可选状态。
        }
    }

    private void rememberTransactionInBucketQueue(Transaction transaction) {
        // TxnPool 已经是本节点唯一的 pending 集合；构块时按本地快照临时分桶，
        // 不再复制一份内容相同的持久化 bucket queue。
    }

    private void rememberTransactionsInBucketQueues(Collection<Transaction> transactions) {
        if (transactions == null || transactions.isEmpty()) {
            return;
        }
        for (Transaction transaction : transactions) {
            rememberTransactionInBucketQueue(transaction);
        }
    }

    private void removeTransactionsFromBucketQueues(Collection<Transaction> transactions) {
        // 无持久化 bucket queue，无需清理。
    }

    private int bucketOf(Transaction transaction) {
        if (transaction == null) {
            return -1;
        }
        // 当前工程没有独立 client-local sequence number，因此用全局唯一 Transaction.id 近似论文中的 request identity。
        return Math.floorMod(transaction.getId(), ISS_BUCKET_COUNT);
    }

    private Set<Integer> assignedBucketsForSegment(int epoch, int segmentId, List<Integer> leaders) {
        LinkedHashSet<Integer> assignedBuckets = new LinkedHashSet<>();
        if (leaders.isEmpty()) {
            return assignedBuckets;
        }
        int leaderCount = leaders.size();
        int segmentIndex = Math.floorMod(segmentId, leaderCount);
        // rotating bucketization：
        // epoch=0 时 bucket i 归 segment i mod leaderCount；
        // epoch 每增加 1，bucket owner 整体向后轮转 1 个 segment。
        for (int bucketId = 0; bucketId < ISS_BUCKET_COUNT; bucketId++) {
            int ownerSegmentIndex = Math.floorMod(bucketId + epoch, leaderCount);
            if (ownerSegmentIndex == segmentIndex) {
                assignedBuckets.add(bucketId);
            }
        }
        return assignedBuckets;
    }

    private boolean belongsToSegmentOwnedBuckets(SegmentState state, Transaction transaction) {
        return transaction != null && state.assignedBucketIds.contains(bucketOf(transaction));
    }

    private boolean isTransactionProposedInEpoch(int epoch, Transaction transaction) {
        if (transaction == null) {
            return false;
        }
        Map<Integer, Integer> epochOwnership = proposedTxnOwnerByEpoch.get(epoch);
        return epochOwnership != null && epochOwnership.containsKey(transaction.getId());
    }

    private void discardEpochProposalOwnershipBefore(int epoch) {
        proposedTxnOwnerByEpoch.keySet().removeIf(existingEpoch -> existingEpoch < epoch);
    }

    private void discardObsoleteSegmentsBefore(int epoch) {
        segments.entrySet().removeIf(entry -> entry.getValue().epoch < epoch);
    }

    private void discardEpochLaunchStatesBefore(int epoch) {
        epochLaunchStates.keySet().removeIf(existingEpoch -> existingEpoch < epoch);
    }

    private int currentMinimumActiveEpoch() {
        return epochForSequence(lastContiguousCommittedSequenceNumber + 1);
    }

    private EpochLaunchState epochLaunchState(int epoch) {
        return epochLaunchStates.computeIfAbsent(epoch, EpochLaunchState::new);
    }

    /**
     * 只有“真正通过交易广播路径到达本节点”的交易，才允许推动 epoch gate。
     *
     * 这里故意不看 proposal imported 交易：
     * - proposal imported 只说明“本节点为了安全验证某个 proposal，被动看到了这笔交易副本”；
     * - 它不能被误当成“本节点在上一轮结束后新积累出来的待处理交易”。
     */
    private void maybeWakeEpochGateOnRawTransaction(Transaction transaction) {
        if (!isBestEffortWaitMode() || transaction == null || !isNetPendingTransaction(transaction)) {
            return;
        }
        int currentEpoch = currentMinimumActiveEpoch();
        if (!isLocalEpochOwner(currentEpoch) || !isPreviousEpochLocallyCommitted(currentEpoch)) {
            return;
        }
        EpochLaunchState epochLaunchState = epochLaunchState(currentEpoch);
        if (epochLaunchState.launchTriggered || epochLaunchState.waitStartTime < 0) {
            return;
        }
        trackEpochGateTransactionIfWaiting(epochLaunchState, transaction);
        if (hasEpochLaunchTriggeringTransactions(currentEpoch)) {
            scheduleEpochLaunchCheck(currentEpoch, getCurrentTime());
        }
    }

    private TransactionObservationSource observationSourceOf(Transaction transaction) {
        if (transaction == null) {
            return null;
        }
        return pendingTransactionSources.get(transaction.getId());
    }

    /**
     * “净待处理交易”的定义：
     * 1. 当前仍在本节点 TxnPool；
     * 2. 尚未本地/leader-global commit，也未被 proposal claim；
     * 3. 来源必须是 RAW_ARRIVAL，而不是仅由 proposal 导入。
     */
    private boolean isNetPendingTransaction(Transaction transaction) {
        return transaction != null
                && TxnPool.contains(transaction)
                && !committedTxnSet.contains(transaction)
                && !lockedTxnPool.contains(transaction)
                && !globallyLockedTxnIds.contains(transaction.getId())
                && !BlockchainTransactionPool.contains(transaction)
                && observationSourceOf(transaction) == TransactionObservationSource.RAW_ARRIVAL;
    }

    private boolean isProposalImportedOnlyTransaction(Transaction transaction) {
        return transaction != null
                && TxnPool.contains(transaction)
                && !committedTxnSet.contains(transaction)
                && !BlockchainTransactionPool.contains(transaction)
                && observationSourceOf(transaction) == TransactionObservationSource.PROPOSAL_IMPORTED;
    }

    private List<Transaction> netPendingTransactionsSnapshot() {
        List<Transaction> transactions = new ArrayList<>();
        for (Transaction transaction : TxnPool) {
            if (isNetPendingTransaction(transaction)) {
                transactions.add(transaction);
            }
        }
        return transactions;
    }

    private int countNetPendingTransactions() {
        return netPendingTransactionsSnapshot().size();
    }

    protected int countProposalImportedTransactions() {
        int count = 0;
        for (Transaction transaction : TxnPool) {
            if (isProposalImportedOnlyTransaction(transaction)) {
                count++;
            }
        }
        return count;
    }

    private int countCurrentPackableTransactionsForLaunch(int epoch, int segmentId) {
        if (segmentId < 0) {
            return 0;
        }
        Set<Integer> ownedBuckets = assignedBucketsForSegment(epoch, segmentId, leaderIds());
        return countPackableTransactionsForBlock(
                transaction -> ownedBuckets.contains(bucketOf(transaction))
                        && !isTransactionProposedInEpoch(epoch, transaction)
        );
    }

    private int countGlobalLockedTransactionsForLaunch() {
        return globallyLockedTxnIds.size();
    }

    /**
     * BEST_EFFORT_WAIT 下，epoch gate 的等待状态必须先于门槛判断建立起来。
     *
     * 这样可以保证：
     * 1. “A 轮结束时刻”的交易池快照一定会被记录；
     * 2. 后续直到本节点真正启动 A+1 前，新收到的交易都能继续累计进同一份 gate 计数；
     * 3. 不会再出现“先用动态 packable 余量判断，导致快照根本来不及建立”的旧问题。
     */
    private void initializeEpochLaunchWaitStateIfNeeded(EpochLaunchState launchState) {
        if (launchState == null) {
            return;
        }
        if (launchState.waitStartTime < 0) {
            launchState.waitStartTime = getCurrentTime();
        }
        initializeEpochGateSnapshotIfNeeded(launchState);
    }

    /**
     * 建立 epoch gate snapshot。
     *
     * 这份快照的语义不是“当前这一瞬间还能立即 proposal 的未锁交易”，
     * 而是“本地确认 A 轮全部 commit 后，本节点真正收到且尚未最终提交的净待处理交易”。
     *
     * 特别注意：
     * - 不因为本地锁、全局锁而排除；
     * - 不因为同一 A+1 轮里其他 owner 已经更早 proposal / claim 而排除；
     * - 只剔除已经最终提交的交易。
     * - 仅因为 proposal 被动导入本地池的交易，不计入这份 gate snapshot。
     *
     * 这正是用户要求的 “A 轮结束快照 + 启动前新增交易” 语义。
     */
    private void initializeEpochGateSnapshotIfNeeded(EpochLaunchState launchState) {
        if (launchState == null || launchState.epochGateSnapshotInitialized) {
            return;
        }
        launchState.epochGateTxnIds.clear();
        launchState.epochGateTimeSensitiveTxnIds.clear();
        for (Transaction transaction : netPendingTransactionsSnapshot()) {
            trackEpochGateTransactionIfEligible(launchState, transaction);
        }
        launchState.epochGateSnapshotInitialized = true;
    }

    /**
     * 当节点已经进入某个 epoch 的 gate 等待期后，新收到的交易要继续累计进 gate 计数。
     *
     * 这里故意不去看 “该交易现在是否还能立即被 proposal 选中”，
     * 因为 epoch 开闸层与 segment 运行期的真实选交易层是两套不同语义：
     * - epoch gate 关心的是等待窗口内累计看到了多少交易；
     * - real proposal 关心的是当前 owned buckets / claim / ownership 过滤后实际能打哪些交易。
     */
    private void trackEpochGateTransactionIfWaiting(EpochLaunchState launchState, Transaction transaction) {
        if (launchState == null || launchState.launchTriggered || launchState.waitStartTime < 0) {
            return;
        }
        initializeEpochGateSnapshotIfNeeded(launchState);
        trackEpochGateTransactionIfEligible(launchState, transaction);
    }

    private void trackEpochGateTransactionIfEligible(EpochLaunchState launchState, Transaction transaction) {
        if (launchState == null || transaction == null) {
            return;
        }
        if (!isNetPendingTransaction(transaction)) {
            return;
        }
        if (!launchState.epochGateTxnIds.add(transaction.getId())) {
            return;
        }
        if (transaction.isTimeSensitive()) {
            launchState.epochGateTimeSensitiveTxnIds.add(transaction.getId());
        }
    }

    private boolean isLocalEpochOwner(int epoch) {
        return epoch >= 0 && localOwnerSegmentId() >= 0;
    }

    private int localOwnerSegmentId() {
        int leaderCount = leaderIds().size();
        if (this.nodeID < 1 || this.nodeID > leaderCount) {
            return -1;
        }
        return this.nodeID - 1;
    }

    private boolean isPreviousEpochLocallyCommitted(int nextEpoch) {
        if (nextEpoch <= 0) {
            return true;
        }
        int leaderCount = leaderIds().size();
        int previousEpochLastSequenceNumber = epochStartSequence(nextEpoch, leaderCount) - 1;
        return lastContiguousCommittedSequenceNumber >= previousEpochLastSequenceNumber;
    }

    private boolean shouldLaunchEpochImmediately(int epoch) {
        if (!isBestEffortWaitMode()) {
            return true;
        }
        if (hasEpochLaunchTriggeringTransactions(epoch)) {
            return true;
        }
        EpochLaunchState launchState = epochLaunchState(epoch);
        return launchState.waitStartTime >= 0
                && getCurrentTime() - launchState.waitStartTime >= BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME;
    }

    private boolean hasEpochLaunchTriggeringTransactions(int epoch) {
        if (!isBestEffortWaitMode()) {
            return true;
        }
        // 这里统计的不是“当前瞬间仍未上锁、且尚未被同轮 proposal 占用的动态剩余量”，
        // 而是“本地确认 A 轮全部 commit 后，到本节点真正启动 A+1 前累计看到的 gate 交易总量”。
        //
        // 因此同一 A+1 轮里，其他 owner leader 更早 proposal / lock / claim 的交易，
        // 不会再把晚启动 owner 的开闸计数扣掉。
        return countEpochGateTransactionsForEpoch(epoch)
                >= leaderIds().size() * BEST_EFFORT_WAIT_MIN_TRANSACTIONS
                || countEpochGateTimeSensitiveTransactionsForEpoch(epoch) >= leaderIds().size();
    }

    private int countEpochGateTransactionsForEpoch(int epoch) {
        EpochLaunchState launchState = epochLaunchState(epoch);
        if (!launchState.epochGateSnapshotInitialized) {
            return 0;
        }
        return launchState.epochGateTxnIds.size();
    }

    private int countEpochGateTimeSensitiveTransactionsForEpoch(int epoch) {
        EpochLaunchState launchState = epochLaunchState(epoch);
        if (!launchState.epochGateSnapshotInitialized) {
            return 0;
        }
        return launchState.epochGateTimeSensitiveTxnIds.size();
    }

    private String buildEpochLaunchReason(int epoch) {
        if (!isBestEffortWaitMode()) {
            return "LOCAL_COMMIT_READY";
        }
        if (countEpochGateTimeSensitiveTransactionsForEpoch(epoch) >= leaderIds().size()) {
            return "TIME_SENSITIVE_THRESHOLD_READY";
        }
        if (countEpochGateTransactionsForEpoch(epoch) >= leaderIds().size() * BEST_EFFORT_WAIT_MIN_TRANSACTIONS) {
            return "TRANSACTION_THRESHOLD_READY";
        }
        return "GST_MINUS_10S_TIMEOUT_READY";
    }

    private String buildEpochLaunchStatusDetails(int epoch) {
        int segmentId = localOwnerSegmentId();
        int netPendingTransactions = countNetPendingTransactions();
        int epochGateTransactions = countEpochGateTransactionsForEpoch(epoch);
        int timeSensitiveTransactions = countEpochGateTimeSensitiveTransactionsForEpoch(epoch);
        int currentPackableTransactions = countCurrentPackableTransactionsForLaunch(epoch, segmentId);
        int globalLockedTransactions = countGlobalLockedTransactionsForLaunch();
        int proposalImportedTransactions = countProposalImportedTransactions();
        int leaderCount = leaderIds().size();
        return " TxnPoolTxnCount:" + netPendingTransactions
                + " EpochGateTxnCount:" + epochGateTransactions
                + " TxnThreshold:" + (leaderCount * BEST_EFFORT_WAIT_MIN_TRANSACTIONS)
                + " TimeSensitiveTxnCount:" + timeSensitiveTransactions
                + " TimeSensitiveThreshold:" + leaderCount
                + " CurrentPackableTxnCount:" + currentPackableTransactions
                + " GlobalLockedTxnCount:" + globalLockedTransactions
                + " ProposalImportedTxnCount:" + proposalImportedTransactions;
    }

    private void scheduleEpochLaunchCheck(int epoch, long scheduledTime) {
        if (!isLocalEpochOwner(epoch)) {
            return;
        }
        EpochLaunchState launchState = epochLaunchState(epoch);
        if (launchState.launchTriggered) {
            return;
        }
        long targetTime = Math.max(getCurrentTime(), scheduledTime);
        if (launchState.nextScheduledCheckTime >= 0 && launchState.nextScheduledCheckTime <= targetTime) {
            return;
        }
        launchState.nextScheduledCheckTime = targetTime;
        putTaskAbsoluteTime(new ISSHotStuffStartEpochTask(this, epoch, targetTime), targetTime);
    }

    private void launchEpoch(int epoch, EpochLaunchState launchState, String reason) {
        if (launchState.launchTriggered) {
            return;
        }
        int segmentId = localOwnerSegmentId();
        if (segmentId < 0) {
            return;
        }
        long launchTime = getCurrentTime();
        if (launchState.waitStartTime >= 0L) {
            ISSProcessingRatioDiagnosisCollector.recordEpochGateSpan(
                    consensusTimeBreakdownProtocolLabel(),
                    this.getNodeID(),
                    launchState.waitStartTime,
                    launchTime
            );
        }
        launchState.launchTriggered = true;
        launchState.waitStartTime = -1L;
        launchState.nextScheduledCheckTime = -1L;
        launchState.waitingLogged = false;
        logIssEpochEvent(
                "EPOCH_LAUNCHED",
                epoch,
                " Segment:" + segmentId
                        + " Reason:" + reason
                        + buildEpochLaunchStatusDetails(epoch)
        );
        logIssEpochLaunchSummary(epoch);
        scheduleSegmentStartTask(segmentState(epoch, segmentId, sharedGenesis()), getCurrentTime(), false);
    }

    private void bootstrapEpochZero() {
        // genesis 目前只会由 Main 在第一个共识节点上调用一次；
        // 为了让“本地确定性的 epoch manager”在 epoch 0 也能工作，这里只负责把启动检查任务分发到所有 owner leader。
        for (Integer leaderId : leaderIds()) {
            ISSHotStuffEnd ownerLeader = (ISSHotStuffEnd) NODE_MAP.get(leaderId);
            if (ownerLeader == null) {
                continue;
            }
            putTaskAbsoluteTime(new ISSHotStuffStartEpochTask(ownerLeader, 0, getCurrentTime()), getCurrentTime());
        }
    }

    private boolean isEpochObsolete(int epoch) {
        return epoch < currentMinimumActiveEpoch();
    }

    /**
     * ISS 的 owner segment 在等待交易时，交易广播会很频繁地再次唤醒同一个 segment。
     * 如果每次都无条件 new 一个 StartSegmentTask，Timer.taskQueue 会被大量“同 epoch / 同 segment / 同节点”的重复任务灌满，
     * 最终即使连续前缀还能推进，也会先被任务对象本身拖进 OOM。
     *
     * 这里用一个节点本地、segment 级的“下一次已安排启动时间”做去重：
     * - 若已经安排了一个更早或相同时间的启动任务，则新的重复请求直接丢弃；
     * - 只有在当前已排任务真正执行到点后，才把占位清空。
     *
     * 这不会改变协议语义，因为同一时刻只要保留一个 start task，就足以让 owner/rescue leader 重新检查当前 head slot。
     */
    private void scheduleSegmentStartTask(SegmentState state, long scheduledTime, boolean allowEmptyBlock) {
        if (state == null) {
            return;
        }
        long targetTime = Math.max(getCurrentTime(), scheduledTime);
        if (state.nextScheduledSegmentStartTime >= 0
                && state.nextScheduledSegmentStartTime <= targetTime) {
            return;
        }
        state.nextScheduledSegmentStartTime = targetTime;
        putTaskAbsoluteTime(
                new ISSHotStuffStartSegmentTask(this, state.epoch, state.segmentId, targetTime, allowEmptyBlock),
                targetTime
        );
    }

    private void consumePendingSegmentStartTaskIfDue(SegmentState state) {
        if (state == null) {
            return;
        }
        if (state.nextScheduledSegmentStartTime >= 0
                && state.nextScheduledSegmentStartTime <= getCurrentTime()) {
            state.nextScheduledSegmentStartTime = -1L;
        }
    }

    private void logIssEpochEvent(String event, int epoch, String extraDetails) {
        if (!ENABLE_ISS_EPOCH_LOG) {
            return;
        }
        int segmentId = localOwnerSegmentId();
        if (segmentId < 0 && this.nodeID != 1) {
            return;
        }
        StringBuilder builder = new StringBuilder("ISS EpochEvent:")
                .append(event)
                .append(" Node:")
                .append(this.nodeID)
                .append(" Epoch:")
                .append(epoch)
                .append(" OwnerSegment:")
                .append(segmentId)
                .append(" LastContiguousCommittedSN:")
                .append(lastContiguousCommittedSequenceNumber)
                .append(" Time:")
                .append(getCurrentTime());
        if (extraDetails != null && !extraDetails.isBlank()) {
            builder.append(extraDetails);
        }
        String logLine = builder.toString();
        System.out.println(logLine);
        appendIssDebuggerLine(logLine);
    }

    /**
     * 输出一条更贴近“epoch 开始瞬间”的摘要。
     *
     * 这条日志是专门为了回答下面这类问题：
     * - 这一轮 epoch 到底是因为交易数达到阈值才启动，还是因为等待超时才启动？
     * - 启动时本节点 TxnPool 中有多少笔 RAW、未锁定且尚未 commit 的交易？
     *
     * 因此这里固定打印：
     * - Epoch
     * - Time
     * - 当前主节点序号（owner leader 的 nodeID）
     * - 当前主节点“净待处理交易数” TxnPoolTxnCount
     *
     * 另外顺手附带：
     * - 当前 epoch 的开闸累计交易数 EpochGateTxnCount
     * - 当前 owner segment 真正还能立即打包的数量 CurrentPackableTxnCount
     * - 当前全局 claim 锁住的交易数 GlobalLockedTxnCount
     * - 当前仅由 proposal 导入、尚未通过正常交易到达路径确认的数量 ProposalImportedTxnCount
     *
     * 这里故意不再重复打印 TxnThreshold / Reason：
     * - 这两项已经在现有 `ISS EpochEvent:EPOCH_LAUNCHED` 里完整保留；
     * - 新增摘要只保留“epoch 开始瞬间最核心的几项计数”，避免两条日志内容过度重叠。
     */
    private void logIssEpochLaunchSummary(int epoch) {
        if (!ENABLE_ISS_EPOCH_LOG) {
            return;
        }
        int segmentId = localOwnerSegmentId();
        if (segmentId < 0) {
            return;
        }
        int localTxnPoolTxnCount = countNetPendingTransactions();
        int epochGateTxnCount = countEpochGateTransactionsForEpoch(epoch);
        int currentPackableTxnCount = countCurrentPackableTransactionsForLaunch(epoch, segmentId);
        int globalLockedTxnCount = countGlobalLockedTransactionsForLaunch();
        int proposalImportedTxnCount = countProposalImportedTransactions();
        String logLine = new StringBuilder("ISS EpochLaunchSummary:")
                .append(" Epoch:").append(epoch)
                .append(" Time:").append(getCurrentTime())
                .append(" OwnerLeader:").append(this.nodeID)
                .append(" OwnerSegment:").append(segmentId)
                .append(" TxnPoolTxnCount:").append(localTxnPoolTxnCount)
                .append(" EpochGateTxnCount:").append(epochGateTxnCount)
                .append(" CurrentPackableTxnCount:").append(currentPackableTxnCount)
                .append(" GlobalLockedTxnCount:").append(globalLockedTxnCount)
                .append(" ProposalImportedTxnCount:").append(proposalImportedTxnCount)
                .toString();
        System.out.println(logLine);
        appendIssDebuggerLine(logLine);
        if (ISS_EPOCH_LAUNCH_SUMMARY_FILE != null) {
            ISS_EPOCH_LAUNCH_SUMMARY_FILE.println(new StringBuilder()
                    .append(epoch).append(",")
                    .append(getCurrentTime()).append(",")
                    .append(this.nodeID).append(",")
                    .append(segmentId).append(",")
                    .append(localTxnPoolTxnCount).append(",")
                    .append(epochGateTxnCount).append(",")
                    .append(currentPackableTxnCount).append(",")
                    .append(globalLockedTxnCount).append(",")
                    .append(proposalImportedTxnCount));
        }
    }

    private void logIssSlotEvent(String event, SegmentState state, int sequenceNumber, String extraDetails) {
        if (!ENABLE_ISS_SLOT_LOG || state == null) {
            return;
        }
        int rescueLeaderId = rescueLeaderId(state);
        // 为了避免 100 节点下所有副本都重复打印同一条 slot 事件，
        // 这里只让 node1、当前 segment owner、以及当前 rescue leader 三类节点输出。
        if (this.nodeID != 1
                && this.nodeID != state.segmentOwnerLeaderId
                && this.nodeID != rescueLeaderId) {
            return;
        }
        StringBuilder builder = new StringBuilder("ISS SlotEvent:")
                .append(event)
                .append(" Node:")
                .append(this.nodeID)
                .append(" Epoch:")
                .append(state.epoch)
                .append(" Segment:")
                .append(state.segmentId)
                .append(" Sequence:")
                .append(sequenceNumber)
                .append(" OwnerLeader:")
                .append(state.segmentOwnerLeaderId)
                .append(" RescueLeader:")
                .append(rescueLeaderId)
                .append(" Time:")
                .append(getCurrentTime());
        if (extraDetails != null && !extraDetails.isBlank()) {
            builder.append(extraDetails);
        }
        String logLine = builder.toString();
        System.out.println(logLine);
        appendIssDebuggerLine(logLine);
    }

    /**
     * rescue leader 在当前最小仿真器里不会像完整论文实现那样单独经历一整套 pacemaker/QC 同步消息，
     * 但 timeout placeholder 仍必须建立在“owner leader 已经看到的最新 highQC”之上，
     * 否则 ⊥ 只会挂在过旧父块后面，无法把同一条 segment 链继续向前补深。
     *
     * 因此这里做一个低风险补桥：
     * - 仅在 rescue leader 真正准备提 timeout placeholder 时；
     * - 从同 JVM 内 owner leader 的对应 SegmentState 拉取最新 highQC/lockedQC；
     * - 把那条父链注册到本地，再用它生成 ⊥ proposal。
     *
     * 这不是改协议外部接口，而是给当前简化仿真补上“recovery proposer 继承最新 QC”的必要状态同步。
     */
    private void syncRecoveryProposalStateFromOwner(SegmentState state, int sequenceNumber) {
        if (state == null || this.nodeID != rescueLeaderId(state) || this.nodeID == state.segmentOwnerLeaderId) {
            return;
        }
        ISSHotStuffEnd ownerLeader = (ISSHotStuffEnd) NODE_MAP.get(state.segmentOwnerLeaderId);
        if (ownerLeader == null) {
            return;
        }
        SegmentState ownerState = ownerLeader.segments.get(segmentKey(state.epoch, state.segmentId));
        if (ownerState == null || ownerState.highQC == null) {
            return;
        }
        registerKnownBlock(state, ownerState.highQC.getCertifiedBlock());
        state.quorumCertificates.putIfAbsent(
                ownerState.highQC.getCertifiedBlock().getId(),
                ownerState.highQC
        );
        adoptQC(state, ownerState.highQC);
        if (ownerState.lockedQC != null
                && (state.lockedQC == null || ownerState.lockedQC.getView() > state.lockedQC.getView())) {
            state.lockedQC = ownerState.lockedQC;
        }
        state.currentView = Math.max(state.currentView, ownerState.currentView);
        logIssSlotEvent(
                "TIMEOUT_RECOVERY_SYNC",
                state,
                sequenceNumber,
                " SyncedHighQCView:" + ownerState.highQC.getView()
                        + " SyncedParentBlock:" + ownerState.highQC.getCertifiedBlock().getId()
        );
    }

    private void assertContiguousCommitConsistency(ISSHotStuffBlock committedBlock) {
        if (this.nodeID != 1) {
            return;
        }
        int sequenceNumber = committedBlock.getSequenceNumber();
        Integer firstBlockId = committedSequenceToBlockId.putIfAbsent(sequenceNumber, committedBlock.getId());
        if (firstBlockId != null && firstBlockId != committedBlock.getId()) {
            throw new IllegalStateException(
                    "ISS contiguous delivery reused sequenceNumber with different block: sequenceNumber="
                            + sequenceNumber
                            + " firstBlockId=" + firstBlockId
                            + " secondBlockId=" + committedBlock.getId()
            );
        }
        for (Transaction transaction : committedBlock.getTransactions()) {
            if (transaction == null) {
                continue;
            }
            Integer firstSequenceNumber = committedTxnIdToSequenceNumber.putIfAbsent(transaction.getId(), sequenceNumber);
            if (firstSequenceNumber != null && firstSequenceNumber != sequenceNumber) {
                Integer firstCommittedBlockId = committedSequenceToBlockId.get(firstSequenceNumber);
                throw new IllegalStateException(
                        "ISS contiguous delivery committed the same transaction twice: transactionId="
                                + transaction.getId()
                                + " firstSequenceNumber=" + firstSequenceNumber
                                + " firstBlockId=" + (firstCommittedBlockId == null ? -1 : firstCommittedBlockId)
                                + " secondSequenceNumber=" + sequenceNumber
                                + " secondBlockId=" + committedBlock.getId()
                );
            }
        }
    }

    private void maybeDumpIssStateSummaryIfDue(String reason) {
        // 当 commit / epoch 日志都被显式关闭时，说明当前运行目标不是做过程日志排查，
        // 而是尽量压低高负载长跑的 I/O 干扰。
        // 此时周期 StateSummary 也一并跳过，避免 20 倍流量下继续频繁 println + flush。
        if (!ENABLE_HOTSTUFF_LOG && !ENABLE_ISS_EPOCH_LOG) {
            return;
        }
        if (this.nodeID != 1) {
            return;
        }
        while (getCurrentTime() >= nextStateSummaryTime) {
            dumpIssStateSummary(reason + "_T" + nextStateSummaryTime);
            nextStateSummaryTime += ISS_STATE_SUMMARY_INTERVAL;
        }
    }

    public void dumpIssStateSummary(String reason) {
        if (!ENABLE_HOTSTUFF_LOG && !ENABLE_ISS_EPOCH_LOG) {
            return;
        }
        if (this.nodeID != 1) {
            return;
        }
        int segmentCount = segments.size();
        int minEpoch = Integer.MAX_VALUE;
        int maxEpoch = Integer.MIN_VALUE;
        int totalSlotStates = 0;
        int totalKnownBlocks = 0;
        int totalVoteCollectors = 0;
        int totalQuorumCertificates = 0;
        int totalProposedViews = 0;
        int totalCertifiedViews = 0;
        for (SegmentState state : segments.values()) {
            minEpoch = Math.min(minEpoch, state.epoch);
            maxEpoch = Math.max(maxEpoch, state.epoch);
            totalSlotStates += state.slotStates.size();
            totalKnownBlocks += state.knownBlocks.size();
            totalVoteCollectors += state.voteCollectors.size();
            totalQuorumCertificates += state.quorumCertificates.size();
            totalProposedViews += state.proposedViews.size();
            totalCertifiedViews += state.certifiedViews.size();
        }
        if (segmentCount == 0) {
            minEpoch = -1;
            maxEpoch = -1;
        }

        int proposedTxnOwnerCount = 0;
        for (Map<Integer, Integer> epochOwnership : proposedTxnOwnerByEpoch.values()) {
            proposedTxnOwnerCount += epochOwnership.size();
        }

        Set<Integer> bucketQueueTxnIds = new HashSet<>();
        for (LinkedHashMap<Integer, Transaction> bucketQueue : bucketQueues.values()) {
            bucketQueueTxnIds.addAll(bucketQueue.keySet());
        }
        Set<Integer> localTxnPoolIds = TxnPool.stream()
                .map(Transaction::getId)
                .collect(Collectors.toSet());
        Set<Integer> localLockedTxnIds = lockedTxnPool.stream()
                .map(Transaction::getId)
                .collect(Collectors.toSet());
        Set<Integer> globalLockedTxnIds = new HashSet<>(globallyLockedTxnIds);
        Set<Integer> globalPendingProposalTxnIds = new HashSet<>();
        for (Set<Integer> transactionIds : globalBlockLockedTransactionIds.values()) {
            globalPendingProposalTxnIds.addAll(transactionIds);
        }

        String summary = "ISS StateSummary Reason:" + reason
                + " Time:" + getCurrentTime()
                + " LastContiguousCommittedSN:" + lastContiguousCommittedSequenceNumber
                + " Segments:" + segmentCount
                + " SegmentEpochMin:" + minEpoch
                + " SegmentEpochMax:" + maxEpoch
                + " SlotStates:" + totalSlotStates
                + " KnownBlocks:" + totalKnownBlocks
                + " VoteCollectors:" + totalVoteCollectors
                + " QuorumCertificates:" + totalQuorumCertificates
                + " ProposedViews:" + totalProposedViews
                + " CertifiedViews:" + totalCertifiedViews
                + " CommittedLog:" + committedLog.size()
                + " ProposedTxnOwners:" + proposedTxnOwnerCount
                + " BucketQueueTxnIds:" + bucketQueueTxnIds.size()
                + " LocalTxnPoolTxnIds:" + localTxnPoolIds.size()
                + " LocalPackableTxnIds:" + countPackableTransactionsForBlock()
                + " LocalCommittedTxnIds:" + committedTxnSet.size()
                + " LocalLockedTxnIds:" + localLockedTxnIds.size()
                + " ProposalImportedTxnIds:" + countProposalImportedTransactions()
                + " GlobalCommittedTxnIds:" + BlockchainTransactionPool.size()
                + " GlobalLockedTxnIds:" + globalLockedTxnIds.size()
                + " GlobalPendingProposalBlocks:" + globalBlockLockedTransactionIds.size()
                + " GlobalPendingProposalTxnIds:" + globalPendingProposalTxnIds.size();
        System.out.println(summary);
        appendIssDebuggerLine(summary);
        flushIssProgressOutputs();
    }

    /**
     * ISS 长跑默认不再为每条 epoch/slot 日志立即 flush：
     * 1. 逐条 flush 在 100 节点下会明显拉低推进速度；
     * 2. stop/abort 已由 Main 在关键路径强制 flush；
     * 3. 这里把“周期心跳 / epoch 边界摘要”作为批量落盘点即可兼顾可观测性与吞吐。
     */
    private void appendIssDebuggerLine(String line) {
        if (DEBUGGER_TEXT_FILE != null) {
            DEBUGGER_TEXT_FILE.println(line);
        }
    }

    /**
     * ISS 的持续进度输出主要是两类：
     * - DEBUGGER 文本里的 epoch/心跳摘要；
     * - HotStuffCommitSummary*.csv 里的 Height,Time,TxnCount,Epoch（ISS）/ Height,Time,TxnCount（HotStuff）。
     *
     * 为了避免每条 commit 都刷盘，这里只在“周期摘要”或“完整 epoch 前缀推进”这类稳定节点统一 flush。
     */
    private void flushIssProgressOutputs() {
        if (DEBUGGER_TEXT_FILE != null) {
            DEBUGGER_TEXT_FILE.flush();
        }
        if (HOTSTUFF_COMMIT_SUMMARY_FILE != null) {
            HOTSTUFF_COMMIT_SUMMARY_FILE.flush();
        }
        if (ISS_EPOCH_LAUNCH_SUMMARY_FILE != null) {
            ISS_EPOCH_LAUNCH_SUMMARY_FILE.flush();
        }
    }

    private Set<Integer> uniqueTransactionIds(Collection<Transaction> transactions) {
        Set<Integer> transactionIds = new HashSet<>();
        if (transactions == null) {
            return transactionIds;
        }
        for (Transaction transaction : transactions) {
            if (transaction != null) {
                transactionIds.add(transaction.getId());
            }
        }
        return transactionIds;
    }

    private Set<Integer> uniqueTransactionIdsFromGroups(Collection<Set<Transaction>> groupedTransactions) {
        Set<Integer> transactionIds = new HashSet<>();
        if (groupedTransactions == null) {
            return transactionIds;
        }
        for (Set<Transaction> transactions : groupedTransactions) {
            transactionIds.addAll(uniqueTransactionIds(transactions));
        }
        return transactionIds;
    }

    private int debugBucketIdForProposal(SegmentState state, Set<Transaction> selectedTransactions) {
        if (selectedTransactions == null || selectedTransactions.isEmpty()) {
            return state.primaryAssignedBucketId();
        }
        Iterator<Transaction> iterator = selectedTransactions.iterator();
        int firstBucketId = bucketOf(iterator.next());
        while (iterator.hasNext()) {
            if (bucketOf(iterator.next()) != firstBucketId) {
                // 当一个 block 混合了多个 owned bucket 的交易时，用 -1 表示“多 bucket 混合”，避免误以为该字段仍是权威 bucket。
                return -1;
            }
        }
        return firstBucketId;
    }

    private int proposerNodeIdForSlot(SegmentState state, ProposalSlot slot) {
        if (slot.isTimeoutPlaceholder()) {
            SlotState slotState = state.slotStates.computeIfAbsent(slot.sequenceNumber, SlotState::new);
            if (slotState.recoveryLeaderId < 0) {
                slotState.recoveryLeaderId = rescueLeaderId(state);
            }
            return slotState.recoveryLeaderId;
        }
        return state.segmentOwnerLeaderId;
    }

    private int rescueLeaderId(SegmentState state) {
        if (state.leaders.size() <= 1) {
            return state.segmentOwnerLeaderId;
        }
        int rescueIndex = Math.floorMod(state.segmentIndex + 1, state.leaders.size());
        return state.leaders.get(rescueIndex);
    }

    private SegmentState segmentState(int epoch, int segmentId, ISSHotStuffBlock rootBlock) {
        String key = segmentKey(epoch, segmentId);
        SegmentState state = segments.get(key);
        if (state != null) {
            return state;
        }
        SegmentState created = new SegmentState(epoch, segmentId, rootBlock, leaderIds());
        registerKnownBlock(created, rootBlock);
        segments.put(key, created);
        return created;
    }

    private ISSHotStuffBlock sharedGenesis() {
        if (sharedGenesisBlock == null) {
            sharedGenesisBlock = (ISSHotStuffBlock) this.consensusAlgo.genesisBlock();
            registerConsensusBlock(sharedGenesisBlock);
        }
        return sharedGenesisBlock;
    }

    private ISSHotStuffBlock rootOf(ISSHotStuffBlock block) {
        ISSHotStuffBlock current = block;
        while (current != null && current.getParent() != null) {
            current = current.getParent();
        }
        return current == null ? sharedGenesis() : current;
    }

    private List<Integer> leaderIds() {
        int leaderCount = ISS_PARALLEL_LEADER_COUNT;
        List<Integer> leaders = new ArrayList<>();
        for (int nodeId = 1; nodeId <= leaderCount; nodeId++) {
            leaders.add(nodeId);
        }
        return leaders;
    }

    private int epochStartSequence(int epoch, int leaderCount) {
        return epoch * leaderCount * ISS_SEGMENT_SIZE + 1;
    }

    private int epochForSequence(int sequenceNumber) {
        if (sequenceNumber <= 0) {
            return 0;
        }
        int leaderCount = leaderIds().size();
        return (sequenceNumber - 1) / (leaderCount * ISS_SEGMENT_SIZE);
    }

    private String segmentKey(int epoch, int segmentId) {
        return epoch + ":" + segmentId;
    }

    private void printLeaderCommitHeight(
            SegmentState state,
            ISSHotStuffBlock committedBlock,
            ISSHotStuffBlock proposalBlock,
            long consensusTime
    ) {
        if (!ENABLE_HOTSTUFF_LOG || this.nodeID != state.segmentOwnerLeaderId || !printedCommitSequences.add(committedBlock.getSequenceNumber())) {
            return;
        }
        System.out.println(new StringBuilder(ISS_HOTSTUFF_LOG_PREFIX)
                .append(" Commit SN:")
                .append(committedBlock.getSequenceNumber())
                .append(" Segment:")
                .append(state.segmentId)
                .append(" Epoch:")
                .append(state.epoch)
                .append(" View:")
                .append(proposalBlock.getView())
                .append(" OwnerLeader:")
                .append(state.segmentOwnerLeaderId)
                .append(" RescuePlaceholder:")
                .append(committedBlock.isTimeoutPlaceholder())
                .append(" Block:")
                .append(committedBlock.getId())
                .append(" Time:")
                .append(getCurrentTime())
                .append(" ConsensusTime:")
                .append(consensusTime));
    }

    /**
     * 每个 SegmentState 对应 ISS 论文中的一个 segment/orderer instance。
     * 它继承父类 HotStuff 的公共状态骨架，并在其上附加 ISS 特有的 epoch/segment/SN/bucket 编排字段。
     */
    private class SegmentState extends HotStuffCoreState {
        private final int epoch;
        private final int segmentId;
        // segmentOwnerLeaderId 是该 segment 在当前实现里的固定真实 batch owner；
        // rotating bucketization 的真实请求只允许它从自己当前拥有的 bucket 中选取。
        private final int segmentOwnerLeaderId;
        private final List<Integer> leaders;
        private final Set<Integer> assignedBucketIds;
        private final int segmentIndex;
        private final int leaderCount;
        private final int realLength;
        private final ISSHotStuffBlock rootBlock;

        // 每个 real sequence slot 都有独立的超时/占位/提交状态。
        private final Map<Integer, SlotState> slotStates = new HashMap<>();
        private final Set<Integer> committedSequenceNumbers = new HashSet<>();
        // blockId -> dummy proposal 开始广播时刻，用于测量“广播 dummy 到 dummy QC 完成”的端到端跨度。
        private final Map<Integer, Long> tailDummyBroadcastStartTimes = new HashMap<>();
        // blockId -> 当前 segment 内第几个 tail dummy（严格为 1..ISS_DUMMY_TAIL_LENGTH）。
        private final Map<Integer, Integer> tailDummyIndexes = new HashMap<>();

        // 以下字段只服务根因诊断，不参与 proposal/commit 条件，也不会改变 segment 状态机。
        private long diagnosisSegmentStartTime = -1L;
        private long diagnosisFinalTailQcTime = -1L;
        private boolean diagnosisSegmentCommitReadyRecorded = false;

        private int nextRealIndex = 0;
        private int dummyProposalCount = 0;
        // 节点本地的 segment 启动任务去重占位。
        // ISS 在等待交易时会频繁收到“再试一次 startSegment”的唤醒请求，
        // 这里记录最早已安排的启动时间，避免 Timer 队列被重复 StartSegmentTask 挤爆。
        private long nextScheduledSegmentStartTime = -1L;
        // 这里只表示“epoch 已经开闸后，当前 head slot 还在等本 bucket 的第一笔可打包交易”；
        // 它不再承担整轮 BEST_EFFORT_WAIT 的门槛语义，整轮门槛已经提升到 EpochLaunchState。
        private long bestEffortWaitStartTime = -1L;

        private SegmentState(int epoch, int segmentId, ISSHotStuffBlock rootBlock, List<Integer> leaders) {
            this.epoch = epoch;
            this.segmentId = segmentId;
            this.leaders = new ArrayList<>(leaders);
            this.leaderCount = leaders.size();
            this.segmentIndex = Math.floorMod(segmentId, leaders.size());
            this.segmentOwnerLeaderId = leaders.get(segmentIndex);
            this.assignedBucketIds = assignedBucketsForSegment(epoch, segmentId, leaders);
            this.rootBlock = rootBlock;
            this.realLength = computeRealLength();
            QuorumCertificate genesisQC = new QuorumCertificate(rootBlock, 0L, Collections.singleton(segmentOwnerLeaderId));
            this.highQC = genesisQC;
            this.lockedQC = genesisQC;
            this.quorumCertificates.put(rootBlock.getId(), genesisQC);
            this.currentView = 1L;
        }

        private int computeRealLength() {
            int count = 0;
            for (int index = 0; index < ISS_SEGMENT_SIZE; index++) {
                if (sequenceNumberForRealIndex(index) <= getEffectiveBlockStopHeightLimit()) {
                    count++;
                }
            }
            return count;
        }

        private int sequenceNumberForRealIndex(int realIndex) {
            return epoch * leaderCount * ISS_SEGMENT_SIZE + segmentIndex + 1 + realIndex * leaderCount;
        }

        private int currentHeadSequenceNumber() {
            if (nextRealIndex >= realLength) {
                return -1;
            }
            return sequenceNumberForRealIndex(nextRealIndex);
        }

        private int lastRealSequenceNumber() {
            return sequenceNumberForRealIndex(realLength - 1);
        }

        /**
         * 是否还需要继续为当前 segment 追加 tail dummy。
         *
         * 这里必须只看“tail dummy 是否已经补满固定深度”，而不能再把
         * “还有真实块尚未 commit” 当成继续补 dummy 的条件。
         *
         * 原因：
         * 1. ISS 的 tail dummy 只是为了给最后一个真实 slot 补 3-chain 深度；
         * 2. 这个深度是固定的，补满 `ISS_DUMMY_TAIL_LENGTH` 个就够了；
         * 3. 如果把“真实块尚未 commit”继续当成条件，segment 就会在等待其它 segment /
         *    全局连续前缀推进期间无上限地一直补 dummy，造成块对象和网络任务爆炸式增长。
         */
        private boolean needsAdditionalTailDummy() {
            return dummyProposalCount < ISS_DUMMY_TAIL_LENGTH;
        }

        private int primaryAssignedBucketId() {
            if (assignedBucketIds.isEmpty()) {
                return -1;
            }
            return assignedBucketIds.iterator().next();
        }
    }

    /**
     * 当前待处理交易在本节点的来源分类。
     *
     * 这里不追求记录所有历史，而只关心“当前 transactionId 为什么会进入本 owner 的来源台账”：
     * - RAW_ARRIVAL：真实通过正常交易广播路径到达；
     * - PROPOSAL_IMPORTED：只是因为观察到 proposal / proposal-chain 才被动导入。
     */
    private enum TransactionObservationSource {
        RAW_ARRIVAL,
        PROPOSAL_IMPORTED
    }

    /**
     * EpochLaunchState 只服务于 ISS 的本地 epoch manager。
     *
     * 它和 SegmentState 的区别是：
     * 1. SegmentState 关心的是“某个已启动 segment 当前 slot 怎么继续推进”；
     * 2. EpochLaunchState 关心的是“下一轮 epoch 什么时候允许开闸”。
     *
     * 这样 BEST_EFFORT_WAIT 的整轮等待门槛就不会再和单 slot 的 timeout/⊥ 运行时逻辑混在一起。
     */
    private static class EpochLaunchState {
        private final int epoch;
        private long waitStartTime = -1L;
        private long nextScheduledCheckTime = -1L;
        private boolean launchTriggered = false;
        private boolean waitingLogged = false;
        /**
         * epochGateTxnIds / epochGateTimeSensitiveTxnIds 只服务于 “epoch 什么时候允许开闸” 这一层。
         *
         * 语义固定为：
         * 1. 当本节点首次确认 “A 轮已经全部 commit” 并准备等待 A+1 开闸时，
         *    先把当时本节点已经真实收到、且尚未最终提交的净待处理交易做成一份 snapshot；
         * 2. 在本节点真正启动 A+1 前，新收到的真实交易继续追加进这份 snapshot；
         * 3. 同一 A+1 轮里，其他 owner 更早 proposal / lock / claim 的交易，不会再从这里扣掉；
         * 4. segment 启动之后，真实 proposal 仍走各自 bucket / ownership / claim 逻辑，
         *    这两组集合不参与“当前这一刻究竟能打哪些交易”的判断。
         *
         * 换句话说，它们回答的是“等待窗口里一共累计看到了多少可以用于 A+1 开闸的交易”，
         * 而不是“当前剩余多少未锁交易还能立刻被打进 proposal”。
         */
        private final Set<Integer> epochGateTxnIds = new HashSet<>();
        private final Set<Integer> epochGateTimeSensitiveTxnIds = new HashSet<>();
        private boolean epochGateSnapshotInitialized = false;

        private EpochLaunchState(int epoch) {
            this.epoch = epoch;
        }
    }

    /**
     * ProposalSlot 表示下一次 proposal 要处理的逻辑位置。
     * 当前实现区分三类：
     * 1. 真实请求 slot：允许打包本 segment 当前 bucket 的交易；
     * 2. timeout placeholder：同一个真实 SN 最终由 ⊥ 占位；
     * 3. tail dummy：纯粹为了补 3-chain 深度，不属于真实日志槽位。
     */
    private static class ProposalSlot {
        private final int sequenceNumber;
        private final boolean tailDummy;
        private final boolean timeoutPlaceholder;

        private ProposalSlot(int sequenceNumber, boolean tailDummy, boolean timeoutPlaceholder) {
            this.sequenceNumber = sequenceNumber;
            this.tailDummy = tailDummy;
            this.timeoutPlaceholder = timeoutPlaceholder;
        }

        private static ProposalSlot realRequestSlot(int sequenceNumber) {
            return new ProposalSlot(sequenceNumber, false, false);
        }

        private static ProposalSlot timeoutPlaceholder(int sequenceNumber) {
            return new ProposalSlot(sequenceNumber, false, true);
        }

        private static ProposalSlot tailDummy(int sequenceNumber) {
            return new ProposalSlot(sequenceNumber, true, false);
        }

        private boolean isRealRequestSlot() {
            return !tailDummy && !timeoutPlaceholder;
        }

        private boolean isTailDummy() {
            return tailDummy;
        }

        private boolean isTimeoutPlaceholder() {
            return timeoutPlaceholder;
        }
    }

    /**
     * SlotState 记录单个真实 sequence slot 的生命周期。
     */
    private static class SlotState {
        private final int sequenceNumber;
        private final Set<Transaction> initialProposedTransactions = new LinkedHashSet<>();

        private Integer realProposalBlockId;
        private Integer timeoutPlaceholderBlockId;
        private Integer committedBlockId;
        private int recoveryLeaderId = -1;
        // 记录当前 real slot 的 progress-timeout 截止时刻。
        // 它的意义不是替代独立 timeout task，而是让 owner leader 在“本地已经超时但 ⊥ proposal 还在路上”时，
        // 也能马上停止继续为同一个 slot 提真实 batch。
        private long progressTimeoutAt = -1L;

        private boolean timedOut = false;
        private boolean progressTimeoutScheduled = false;
        private boolean decided = false;
        private boolean decidedAsTimeoutPlaceholder = false;

        private SlotState(int sequenceNumber) {
            this.sequenceNumber = sequenceNumber;
        }
    }
}
