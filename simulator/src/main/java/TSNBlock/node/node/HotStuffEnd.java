package TSNBlock.node.node;

import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.HotStuffBlock;
import TSNBlock.node.structure.QuorumCertificate;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.HotStuffGenesisTask;
import TSNBlock.node.task.HotStuffProposalTask;
import TSNBlock.node.task.HotStuffVoteTask;

import java.util.*;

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
        proposeBlock(view);
    }

    private void proposeBlock(long view) {
        // Chain HotStuff 的新提案总是扩展 highQC 证明过的最高区块。
        HotStuffBlock parent = localState.highQC == null ? null : localState.highQC.getCertifiedBlock();
        Set<Transaction> selectedTransactions = selectTransactionsForBlock();
        long blockSize = HotStuffBlock.calculatePackedBlockSize(selectedTransactions.size());
        HotStuffBlock proposalBlock = new HotStuffBlock(parent, this, getCurrentTime(), blockSize, selectedTransactions, view, localState.highQC);
        registerConsensusBlock(proposalBlock);
        registerKnownBlock(localState, proposalBlock);
        // leader 创建 proposal 后立即锁定交易，pending 共识期间不会再次被本节点打包。
        lockTransactionsForBlock(proposalBlock);
        // leader 本地处理自己的 b.justify，和 replica 收到 proposal 后的路径保持一致。
        processProposalJustify(localState, proposalBlock);
        // leader 本地也观察自己的 proposal，这样主节点能完成并打印本地 commit。
        tryCommit(proposalBlock);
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
        // 先执行原文 safeNode 判断，通过后再处理 b.justify。
        if (!isSafeToVote(localState, proposalBlock)) {
            return;
        }
        processProposalJustify(localState, proposalBlock);
        // proposal 通过 safeNode 后才锁交易；若父链随消息第一次到达，也一起锁住未提交祖先块交易。
        lockTransactionsForProposalChain(proposalBlock);
        // 每次看到新 proposal 都检查是否形成 b* <- b'' <- b' <- b 的 3-chain commit。
        tryCommit(proposalBlock);
        sendVoteToNextLeader(proposalBlock);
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
        // 下一 view 的 leader 收集 2f+1 票后形成 QC，并用它驱动下一轮提案。
        QuorumCertificate qc = collectVoteAndBuildQC(localState, votedBlock);
        if (qc == null) {
            return;
        }
        long nextProposalView = votedBlock.getView() + 1;
        localState.currentView = Math.max(localState.currentView, nextProposalView);
        if (isBestEffortLikeMode() && !shouldStartBestEffortBlock()) {
            return;
        }
        nextView(nextProposalView);
    }

    private void onProposalAcceptedLocally(HotStuffBlock proposal) {
        // leader 对自己的 proposal 也投一票，避免少算本节点投票。
        if (!isSafeToVote(localState, proposal)) {
            return;
        }
        localState.lastVotedView = Math.max(localState.lastVotedView, proposal.getView());
        sendVoteToNextLeader(proposal);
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
        if (routeSelection.allocatedSPLabel == null) {
            task.EndSendMessage(getCurrentTime(), 0);
        } else {
            sendDataFragment(routeSelection.connection, routeSelection.allocatedSPLabel, task, getCurrentTime(), routeSelection.sendPort);
        }
    }

    private void tryCommit(HotStuffBlock proposalBlock) {
        HotStuffBlock committedBlock = findThreeChainCommittedBlock(proposalBlock);
        if (committedBlock == null) {
            return;
        }
        receiveBlock(committedBlock);
        long consensusTime = getCurrentTime() - committedBlock.getTime();
        recordHotStuffCommit(committedBlock, consensusTime);
        printLeaderCommitHeight(committedBlock, proposalBlock, consensusTime);
    }

    private void recordHotStuffCommit(HotStuffBlock committedBlock, long commitTime) {
        // HotStuff 的 NodeConsensus 记录每个 block 在每个节点上的 commit 时间。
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
