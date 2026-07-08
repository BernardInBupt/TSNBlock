package TSNBlock.node.node;

import TSNBlock.node.structure.HotStuffBlock;
import TSNBlock.node.structure.ISSHotStuffBlock;
import TSNBlock.node.structure.QuorumCertificate;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.ISSHotStuffProposalTask;
import TSNBlock.node.task.ISSHotStuffSegmentTimeoutTask;
import TSNBlock.node.task.ISSHotStuffStartSegmentTask;
import TSNBlock.node.task.ISSHotStuffVoteTask;

import java.util.*;

import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;
import static TSNBlock.simulator.Main.HOTSTUFF_COMMIT_SUMMARY_FILE;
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
    // 防止同一 epoch 被节点 1 反复启动，避免重复 proposal 风暴。
    private final Set<Integer> scheduledEpochs = new HashSet<>();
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
        // ISS-HotStuff 也按全节点 segment leader set 运行，不使用 PBFT 的候选节点标记。
        super(nodeID, numConnection, regionID, routingTableName, consensusAlgoName);
    }

    @Override
    public void reset() {
        super.reset();
        segments.clear();
        committedLog.clear();
        scheduledEpochs.clear();
        printedCommitSequences.clear();
        bucketQueues.clear();
        proposedTxnOwnerByEpoch.clear();
        committedSequenceToBlockId.clear();
        committedTxnIdToSequenceNumber.clear();
        lastContiguousCommittedSequenceNumber = 0;
        nextStateSummaryTime = ISS_STATE_SUMMARY_INTERVAL;
        if (this.nodeID == 1) {
            sharedGenesisBlock = null;
        }
    }

    @Override
    protected void onTransactionAccepted(Transaction transaction) {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        rememberTransactionInBucketQueue(transaction);
        if (!isBestEffortLikeMode()) {
            return;
        }
        // 只唤醒“当前 epoch 里真正拥有该 bucket 的那个 segment owner”，避免像旧逻辑那样多个等待中的 segment 被同一交易同时唤醒。
        int currentEpoch = epochForSequence(lastContiguousCommittedSequenceNumber + 1);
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
    public void genesisBlock() {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        if (MESSAGESCHEDULEDMODE) {
            throw new UnsupportedOperationException("ISS-HotStuff first version does not support MESSAGESCHEDULEDMODE");
        }
        // 入口节点创建共享 genesis，各 segment leader 后续都从同一个 root 开始扩展。
        ISSHotStuffBlock genesis = (ISSHotStuffBlock) this.consensusAlgo.genesisBlock();
        sharedGenesisBlock = genesis;
        registerConsensusBlock(genesis);
        scheduleEpoch(0);
    }

    @Override
    public void nextBlock() {
        maybeDumpIssStateSummaryIfDue("HEARTBEAT");
        if (MESSAGESCHEDULEDMODE) {
            throw new UnsupportedOperationException("ISS-HotStuff first version does not support MESSAGESCHEDULEDMODE");
        }
        scheduleEpoch(epochForSequence(lastContiguousCommittedSequenceNumber + 1));
    }

    @Override
    public int getConsensusProgressIndex() {
        // ISS-HotStuff 对外暴露的实验“高度”应是连续交付的全局 SN，而不是任意一条 segment 的局部链高。
        return lastContiguousCommittedSequenceNumber;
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
        ProposalSlot slot = peekProposalSlot(state);
        if (slot == null) {
            return;
        }
        if (this.nodeID != proposerNodeIdForSlot(state, slot)) {
            return;
        }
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
        if (slotState.recoveryLeaderId < 0) {
            slotState.recoveryLeaderId = rescueLeaderId(state);
        }
        ISSHotStuffEnd rescueLeader = (ISSHotStuffEnd) NODE_MAP.get(slotState.recoveryLeaderId);
        putTaskAbsoluteTime(
                new ISSHotStuffStartSegmentTask(rescueLeader, epoch, segmentId, getCurrentTime()),
                getCurrentTime()
        );
    }

    private void scheduleEpoch(int epoch) {
        if (epoch < 0 || isEpochObsolete(epoch) || !scheduledEpochs.add(epoch)) {
            return;
        }
        List<Integer> leaders = leaderIds();
        int epochStart = epochStartSequence(epoch, leaders.size());
        if (epochStart > getEffectiveBlockStopHeightLimit()) {
            return;
        }
        // 一个 epoch 内每个 leader 对应一个 segment，这些 segment 在同一时间并行启动。
        for (int segmentId = 0; segmentId < leaders.size(); segmentId++) {
            int ownerLeaderId = leaders.get(segmentId);
            ISSHotStuffEnd ownerLeader = (ISSHotStuffEnd) NODE_MAP.get(ownerLeaderId);
            putTaskAbsoluteTime(
                    new ISSHotStuffStartSegmentTask(ownerLeader, epoch, segmentId, getCurrentTime()),
                    getCurrentTime()
            );
        }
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

        ISSHotStuffBlock parent = state.highQC == null
                ? state.rootBlock
                : (ISSHotStuffBlock) state.highQC.getCertifiedBlock();
        long view = parent == null ? 1L : parent.getView() + 1;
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

        Set<Transaction> selectedTransactions;
        if (slot.isTailDummy() || slot.isTimeoutPlaceholder()) {
            selectedTransactions = Collections.emptySet();
        } else {
            selectedTransactions = selectTransactionsForBuckets(state);
        }
        rememberTransactionsInBucketQueues(selectedTransactions);

        ISSHotStuffBlock proposalBlock = new ISSHotStuffBlock(
                parent,
                this,
                getCurrentTime(),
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
        processProposalJustify(state, proposalBlock);
        tryCommit(state, proposalBlock);
        broadcastProposal(state, proposalBlock);
        onProposalAcceptedLocally(state, proposalBlock);
    }

    private ProposalSlot peekProposalSlot(SegmentState state) {
        if (state.realLength > 0 && state.nextRealIndex < state.realLength) {
            int sequenceNumber = state.sequenceNumberForRealIndex(state.nextRealIndex);
            SlotState slotState = state.slotStates.computeIfAbsent(sequenceNumber, SlotState::new);
            if (slotState.timedOut && slotState.timeoutPlaceholderBlockId == null && slotState.realProposalBlockId == null) {
                // 该真实 slot 已经放弃继续等待真实 batch，后续 leader 只允许提 ⊥。
                return ProposalSlot.timeoutPlaceholder(sequenceNumber);
            }
            return ProposalSlot.realRequestSlot(sequenceNumber);
        }
        if (!state.hasUncommittedRealBlocks()) {
            return null;
        }
        // 所有真实 slot 都已至少被 proposal 一次后，继续补 tail dummy 来满足 3-chain 提交深度。
        return ProposalSlot.tailDummy(state.lastRealSequenceNumber());
    }

    private boolean shouldStartBestEffortSegmentBlock(SegmentState state, ProposalSlot slot, boolean allowEmptyBlock) {
        if (!isBestEffortLikeMode()) {
            return true;
        }
        if (!slot.isRealRequestSlot()) {
            return true;
        }
        if (hasBestEffortTriggeringTransactionsForSegment(state)) {
            state.bestEffortWaitStartTime = -1L;
            return true;
        }
        long currentTime = getCurrentTime();
        boolean fallbackTaskStillValid = allowEmptyBlock && state.bestEffortWaitStartTime >= 0;
        if (state.bestEffortWaitStartTime < 0) {
            state.bestEffortWaitStartTime = currentTime;
        }
        SlotState slotState = state.slotStates.computeIfAbsent(slot.sequenceNumber, SlotState::new);
        if (hasAnyPackableTransactionsForSegment(state)) {
            scheduleSlotProgressTimeoutIfNeeded(state, slotState, slot.sequenceNumber);
        }
        if (fallbackTaskStillValid
                || currentTime - state.bestEffortWaitStartTime >= BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME) {
            // BEST_EFFORT_WAIT 的 50s 兜底在 ISS 中仍保留，但范围已经缩成“只看本 segment 自己拥有的 bucket”。
            state.bestEffortWaitStartTime = -1L;
            return true;
        }
        long fallbackTime = state.bestEffortWaitStartTime + BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME;
        scheduleSegmentBestEffortRetry(state, fallbackTime, true);
        return false;
    }

    private void scheduleSegmentBestEffortRetry(SegmentState state, long scheduledTime, boolean allowEmptyBlock) {
        long targetTime = Math.max(getCurrentTime(), scheduledTime);
        ISSHotStuffEnd ownerLeader = (ISSHotStuffEnd) NODE_MAP.get(state.segmentOwnerLeaderId);
        putTaskAbsoluteTime(
                new ISSHotStuffStartSegmentTask(ownerLeader, state.epoch, state.segmentId, targetTime, allowEmptyBlock),
                targetTime
        );
    }

    private void scheduleSlotProgressTimeoutIfNeeded(SegmentState state, SlotState slotState, int sequenceNumber) {
        if (slotState.progressTimeoutScheduled || slotState.decided || slotState.realProposalBlockId != null || slotState.timeoutPlaceholderBlockId != null) {
            return;
        }
        slotState.progressTimeoutScheduled = true;
        slotState.recoveryLeaderId = rescueLeaderId(state);
        long scheduledTime = getCurrentTime() + ISS_SEGMENT_PROGRESS_TIMEOUT;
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

        // #safeNode：先检查锁和 justify 是否满足 HotStuff 安全规则，再吸收 b.justify。
        if (!isSafeToVote(state, proposalBlock)) {
            return;
        }
        processProposalJustify(state, proposalBlock);
        // 通过 safeNode 后再锁交易；timeout placeholder / tail dummy 不消费交易池，因此无需锁。
        if (!proposalBlock.isDummy()) {
            lockTransactionsForProposalChain(proposalBlock);
        }
        tryCommit(state, proposalBlock);
        if (proposalBlock.getView() <= state.lastVotedView) {
            return;
        }
        state.lastVotedView = proposalBlock.getView();
        sendVoteToSegmentLeader(state, proposalBlock);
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
        if (!isSafeToVote(state, proposalBlock)) {
            return;
        }
        state.lastVotedView = Math.max(state.lastVotedView, proposalBlock.getView());
        sendVoteToSegmentLeader(state, proposalBlock);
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
        QuorumCertificate qc = collectVoteAndBuildQC(state, votedBlock);
        if (qc == null) {
            return;
        }
        proposeNext(state, false);
    }

    private void tryCommit(SegmentState state, ISSHotStuffBlock proposalBlock) {
        HotStuffBlock committedCandidate = findThreeChainCommittedBlock(proposalBlock);
        if (!(committedCandidate instanceof ISSHotStuffBlock)) {
            return;
        }
        ISSHotStuffBlock committedBlock = (ISSHotStuffBlock) committedCandidate;
        // tail dummy 只补深度，不进入真实日志；timeout placeholder 虽然 txnCount=0，但它代表真实 SN 的 ⊥ 交付，应进入日志。
        if (committedBlock.isTailDummy() || committedBlock.getSequenceNumber() <= 0) {
            return;
        }

        receiveBlock(committedBlock);
        long consensusTime = getCurrentTime() - committedBlock.getTime();
        recordISSCommit(state, committedBlock, consensusTime);
        printLeaderCommitHeight(state, committedBlock, proposalBlock, consensusTime);
    }

    private void recordISSCommit(SegmentState state, ISSHotStuffBlock committedBlock, long consensusTime) {
        registerConsensusBlock(committedBlock);
        if (!NodeConsensus.get(committedBlock).containsKey(this)) {
            NodeConsensus.get(committedBlock).put(this, consensusTime);
            if (this.nodeID == 1) {
                BlockConsensus.put(committedBlock, Math.toIntExact(consensusTime));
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
        discardScheduledEpochsBefore(cleanupBeforeEpoch);
        if (this.nodeID == 1 && cleanupBeforeEpoch > previousCleanupBeforeEpoch) {
            dumpIssStateSummary("EPOCH_BOUNDARY_" + cleanupBeforeEpoch);
        }
        if (this.nodeID != 1 || lastContiguousCommittedSequenceNumber >= getEffectiveBlockStopHeightLimit()) {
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
            HOTSTUFF_COMMIT_SUMMARY_FILE.println(new StringBuilder()
                    .append(committedBlock.getSequenceNumber())
                    .append(",")
                    .append(commitTime)
                    .append(",")
                    .append(committedBlock.getTransactionCount()));
            HOTSTUFF_COMMIT_SUMMARY_FILE.flush();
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

    private boolean hasBestEffortTriggeringTransactionsForSegment(SegmentState state) {
        if (isBestEffortWaitMode()) {
            return hasPackableTimeSensitiveTransactionForBlock(transaction -> belongsToSegmentOwnedBuckets(state, transaction) && !isTransactionProposedInEpoch(state.epoch, transaction))
                    || countPackableTransactionsForBlock(transaction -> belongsToSegmentOwnedBuckets(state, transaction) && !isTransactionProposedInEpoch(state.epoch, transaction))
                    >= BEST_EFFORT_WAIT_MIN_TRANSACTIONS;
        }
        return countPackableTransactionsForBlock(transaction -> belongsToSegmentOwnedBuckets(state, transaction) && !isTransactionProposedInEpoch(state.epoch, transaction)) > 0;
    }

    private boolean shouldWakeBestEffortOnTransactionForSegment(SegmentState state, Transaction transaction) {
        if (!belongsToSegmentOwnedBuckets(state, transaction)) {
            return false;
        }
        if (!isBestEffortWaitMode()) {
            return true;
        }
        if (transaction != null && transaction.isTimeSensitive()) {
            return true;
        }
        return countPackableTransactionsForBlock(candidate -> belongsToSegmentOwnedBuckets(state, candidate) && !isTransactionProposedInEpoch(state.epoch, candidate))
                >= BEST_EFFORT_WAIT_MIN_TRANSACTIONS;
    }

    private boolean hasAnyPackableTransactionsForSegment(SegmentState state) {
        return countPackableTransactionsForBlock(transaction -> belongsToSegmentOwnedBuckets(state, transaction) && !isTransactionProposedInEpoch(state.epoch, transaction)) > 0;
    }

    private Set<Transaction> selectTransactionsForBuckets(SegmentState state) {
        Set<Integer> packableIds = new HashSet<>();
        for (Transaction transaction : packableTransactionsSnapshot(candidate -> belongsToSegmentOwnedBuckets(state, candidate) && !isTransactionProposedInEpoch(state.epoch, candidate))) {
            packableIds.add(transaction.getId());
        }
        LinkedHashSet<Transaction> selectedTransactions = new LinkedHashSet<>();
        List<Integer> orderedBuckets = new ArrayList<>(state.assignedBucketIds);
        Collections.sort(orderedBuckets);
        while (selectedTransactions.size() < MAX_TRANSACTIONS_PER_BLOCK) {
            boolean madeProgress = false;
            for (Integer bucketId : orderedBuckets) {
                LinkedHashMap<Integer, Transaction> bucketQueue = bucketQueues.get(bucketId);
                if (bucketQueue == null || bucketQueue.isEmpty()) {
                    continue;
                }
                for (Transaction transaction : bucketQueue.values()) {
                    if (!packableIds.contains(transaction.getId())) {
                        continue;
                    }
                    if (!selectedTransactions.add(transaction)) {
                        continue;
                    }
                    madeProgress = true;
                    break;
                }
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
        if (proposalBlock.isTimeoutPlaceholder()) {
            SlotState slotState = state.slotStates.computeIfAbsent(proposalBlock.getSequenceNumber(), SlotState::new);
            return proposalBlock.getTransactions().isEmpty()
                    && slotState.timedOut
                    && slotState.realProposalBlockId == null;
        }
        for (Transaction transaction : proposalBlock.getTransactions()) {
            if (!belongsToSegmentOwnedBuckets(state, transaction)) {
                return false;
            }
            if (committedTxnSet.contains(transaction) || globallyCommittedTxnSet.contains(transaction)) {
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
            state.dummyProposalCount = Math.max(state.dummyProposalCount, 1);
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
        } else {
            slotState.realProposalBlockId = proposalBlock.getId();
            if (slotState.initialProposedTransactions.isEmpty() && !proposalBlock.getTransactions().isEmpty()) {
                slotState.initialProposedTransactions.addAll(proposalBlock.getTransactions());
            }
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
        if (slotState.decidedAsTimeoutPlaceholder && !slotState.initialProposedTransactions.isEmpty()) {
            // 不需要显式把交易“放回桶”：
            // rotating bucketization 下交易在 proposal 阶段本来就没有从 bucketQueues 删除，
            // 它们只是因为 proposedTxnOwnerByEpoch 在本 epoch 内被标记为“已经有人提过”而暂时不可重提。
            // 下一 epoch 开始后，旧 epoch 的 ownership 记录被清理，这些交易会自然回到可选状态。
        }
    }

    private void rememberTransactionInBucketQueue(Transaction transaction) {
        if (transaction == null) {
            return;
        }
        bucketQueues
                .computeIfAbsent(bucketOf(transaction), ignored -> new LinkedHashMap<>())
                .putIfAbsent(transaction.getId(), transaction);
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
        if (transactions == null || transactions.isEmpty()) {
            return;
        }
        for (Transaction transaction : transactions) {
            LinkedHashMap<Integer, Transaction> bucketQueue = bucketQueues.get(bucketOf(transaction));
            if (bucketQueue == null) {
                continue;
            }
            bucketQueue.remove(transaction.getId());
            if (bucketQueue.isEmpty()) {
                bucketQueues.remove(bucketOf(transaction));
            }
        }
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

    private void discardScheduledEpochsBefore(int epoch) {
        scheduledEpochs.removeIf(existingEpoch -> existingEpoch < epoch);
    }

    private int currentMinimumActiveEpoch() {
        return epochForSequence(lastContiguousCommittedSequenceNumber + 1);
    }

    private boolean isEpochObsolete(int epoch) {
        return epoch < currentMinimumActiveEpoch();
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
        if (this.nodeID != 1) {
            return;
        }
        while (getCurrentTime() >= nextStateSummaryTime) {
            dumpIssStateSummary(reason + "_T" + nextStateSummaryTime);
            nextStateSummaryTime += ISS_STATE_SUMMARY_INTERVAL;
        }
    }

    public void dumpIssStateSummary(String reason) {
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
        Set<Integer> localTxnPoolIds = uniqueTransactionIds(TxnPool);
        Set<Integer> localCommittedTxnIds = uniqueTransactionIds(committedTxnSet);
        Set<Integer> localLockedTxnIds = uniqueTransactionIds(lockedTxnPool);
        Set<Integer> globalCommittedTxnIds = uniqueTransactionIds(globallyCommittedTxnSet);
        Set<Integer> globalLockedTxnIds = uniqueTransactionIds(globallyLockedTxnPool);
        Set<Integer> globalPendingProposalTxnIds = uniqueTransactionIdsFromGroups(globalBlockLockedTransactions.values());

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
                + " LocalCommittedTxnIds:" + localCommittedTxnIds.size()
                + " LocalLockedTxnIds:" + localLockedTxnIds.size()
                + " GlobalCommittedTxnIds:" + globalCommittedTxnIds.size()
                + " GlobalLockedTxnIds:" + globalLockedTxnIds.size()
                + " GlobalPendingProposalBlocks:" + globalBlockLockedTransactions.size()
                + " GlobalPendingProposalTxnIds:" + globalPendingProposalTxnIds.size();
        System.out.println(summary);
        if (DEBUGGER_TEXT_FILE != null) {
            DEBUGGER_TEXT_FILE.println(summary);
            DEBUGGER_TEXT_FILE.flush();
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
        int leaderCount = NUM_OF_NODES;
        List<Integer> leaders = new ArrayList<>();
        for (int nodeId = 1; nodeId <= leaderCount; nodeId++) {
            leaders.add(nodeId);
        }
        return leaders;
    }

    private int epochStartSequence(int epoch, int leaderCount) {
        return epoch * leaderCount * ISS_SEGMENT_LENGTH + 1;
    }

    private int epochForSequence(int sequenceNumber) {
        if (sequenceNumber <= 0) {
            return 0;
        }
        int leaderCount = leaderIds().size();
        return (sequenceNumber - 1) / (leaderCount * ISS_SEGMENT_LENGTH);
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

        private int nextRealIndex = 0;
        private int dummyProposalCount = 0;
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
            for (int index = 0; index < ISS_SEGMENT_LENGTH; index++) {
                if (sequenceNumberForRealIndex(index) <= getEffectiveBlockStopHeightLimit()) {
                    count++;
                }
            }
            return count;
        }

        private int sequenceNumberForRealIndex(int realIndex) {
            return epoch * leaderCount * ISS_SEGMENT_LENGTH + segmentIndex + 1 + realIndex * leaderCount;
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

        private boolean hasUncommittedRealBlocks() {
            if (dummyProposalCount < ISS_DUMMY_TAIL_LENGTH) {
                return true;
            }
            for (int index = 0; index < realLength; index++) {
                if (!committedSequenceNumbers.contains(sequenceNumberForRealIndex(index))) {
                    return true;
                }
            }
            return false;
        }

        private int primaryAssignedBucketId() {
            if (assignedBucketIds.isEmpty()) {
                return -1;
            }
            return assignedBucketIds.iterator().next();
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

        private boolean timedOut = false;
        private boolean progressTimeoutScheduled = false;
        private boolean decided = false;
        private boolean decidedAsTimeoutPlaceholder = false;

        private SlotState(int sequenceNumber) {
            this.sequenceNumber = sequenceNumber;
        }
    }
}
