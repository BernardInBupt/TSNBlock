package TSNBlock.node.node;

import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.HotStuffBlock;
import TSNBlock.node.structure.ISSHotStuffBlock;
import TSNBlock.node.structure.QuorumCertificate;
import TSNBlock.simulator.TimeSensitiveTransactionLatencyCollector;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.ConsensusProcessingStage;
import TSNBlock.node.task.ConsensusProcessingSubject;
import TSNBlock.node.task.HotStuffGenesisTask;
import TSNBlock.node.task.HotStuffProposalTask;
import TSNBlock.node.task.HotStuffVoteTask;
import TSNBlock.simulator.ConsensusTimeBreakdownCollector;
import TSNBlock.simulator.ExperimentCLoadController;
import TSNBlock.simulator.ISSProcessingRatioDiagnosisCollector;

import java.util.*;
import java.util.function.BooleanSupplier;

import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.HOTSTUFF_COMMIT_SUMMARY_FILE;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * Chain HotStuff 共识终端。
 * 第一版采用固定轮转 leader，不实现 timeout/new-view certificate。
 *
 * 这里同时也是普通 HotStuff 与 ISS-HotStuff 共享的“单链 HotStuff 核心层”：
 * 安全投票、QC 吸收、3-chain 提交判定、proposal 父链注册、共识消息选路与发送
 * 都尽量沉到本类，ISS 只保留 epoch/segment/连续交付这些额外编排逻辑。
 */
public class HotStuffEnd extends ElectEnd {
    /**
     * 普通 HotStuff 的本地单链状态。
     * ISS-HotStuff 的每个 segment 也会复用同一套字段，只是每个 segment 各自持有一份状态。
     */
    protected final HotStuffCoreState localState = new HotStuffCoreState();

    // 仅用于 ENABLE_HOTSTUFF_LOG，保证每个提交高度只由 leader 打印一次。
    private final Set<Integer> printedCommitHeights = new HashSet<>();

    public HotStuffEnd(
            int nodeID,
            int numConnection,
            int regionID,
            String routingTableName,
            String consensusAlgoName
    ) {
        // HotStuff 使用全节点对等参与，不再继承 PBFT 的候选节点分组语义。
        super(nodeID, numConnection, regionID, routingTableName, consensusAlgoName, false);
    }

    @Override
    public void reset() {
        super.reset();
        localState.resetState();
        printedCommitHeights.clear();
    }

    @Override
    protected String consensusTimeBreakdownProtocolLabel() {
        return "HOTSTUFF";
    }

    @Override
    protected boolean isBestEffortProposalLeader() {
        long view = Math.max(1L, localState.currentView);
        return leaderForView(view) == this.getNodeID();
    }

    @Override
    public void genesisBlock() {
        if (MESSAGESCHEDULEDMODE) {
            throw new UnsupportedOperationException("HotStuff first version does not support MESSAGESCHEDULEDMODE");
        }
        // 只有仿真入口节点主动生成 genesis，后续节点通过 proposal 携带的父链认识它。
        HotStuffBlock genesis = (HotStuffBlock) this.consensusAlgo.genesisBlock();
        registerConsensusBlock(genesis);
        registerKnownBlock(localState, genesis);
        QuorumCertificate genesisQC = new QuorumCertificate(genesis, 0L, Collections.singleton(this.getNodeID()));
        localState.quorumCertificates.put(genesis.getId(), genesisQC);
        localState.highQC = genesisQC;
        localState.lockedQC = genesisQC;
        localState.currentView = 1L;
        if (leaderForView(localState.currentView) == this.getNodeID()) {
            putTaskAbsoluteTime(new HotStuffGenesisTask(this, getCurrentTime()), getCurrentTime());
        }
    }

    @Override
    public void nextBlock() {
        if (MESSAGESCHEDULEDMODE) {
            throw new UnsupportedOperationException("HotStuff first version does not support MESSAGESCHEDULEDMODE");
        }
        // 协议层不能直接写死历史高度上限；
        // 当实验配置为“只按时间停止”时，这里必须允许继续提案，直到主循环按时间条件截停。
        if (this.block != null && this.block.getHeight() >= getEffectiveBlockStopHeightLimit()) {
            return;
        }
        long view = Math.max(1L, localState.currentView);
        if (leaderForView(view) != this.getNodeID()) {
            return;
        }
        if (localState.proposedViews.contains(view)) {
            return;
        }
        if (isBestEffortLikeMode() && !shouldStartBestEffortBlock()) {
            // HotStuff 的交易驱动模式会在这里暂停提案：BEST_EFFORT 等1笔，BEST_EFFORT_WAIT 等TimeSensitive或X笔。
            return;
        }
        nextView(view);
    }

    @Override
    public void receiveMessage(AbstractMessageTask message) {
        // HotStuff 第一版只处理 proposal 和 vote，pacemaker timeout/new-view 暂未接入。
        if (message instanceof HotStuffProposalTask) {
            handleProposal((HotStuffProposalTask) message);
        } else if (message instanceof HotStuffVoteTask) {
            handleVote((HotStuffVoteTask) message);
        }
    }

    private void nextView(long view) {
        localState.currentView = Math.max(localState.currentView, view);
        // 固定轮转 leader：非本 view leader 只更新 view，不主动提案。
        if (leaderForView(view) != this.getNodeID()) {
            throw new IllegalStateException(
                    "HotStuff non-leader tried to propose view " + view
                            + ", node=" + this.getNodeID()
                            + ", leader=" + leaderForView(view)
            );
        }
        if (!localState.proposedViews.add(view)) {
            throw new IllegalStateException(
                    "HotStuff duplicated proposal for view " + view
                            + ", node=" + this.getNodeID()
            );
        }
        scheduleProposalBuild(view);
    }

    /**
     * leader 进入某个 view 后，先消耗“本地构块”时延，再真正创建并广播 proposal。
     *
     * 这里刻意在构块开始时就先取一份交易快照，并把它一路带到 continuation：
     * 1. 构块复杂度应由“这次实际准备打进块里的交易数”决定；
     * 2. 这更贴近“leader 先选交易、再做哈希/Merkle/封装”的建模语义；
     * 3. 对当前 HotStuff 单主节点路径和 ISS 分 bucket 路径，都不会引入跨 leader 抢同一批交易的新风险。
     */
    private void scheduleProposalBuild(long view) {
        Set<Transaction> selectedTransactions = selectTransactionsForBlock();
        long proposalStartTime = getCurrentTime();
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.LEADER_BUILD_BLOCK,
                ConsensusProcessingSubject.REAL,
                selectedTransactions.size(),
                0,
                "HotStuff leader build block view=" + view + " node=" + this.getNodeID(),
                () -> proposeBlock(view, proposalStartTime, selectedTransactions)
        );
    }

    private void proposeBlock(long view, long proposalStartTime, Set<Transaction> selectedTransactions) {
        // Chain HotStuff 的新提案总是扩展 highQC 证明过的最高区块。
        HotStuffBlock parent = localState.highQC == null ? null : localState.highQC.getCertifiedBlock();
        long blockSize = HotStuffBlock.calculatePackedBlockSize(selectedTransactions.size());
        HotStuffBlock proposalBlock = new HotStuffBlock(
                parent,
                this,
                proposalStartTime,
                blockSize,
                selectedTransactions,
                view,
                localState.highQC
        );
        registerConsensusBlock(proposalBlock);
        registerKnownBlock(localState, proposalBlock);
        ISSProcessingRatioDiagnosisCollector.recordProposalBroadcast(
                consensusTimeBreakdownProtocolLabel(),
                this.getNodeID(),
                proposalBlock.getId(),
                ConsensusProcessingSubject.REAL,
                proposalBlock.getTransactionCount(),
                -1,
                -1,
                0,
                getCurrentTime()
        );
        // leader 创建 proposal 后立即锁定交易，pending 共识期间不会再次被本节点打包。
        lockTransactionsForBlock(proposalBlock);
        List<End> peers = new ArrayList<>(getPeers());
        Collections.sort(peers);
        for (End peer : peers) {
            if (peer.getNodeID() == this.getNodeID()) {
                continue;
            }
            sendProposalToPeer((HotStuffEnd) peer, proposalBlock);
        }
        onProposalAcceptedLocally(proposalBlock);
        System.out.println("Height: " + proposalBlock.getHeight() + ", View: " + proposalBlock.getView());
    }

    private void handleProposal(HotStuffProposalTask proposalTask) {
        // Replicas Do
        HotStuffBlock proposalBlock = proposalTask.getProposalBlock();
        registerKnownBlock(localState, proposalBlock);
        localState.currentView = Math.max(localState.currentView, proposalBlock.getView());
        scheduleProposalProcessingAndVote(
                localState,
                proposalBlock,
                () -> sendVoteToNextLeader(proposalBlock),
                () -> true,
                "HotStuff replica process proposal view=" + proposalBlock.getView()
        );
    }

    private void handleVote(HotStuffVoteTask voteTask) {
        HotStuffBlock votedBlock = voteTask.getVotedBlock();
        registerKnownBlock(localState, votedBlock);
        // 兼容当前 HotStuff 的旧行为：若重复收到了同一投票，则直接忽略；
        // 这里保留原逻辑中的 leader 自投票补位语义，避免重构顺手改变计票行为。
        Set<Integer> voters = localState.voteCollectors.computeIfAbsent(votedBlock.getId(), ignored -> new HashSet<>());
        if (!voters.add(voteTask.getFrom().getNodeID())) {
            voters.add(votedBlock.getProposer().getNodeID());
            return;
        }
        // 下一 view 的 leader 收集 2f+1 票后，先聚合 QC，再推进下一轮提案。
        scheduleQcBuildIfReady(localState, votedBlock);
    }

    private void onProposalAcceptedLocally(HotStuffBlock proposal) {
        // leader 对自己的 proposal 不再“同步立刻投票”；
        // 它也必须先完成和 replica 相同的 proposal 处理时延，然后才能投票给下一 view leader。
        scheduleProposalProcessingAndVote(
                localState,
                proposal,
                () -> sendVoteToNextLeader(proposal),
                () -> true,
                "HotStuff leader self-process proposal view=" + proposal.getView()
        );
    }

    private void sendProposalToPeer(HotStuffEnd peer, HotStuffBlock proposal) {
        RouteSelection routeSelection = selectConsensusRoute(peer.getNodeID());
        HotStuffProposalTask task = new HotStuffProposalTask(
                this,
                peer,
                proposalPayloadSize(proposal),
                proposal,
                proposal.getTime(),
                proposal.getView(),
                routeSelection.peerSP,
                routeSelection.allocatedSPLabel
        );
        dispatchConsensusTask(task, routeSelection);
    }

    private void sendVoteToNextLeader(HotStuffBlock proposal) {
        int nextLeaderId = leaderForView(proposal.getView() + 1);
        // HotStuff vote 发送给下一 view leader，由它聚合 QC。
        if (nextLeaderId == this.getNodeID()) {
            HotStuffVoteTask selfVote = new HotStuffVoteTask(
                    this,
                    this,
                    DATA_SIZE_C,
                    proposal,
                    proposal.getTime(),
                    proposal.getView(),
                    null,
                    null
            );
            handleVote(selfVote);
            return;
        }
        HotStuffEnd nextLeader = (HotStuffEnd) NODE_MAP.get(nextLeaderId);
        RouteSelection routeSelection = selectConsensusRoute(nextLeaderId);
        HotStuffVoteTask task = new HotStuffVoteTask(
                this,
                nextLeader,
                DATA_SIZE_C,
                proposal,
                proposal.getTime(),
                proposal.getView(),
                routeSelection.peerSP,
                routeSelection.allocatedSPLabel
        );
        dispatchConsensusTask(task, routeSelection);
    }

    /**
     * 统一安排“proposal 到达节点后，本地先处理，再投票”的 continuation。
     *
     * 这里把 HotStuff 与 ISSHotStuff 共享的 proposal 处理主干都沉到一起：
     * 1. 先等 replica process proposal 时延；
     * 2. 再做 safeNode / justify 吸收 / 锁交易 / 3-chain commit 检查；
     * 3. 最后才真正发 vote。
     *
     * 调用方只需要提供：
     * - proposal 处理结束后，票应该发给谁；
     * - 若子类还有 epoch/segment 级 stale 条件，也可通过 stillRelevant 额外兜住。
     */
    protected final void scheduleProposalProcessingAndVote(
            HotStuffCoreState state,
            HotStuffBlock proposalBlock,
            Runnable voteContinuation,
            BooleanSupplier stillRelevant,
            String debugDescription
    ) {
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.REPLICA_PROCESS_PROPOSAL,
                processingSubjectForBlock(proposalBlock),
                proposalBlock == null ? -1 : proposalBlock.getProposer().getNodeID(),
                proposalBlock == null ? 0 : proposalBlock.getTransactionCount(),
                0,
                debugDescription,
                () -> finishProposalProcessingAndVote(state, proposalBlock, voteContinuation, stillRelevant)
        );
    }

    private void finishProposalProcessingAndVote(
            HotStuffCoreState state,
            HotStuffBlock proposalBlock,
            Runnable voteContinuation,
            BooleanSupplier stillRelevant
    ) {
        if (proposalBlock == null || !stillRelevant.getAsBoolean() || !isProposalProcessingStillRelevant(state, proposalBlock)) {
            return;
        }
        // proposal 处理时延结束后，才真正执行原文 safeNode 规则；
        // 若此时已经不安全或已经落后到无需再投票，就直接丢弃 continuation。
        if (!isSafeToVote(state, proposalBlock)) {
            return;
        }
        processProposalJustify(state, proposalBlock);
        if (shouldLockTransactionsForProcessedProposal(proposalBlock)) {
            // proposal 通过 safeNode 后才锁交易；若父链随消息第一次到达，也一起锁住未提交祖先块交易。
            lockTransactionsForProposalChain(proposalBlock);
        }
        // 每次 proposal 真正被本节点“处理完成”后，再检查是否形成 b* <- b'' <- b' <- b 的 3-chain commit。
        // tryCommit(...) 只是在当前时刻触发/安排独立的 commit-execute continuation：
        // - 非零交易块会创建未来任务；
        // - 零交易块虽然立即完成，但不会消耗仿真时间；
        // - 无论哪种情况，本方法都不会等待 commit 完成，下面的 vote 与后续 QC 仍继续推进。
        // 因此协议并不是“QC -> commit 完成 -> 下一轮”，而是“QC/下一轮共识与 commit 并行推进”。
        tryCommit(state, proposalBlock);
        if (proposalBlock.getView() <= state.lastVotedView) {
            return;
        }
        state.lastVotedView = proposalBlock.getView();
        voteContinuation.run();
    }

    /**
     * 若当前 block 的 vote 已经达到阈值，则安排一次 QC 聚合处理任务。
     *
     * 这里故意把“票数达到阈值”和“QC 真正构造完成”拆成两个时刻：
     * - 阈值达到的瞬间只说明 leader 现在具备了聚合 QC 的前提；
     * - 但它仍要先消耗本地聚合时延，结束后才能吸收 highQC 并推进下一轮 proposal。
     */
    protected final void scheduleQcBuildIfReady(HotStuffCoreState state, HotStuffBlock votedBlock) {
        if (votedBlock == null) {
            return;
        }
        Set<Integer> voters = state.voteCollectors.computeIfAbsent(votedBlock.getId(), ignored -> new HashSet<>());
        if (state.quorumCertificates.containsKey(votedBlock.getId())) {
            return;
        }
        if (voters.size() < quorumSize()) {
            return;
        }
        if (!state.qcBuildScheduledBlockIds.add(votedBlock.getId())) {
            return;
        }
        ISSProcessingRatioDiagnosisCollector.recordQuorumReached(
                consensusTimeBreakdownProtocolLabel(),
                this.getNodeID(),
                votedBlock.getId(),
                getCurrentTime()
        );
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.LEADER_BUILD_QC,
                processingSubjectForBlock(votedBlock),
                0,
                quorumSize(),
                "HotStuff/ISS build QC block=" + votedBlock.getId() + " view=" + votedBlock.getView(),
                () -> finishQcBuild(state, votedBlock)
        );
    }

    private void finishQcBuild(HotStuffCoreState state, HotStuffBlock votedBlock) {
        try {
            if (votedBlock == null || !isQcBuildStillRelevant(state, votedBlock)) {
                return;
            }
            QuorumCertificate qc = collectVoteAndBuildQC(state, votedBlock);
            if (qc == null) {
                return;
            }
            ISSProcessingRatioDiagnosisCollector.recordQcBuilt(
                    consensusTimeBreakdownProtocolLabel(),
                    this.getNodeID(),
                    votedBlock.getId(),
                    getCurrentTime()
            );
            // QC-ready 与 logical commit 明确分离：这里只标记 certified blockId；交易继续留在
            // 每个节点自己的 TxnPool，并由本地/global claim 排除到 local commit。
            certifyTransactionsForBlock(votedBlock);
            onQuorumCertificateBuilt(state, votedBlock, qc);
        } finally {
            if (votedBlock != null) {
                state.qcBuildScheduledBlockIds.remove(votedBlock.getId());
            }
        }
    }

    /**
     * 共享 3-chain commit 触发入口。
     *
     * 普通 HotStuff 保持原语义：先模拟本地 commit/执行时延，处理完成后再登记 finality。
     * ISSHotStuff 则通过 {@link #shouldFinalizeCommitBeforeExecution(HotStuffCoreState, HotStuffBlock)}
     * 选择“逻辑提交与后台执行解耦”：一旦 3-chain 已经证明区块提交，就立即登记交易、清理交易池并推进
     * contiguous commit / 下一 epoch；原有 Tcommit(n) 仍作为后台本地执行任务保留，但不再卡住 epoch 周期。
     *
     * 这里还必须在调度前检查 acceptedBlock。后台执行任务完成后会移除 in-flight 标记，如果随后又收到旧 proposal，
     * 仅依赖 in-flight 集合会让同一个已提交块再次创建 commit task；acceptedBlock 是跨任务生命周期的最终去重边界。
     */
    protected final void tryCommit(HotStuffCoreState state, HotStuffBlock proposalBlock) {
        HotStuffBlock committedBlock = findThreeChainCommittedBlock(proposalBlock);
        if (committedBlock == null || acceptedBlock.contains(committedBlock)) {
            return;
        }
        if (shouldFinalizeCommitBeforeExecution(state, committedBlock)) {
            if (!finalizeCommittedBlock(state, committedBlock, proposalBlock)) {
                return;
            }
            // 必须先完成 ISS 的逻辑提交再安排后台执行。即使 Tcommit(n)=0，下面的 continuation 同步执行时
            // 也只能表示“后台执行已完成”，不能反过来成为进入下一 epoch 的前置条件。
            scheduleCommitExecution(state, committedBlock, proposalBlock);
            return;
        }
        scheduleCommitExecution(state, committedBlock, proposalBlock);
    }

    private void scheduleCommitExecution(
            HotStuffCoreState state,
            HotStuffBlock committedBlock,
            HotStuffBlock proposalBlock
    ) {
        if (!state.commitExecutionScheduledBlockIds.add(committedBlock.getId())) {
            return;
        }
        runAfterConsensusProcessingDelay(
                ConsensusProcessingStage.REPLICA_COMMIT_EXECUTE,
                committedBlock.getTransactionCount(),
                0,
                "HotStuff/ISS commit execute block=" + committedBlock.getId() + " height=" + committedBlock.getHeight(),
                () -> finishCommitExecution(state, committedBlock, proposalBlock)
        );
    }

    private void finishCommitExecution(
            HotStuffCoreState state,
            HotStuffBlock committedBlock,
            HotStuffBlock proposalBlock
    ) {
        try {
            if (committedBlock == null) {
                return;
            }
            // NonBlock ISS/OLGR may finalize logical commit before this task. The requested
            // TimeSensitive on-chain timestamp is intentionally this task's completion time,
            // and the collector keeps the earliest completing replica as the unique value.
            TimeSensitiveTransactionLatencyCollector.recordFirstCommitExecuteCompletion(
                    committedBlock, this.getNodeID(), getCurrentTime()
            );
            if (shouldFinalizeCommitBeforeExecution(state, committedBlock)) {
                // ISS 的交易登记、TxnPool 清理、连续提交和下一 epoch 调度已经在识别 commit 的时刻完成。
                // 此处故意不再调用 receiveBlock()/finality callback；这个未来事件只保留 Tcommit(n) 的
                // 后台执行时间语义，并在 finally 中释放 in-flight guard，避免同一块被二次提交。
                return;
            }
            finalizeCommittedBlock(state, committedBlock, proposalBlock);
        } finally {
            if (committedBlock != null) {
                state.commitExecutionScheduledBlockIds.remove(committedBlock.getId());
            }
        }
    }

    /**
     * 在当前仿真时刻完成一次且仅一次逻辑 finality。
     *
     * 该 helper 同时服务两种时序：普通 HotStuff 在 commit/执行任务结束后调用；ISSHotStuff 在识别
     * 3-chain commit 时立即调用。统一入口保证 receiveBlock、交易登记、统计回调和去重顺序完全一致，
     * 避免“立即提交”和“延迟提交”两条路径各自维护一份容易漂移的代码。
     */
    private boolean finalizeCommittedBlock(
            HotStuffCoreState state,
            HotStuffBlock committedBlock,
            HotStuffBlock proposalBlock
    ) {
        if (committedBlock == null
                || acceptedBlock.contains(committedBlock)
                || !isCommitExecutionStillRelevant(state, committedBlock)) {
            return false;
        }
        receiveBlock(committedBlock);
        long consensusTime = getCurrentTime() - committedBlock.getTime();
        onCommittedBlockFinalized(state, committedBlock, proposalBlock, consensusTime);
        return true;
    }

    /**
     * proposal 处理 continuation 的子类 stale guard。
     *
     * 普通 HotStuff 默认始终允许继续；
     * ISSHotStuff 会补充“epoch 是否已经过时、slot 是否已经决定”等更细粒度的剪枝。
     */
    protected boolean isProposalProcessingStillRelevant(HotStuffCoreState state, HotStuffBlock proposalBlock) {
        return true;
    }

    /**
     * 某类 proposal 是否会在“处理完成后”锁住交易。
     *
     * 普通 HotStuff 的 proposal 都会锁交易；
     * ISSHotStuff 的 dummy / timeout-placeholder 不应消耗交易池，因此会覆盖这个方法返回 false。
     */
    protected boolean shouldLockTransactionsForProcessedProposal(HotStuffBlock proposalBlock) {
        return true;
    }

    /**
     * 把共享 HotStuff 处理 helper 看到的 block 转换成纯诊断分类。
     * ISSHotStuffBlock 仍沿用父类的 proposal/QC 调度骨架，因此在这里统一识别，
     * 避免 ISS 为 proposal-processing 和 QC-processing 再复制一套延迟代码。
     */
    protected ConsensusProcessingSubject processingSubjectForBlock(HotStuffBlock proposalBlock) {
        if (proposalBlock instanceof ISSHotStuffBlock issBlock) {
            if (issBlock.isTailDummy()) {
                return ConsensusProcessingSubject.TAIL_DUMMY;
            }
            if (issBlock.isTimeoutPlaceholder()) {
                return ConsensusProcessingSubject.TIMEOUT_PLACEHOLDER;
            }
        }
        return ConsensusProcessingSubject.REAL;
    }

    /**
     * QC 聚合 continuation 的子类 stale guard。
     * 普通 HotStuff 默认始终允许继续；ISSHotStuff 会补 epoch/segment 级剪枝。
     */
    protected boolean isQcBuildStillRelevant(HotStuffCoreState state, HotStuffBlock votedBlock) {
        return true;
    }

    /**
     * commit/执行 continuation 的子类 stale guard。
     * 普通 HotStuff 默认只要块还没被 accept 就允许继续；ISSHotStuff 会补 slot/epoch 级语义。
     */
    protected boolean isCommitExecutionStillRelevant(HotStuffCoreState state, HotStuffBlock committedBlock) {
        return true;
    }

    /**
     * 是否在本地 commit/执行耗时结束前就完成逻辑 finality。
     *
     * 默认 false 保持普通 HotStuff 的旧行为。ISSHotStuff 会覆盖为 true，因为 ISS 的下一 epoch 只应依赖
     * 已经由 3-chain 证明的逻辑提交和连续序号，而不应等待本地交易执行全部完成。注意，这个开关只改变
     * finality continuation 的因果边界，不会删除 REPLICA_COMMIT_EXECUTE 任务或缩短其模拟耗时。
     *
     * 对普通 HotStuff 而言，返回 false 只表示“该块的本地 finality 要等执行完成”，不表示 view 被阻塞。
     * view 仍由 onQuorumCertificateBuilt(...) 独立推进，commit continuation 不参与 nextView(...) 的条件判断。
     */
    protected boolean shouldFinalizeCommitBeforeExecution(
            HotStuffCoreState state,
            HotStuffBlock committedBlock
    ) {
        return false;
    }

    /**
     * QC 真正构造完成后的回调。
     *
     * 普通 HotStuff 的默认动作是：
     * 1. 吸收该 QC；
     * 2. 把 currentView 推到下一轮；
     * 3. 再按 BEST_EFFORT / BEST_EFFORT_WAIT 判定是否立即继续 proposal。
     *
     * ISSHotStuff 会覆盖它，把 continuation 接到 segment-local 的下一 slot proposal 上。
     */
    protected void onQuorumCertificateBuilt(
            HotStuffCoreState state,
            HotStuffBlock votedBlock,
            QuorumCertificate qc
    ) {
        // ExperimentC measures a full user block at QC formation, not at its later Three-Chain commit.
        if (votedBlock.getTransactionCount() == MAX_TRANSACTIONS_PER_BLOCK) {
            ExperimentCLoadController.recordFullBlockQc(votedBlock.getId(), getCurrentTime());
        }
        long nextProposalView = votedBlock.getView() + 1;
        state.currentView = Math.max(state.currentView, nextProposalView);
        if (isBestEffortLikeMode() && !shouldStartBestEffortBlock()) {
            return;
        }
        nextView(nextProposalView);
    }

    /**
     * 区块完成逻辑 finality 后的回调。
     *
     * 普通 HotStuff 中，该时刻仍等于本地 commit/执行处理完成时刻；ISSHotStuff 中，该时刻提前到
     * 3-chain commit 被识别的时刻。方法名使用 Finalized 而不是 ExecutionFinished，避免误导调用方把
     * ISS 的下一 epoch 再次绑定到后台执行任务。
     */
    protected void onCommittedBlockFinalized(
            HotStuffCoreState state,
            HotStuffBlock committedBlock,
            HotStuffBlock proposalBlock,
            long consensusTime
    ) {
        // Node 1 sees a unique contiguous chain; genesis must not become a throughput cycle.
        if (this.nodeID == 1 && committedBlock.getHeight() > 0) {
            ExperimentCLoadController.recordCompletedCycle(
                    "HOTSTUFF_HEIGHT_" + committedBlock.getHeight(), getCurrentTime());
        }
        recordHotStuffCommit(committedBlock, consensusTime);
        printLeaderCommitHeight(committedBlock, proposalBlock, consensusTime);
    }

    /**
     * 共享 HotStuff 安全投票规则。
     * 普通 HotStuff 用本地单链状态；ISS-HotStuff 用 segment-local 状态。
     */
    protected final boolean isSafeToVote(HotStuffCoreState state, HotStuffBlock proposalBlock) {
        if (proposalBlock == null) {
            return false;
        }
        // #safeNode：高于 lockedQC 的 justify 可以解锁，否则必须扩展 locked block。
        if (state.lockedQC == null || proposalBlock.getJustifyQC() == null) {
            return true;
        }
        if (proposalBlock.getJustifyQC().getView() > state.lockedQC.getView()) {
            return true;
        }
        return extendsFrom(proposalBlock, state.lockedQC.getCertifiedBlock());
    }

    /**
     * 共享 justify 吸收逻辑。
     * 它只更新 HotStuff 公共安全状态，不做 HotStuff/ISS 专属的日志输出。
     */
    protected final void processProposalJustify(HotStuffCoreState state, HotStuffBlock proposalBlock) {
        if (proposalBlock == null || proposalBlock.getJustifyQC() == null) {
            return;
        }
        QuorumCertificate justifyQC = proposalBlock.getJustifyQC();
        state.quorumCertificates.putIfAbsent(justifyQC.getCertifiedBlock().getId(), justifyQC);
        adoptQC(state, justifyQC);
        updateLockedQCFromJustify(state, justifyQC);
    }

    protected final void updateLockedQCFromJustify(HotStuffCoreState state, QuorumCertificate justifyQC) {
        HotStuffBlock certifiedBlock = justifyQC.getCertifiedBlock();
        if (certifiedBlock == null || certifiedBlock.getJustifyQC() == null) {
            return;
        }
        QuorumCertificate lockCandidate = certifiedBlock.getJustifyQC();
        if (state.lockedQC == null || lockCandidate.getView() > state.lockedQC.getView()) {
            state.lockedQC = lockCandidate;
        }
    }

    protected final void adoptQC(HotStuffCoreState state, QuorumCertificate qc) {
        if (qc == null) {
            return;
        }
        // highQC 表示当前看到的最高 justify，用于下一次 proposal 选择父块。
        if (state.highQC == null || qc.getView() > state.highQC.getView()) {
            state.highQC = qc;
        }
    }

    /**
     * 共享 3-chain 提交判定。
     * 只负责找出“此时应提交的最低块”，不直接执行 receiveBlock，也不打印协议专属日志。
     */
    protected final HotStuffBlock findThreeChainCommittedBlock(HotStuffBlock proposalBlock) {
        if (proposalBlock == null) {
            return null;
        }
        // Chain HotStuff 3-chain commit：b* <- b'' <- b' <- b，其中最低的 b 是提交块。
        HotStuffBlock bStar = proposalBlock;
        QuorumCertificate bStarJustify = bStar.getJustifyQC();
        if (bStar.getParent() == null || bStarJustify == null) {
            return null;
        }
        HotStuffBlock bDoublePrime = bStarJustify.getCertifiedBlock();
        if (bDoublePrime == null || bStar.getParent().getId() != bDoublePrime.getId()) {
            return null;
        }

        QuorumCertificate bDoublePrimeJustify = bDoublePrime.getJustifyQC();
        if (bDoublePrime.getParent() == null || bDoublePrimeJustify == null) {
            return null;
        }
        HotStuffBlock bPrime = bDoublePrimeJustify.getCertifiedBlock();
        if (bPrime == null || bDoublePrime.getParent().getId() != bPrime.getId()) {
            return null;
        }

        QuorumCertificate bPrimeJustify = bPrime.getJustifyQC();
        if (bPrime.getParent() == null || bPrimeJustify == null) {
            return null;
        }
        HotStuffBlock committedBlock = bPrimeJustify.getCertifiedBlock();
        if (committedBlock == null || bPrime.getParent().getId() != committedBlock.getId()) {
            return null;
        }
        return committedBlock;
    }

    /**
     * 共享 QC 聚合逻辑。
     * 调用方需先把投票写入 state.voteCollectors；若本次未形成新的 QC，则返回 null。
     */
    protected final QuorumCertificate collectVoteAndBuildQC(HotStuffCoreState state, HotStuffBlock votedBlock) {
        if (votedBlock == null) {
            return null;
        }
        Set<Integer> voters = state.voteCollectors.computeIfAbsent(votedBlock.getId(), ignored -> new HashSet<>());
        if (state.quorumCertificates.containsKey(votedBlock.getId())) {
            return null;
        }
        if (voters.size() < quorumSize()) {
            return null;
        }
        // 一个 view 只生成一个 QC，同时只允许驱动一次后续 proposal。
        if (!state.certifiedViews.add(votedBlock.getView())) {
            return null;
        }
        QuorumCertificate qc = new QuorumCertificate(votedBlock, votedBlock.getView(), voters);
        state.quorumCertificates.put(votedBlock.getId(), qc);
        adoptQC(state, qc);
        return qc;
    }

    /**
     * proposal 可能携带一段父链；普通 HotStuff 和 ISS-HotStuff 都复用这段注册逻辑，
     * 这样乱序消息到达时仍能补齐 block / justify 上下文。
     */
    protected final void registerKnownBlock(HotStuffCoreState state, HotStuffBlock block) {
        if (block == null || state.knownBlocks.containsKey(block.getId())) {
            return;
        }
        if (block.getParent() != null) {
            registerKnownBlock(state, block.getParent());
        }
        state.knownBlocks.put(block.getId(), block);
        registerConsensusBlock(block);
        if (block.getJustifyQC() != null) {
            state.quorumCertificates.putIfAbsent(block.getJustifyQC().getCertifiedBlock().getId(), block.getJustifyQC());
        }
    }

    protected final boolean extendsFrom(HotStuffBlock descendant, HotStuffBlock ancestor) {
        if (ancestor == null) {
            return true;
        }
        HotStuffBlock current = descendant;
        while (current != null) {
            if (current.getId() == ancestor.getId()) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    protected final int quorumSize() {
        return (int) (Math.floor((NUM_OF_NODES - 1) / 3.0) * 2) + 1;
    }

    /**
     * 共识消息统一走这套选路逻辑，避免 HotStuff / ISS-HotStuff 再各自复制一份 MPTCP/LSP 选择代码。
     */
    protected final RouteSelection selectConsensusRoute(int toNodeId) {
        TCP peerTCP = ((EndRoutingTable) this.getRoutingTable()).TCPs.get(toNodeId);
        if (!PeerMPTCPMode) {
            return new RouteSelection(peerTCP, null, null, 0);
        }
        MPTCP peerMptcp = (MPTCP) peerTCP;
        int priority = 1;
        long minTime = Long.MAX_VALUE;
        for (Map.Entry<Integer, Long> entry : EndAvailableTransmissionTime.entrySet()) {
            if (entry.getValue() < minTime) {
                minTime = entry.getValue();
                priority = entry.getKey();
            }
        }
        int sendPort = priority + MPTCP_Start_Port - 1;
        SPLabel allocatedSPLabel = peerMptcp.SPort_RPort2SPLabel.get(sendPort).get(TS_LSP_ReceiverPort);
        SP peerSP;
        if (peerMptcp.SPUnits.get(allocatedSPLabel) != null) {
            peerSP = peerMptcp.SPUnits.get(allocatedSPLabel).clone();
        } else {
            allocatedSPLabel = peerMptcp.SPort_RPort2SPLabel.get(sendPort).get(Basic_LSP_ReceiverPort);
            peerSP = null;
        }
        return new RouteSelection(peerTCP, allocatedSPLabel, peerSP, sendPort);
    }

    /**
     * 共识消息统一走这里发出。
     * HotStuff / ISS-HotStuff 各自只负责构造自己的 message task，不再复制发送壳子。
     */
    protected final void dispatchConsensusTask(AbstractMessageTask task, RouteSelection routeSelection) {
        task.StartTime = getCurrentTime();
        // 普通 TCP 没有 SPLabel，但绝不能因此走零时延直发。所有 HotStuff/ISS 消息都进入
        // 同一套真实分片路径，ConsensusTimeBreakdown 也就能继续记录实际发送端占用。
        sendDataFragment(routeSelection.connection, routeSelection.allocatedSPLabel, task,
                getCurrentTime(), routeSelection.sendPort);
    }

    private void recordHotStuffCommit(HotStuffBlock committedBlock, long commitTime) {
        // HotStuff 的 NodeConsensus 记录每个 block 在每个节点上的 commit 时间。
        if (!retainHistoricalConsensusDiagnostics()) {
            return;
        }
        registerConsensusBlock(committedBlock);
        if (NodeConsensus.get(committedBlock).containsKey(this)) {
            return;
        }
        NodeConsensus.get(committedBlock).put(this, commitTime);
        if (committedBlock.getTransactionCount() > 0) {
            NodeConsensus.get(committedBlock).put(this, commitTime);
        }
        // BlockConsensus 在 HotStuff 中记录 Node 1 对应的 commit 时间。
        if (this.nodeID == 1) {
            BlockConsensus.put(committedBlock, Math.toIntExact(commitTime));
        }
    }

    private int leaderForView(long view) {
        return (int) (((view - 1) % NUM_OF_NODES) + 1);
    }

    private void printLeaderCommitHeight(HotStuffBlock committedBlock, HotStuffBlock proposalBlock, long consensusTime) {
        if (!ENABLE_HOTSTUFF_LOG || committedBlock == null || proposalBlock == null) {
            return;
        }
        // 只让本 view leader 打印一次高度，避免每个 replica commit 时都刷屏。
        if (this.nodeID != leaderForView(proposalBlock.getView())) {
            return;
        }
        if (!printedCommitHeights.add(committedBlock.getHeight())) {
            return;
        }
        long commitTime = getCurrentTime();
        System.out.println(new StringBuilder("HotStuff Commit Height:")
                .append(committedBlock.getHeight())
                // 把 Height / Time / TxnCount 放在一起，便于直接从控制台日志观察区块交易数随时间的变化。
                .append(" Time:")
                .append(commitTime)
                .append(" TxnCount:")
                .append(committedBlock.getTransactionCount())
                .append(" View:")
                .append(proposalBlock.getView())
                .append(" Leader:")
                .append(this.nodeID)
                .append(" Block:")
                .append(committedBlock.getId())
                .append(" ConsensusTime:")
                .append(consensusTime));
        if (HOTSTUFF_COMMIT_SUMMARY_FILE != null) {
            // 独立 CSV 只保留画图最需要的三列，避免后续 Python 再从大日志里做脆弱的正则提取。
            HOTSTUFF_COMMIT_SUMMARY_FILE.println(new StringBuilder()
                    .append(committedBlock.getHeight())
                    .append(",")
                    .append(commitTime)
                    .append(",")
                    .append(committedBlock.getTransactionCount()));
            HOTSTUFF_COMMIT_SUMMARY_FILE.flush();
        }
    }

    /**
     * 普通 HotStuff 单链状态与 ISS segment-local 状态共享的最小骨架。
     * 这里不放 epoch/segment/SN 等字段，因为那些只属于 ISS 编排层。
     */
    protected static class HotStuffCoreState {
        protected final Map<Integer, HotStuffBlock> knownBlocks = new HashMap<>();
        protected final Map<Integer, Set<Integer>> voteCollectors = new HashMap<>();
        protected final Map<Integer, QuorumCertificate> quorumCertificates = new HashMap<>();
        protected final Set<Long> proposedViews = new HashSet<>();
        protected final Set<Long> certifiedViews = new HashSet<>();
        // 某个 block 一旦达到 quorum，不应因为迟到 vote 或重复 self-vote 再重复安排 QC 聚合任务。
        protected final Set<Integer> qcBuildScheduledBlockIds = new HashSet<>();
        // 同一个已识别的 committed block 也只能安排一次“执行后再 finality”的处理任务。
        protected final Set<Integer> commitExecutionScheduledBlockIds = new HashSet<>();

        protected long currentView = 0L;
        protected long lastVotedView = -1L;
        protected QuorumCertificate highQC;
        protected QuorumCertificate lockedQC;

        protected void resetState() {
            knownBlocks.clear();
            voteCollectors.clear();
            quorumCertificates.clear();
            proposedViews.clear();
            certifiedViews.clear();
            qcBuildScheduledBlockIds.clear();
            commitExecutionScheduledBlockIds.clear();
            currentView = 0L;
            lastVotedView = -1L;
            highQC = null;
            lockedQC = null;
        }
    }

    /**
     * 共识消息统一使用的选路结果。
     * 提升为 protected static 后，ISS-HotStuff 可直接复用，不再维护自己的复制版本。
     */
    protected static class RouteSelection {
        protected final TCP connection;
        protected final SPLabel allocatedSPLabel;
        protected final SP peerSP;
        protected final int sendPort;

        private RouteSelection(TCP connection, SPLabel allocatedSPLabel, SP peerSP, int sendPort) {
            this.connection = connection;
            this.allocatedSPLabel = allocatedSPLabel;
            this.peerSP = peerSP;
            this.sendPort = sendPort;
        }
    }
}
