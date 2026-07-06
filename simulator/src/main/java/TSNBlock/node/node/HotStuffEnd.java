package TSNBlock.node.node;

import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.HotStuffBlock;
import TSNBlock.node.structure.QuorumCertificate;
import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.HotStuffProposalTask;
import TSNBlock.node.task.HotStuffVoteTask;
import TSNBlock.node.task.HotStuffGenesisTask;

import java.util.*;

import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * Chain HotStuff 共识终端。
 * 第一版采用固定轮转 leader，不实现 timeout/new-view certificate。
 */
public class HotStuffEnd extends ElectEnd {
    // 本节点已知的 HotStuff 区块、投票和 QC，按 block id 做缓存以适应网络乱序。
    private final Map<Integer, HotStuffBlock> knownBlocks = new HashMap<>();
    private final Map<Integer, Set<Integer>> voteCollectors = new HashMap<>();
    private final Map<Integer, QuorumCertificate> quorumCertificates = new HashMap<>();
    private final Set<Long> proposedViews = new HashSet<>();
    // 一个 view 只生成一个 QC，同时只允许驱动一次 nextView。
    private final Set<Long> certifiedViews = new HashSet<>();
    // 仅用于 ENABLE_HOTSTUFF_LOG，保证每个提交高度只由 leader 打印一次。
    private final Set<Integer> printedCommitHeights = new HashSet<>();

    // HotStuff 安全状态：highQC 用于选择提案父块，lockedQC 用于投票安全检查。
    private long currentView = 0L;
    private long lastVotedView = -1L;
    private QuorumCertificate highQC;
    private QuorumCertificate lockedQC;

    public HotStuffEnd(
            int nodeID,
            int numConnection,
            int regionID,
            String routingTableName,
            String consensusAlgoName,
            boolean candidateFlag
    ) {
        super(nodeID, numConnection, regionID, routingTableName, consensusAlgoName, candidateFlag);
    }

    @Override
    public void reset() {
        super.reset();
        knownBlocks.clear();
        voteCollectors.clear();
        quorumCertificates.clear();
        proposedViews.clear();
        certifiedViews.clear();
        printedCommitHeights.clear();
        currentView = 0L;
        lastVotedView = -1L;
        highQC = null;
        lockedQC = null;
    }

    @Override
    public void genesisBlock() {
        if (MESSAGESCHEDULEDMODE) {
            throw new UnsupportedOperationException("HotStuff first version does not support MESSAGESCHEDULEDMODE");
        }
        // 只有仿真入口节点主动生成 genesis，后续节点通过 proposal 携带的父链认识它。
        HotStuffBlock genesis = (HotStuffBlock) this.consensusAlgo.genesisBlock();
        registerConsensusBlock(genesis);
        registerKnownBlock(genesis);
        QuorumCertificate genesisQC = new QuorumCertificate(genesis, 0L, Collections.singleton(this.getNodeID()));
        quorumCertificates.put(genesis.getId(), genesisQC);
        highQC = genesisQC;
        lockedQC = genesisQC;
        currentView = 1L;
        if (leaderForView(currentView) == this.getNodeID()) {
            putTaskAbsoluteTime(new HotStuffGenesisTask(this, getCurrentTime()), getCurrentTime());
        }
    }

    @Override
    public void nextBlock() {
        if (MESSAGESCHEDULEDMODE) {
            throw new UnsupportedOperationException("HotStuff first version does not support MESSAGESCHEDULEDMODE");
        }
        if (this.block != null && this.block.getHeight() >= END_BLOCK_HEIGHT) {
            return;
        }
        nextView(Math.max(1L, currentView));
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
        currentView = Math.max(currentView, view);
        // 固定轮转 leader：非本 view leader 只更新 view，不主动提案。
        if (leaderForView(view) != this.getNodeID()) {
            throw new IllegalStateException(
                    "HotStuff non-leader tried to propose view " + view
                            + ", node=" + this.getNodeID()
                            + ", leader=" + leaderForView(view)
            );
        }
        if (!proposedViews.add(view)) {
            throw new IllegalStateException(
                    "HotStuff duplicated proposal for view " + view
                            + ", node=" + this.getNodeID()
            );
        }
        proposeBlock(view);
    }

    private void proposeBlock(long view) {
        // Chain HotStuff 的新提案总是扩展 highQC 证明过的最高区块。
        HotStuffBlock parent = highQC == null ? null : highQC.getCertifiedBlock();
        HotStuffBlock proposalBlock = new HotStuffBlock(parent, this, getCurrentTime(), 160L, this.TxnPool, view, highQC);
        registerConsensusBlock(proposalBlock);
        registerKnownBlock(proposalBlock);
        // leader 本地处理自己的 b.justify，和 replica 收到 proposal 后的路径保持一致。
        processProposalJustify(proposalBlock);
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
        this.TxnPool.clear();
    }

    private void handleProposal(HotStuffProposalTask proposalTask) {
		// Replicas Do
        HotStuffBlock proposalBlock = proposalTask.getProposalBlock();
        registerKnownBlock(proposalBlock);
        currentView = Math.max(currentView, proposalBlock.getView());
        // 先执行原文 safeNode 判断，通过后再处理 b.justify。
        if (!isSafeToVote(proposalBlock)) {
            return;
        }
        processProposalJustify(proposalBlock);
        // 每次看到新 proposal 都检查是否形成 b* <- b'' <- b' <- b 的 3-chain commit。
        tryCommit(proposalBlock);
		// 过期view不投票
        // if (proposalBlock.getView() <= lastVotedView) {
        //     return;
        // }
        // lastVotedView = proposalBlock.getView();
        sendVoteToNextLeader(proposalBlock);
    }

    private void handleVote(HotStuffVoteTask voteTask) {
        HotStuffBlock votedBlock = voteTask.getVotedBlock();
        registerKnownBlock(votedBlock);
        // 下一 view 的 leader 收集 2f+1 票后形成 QC，并用它驱动下一轮提案。
        Set<Integer> voters = voteCollectors.computeIfAbsent(votedBlock.getId(), ignored -> new HashSet<>());
        if (!voters.add(voteTask.getFrom().getNodeID())) {
			voters.add(votedBlock.getProposer().getNodeID());
            return;
        }
        if (quorumCertificates.containsKey(votedBlock.getId())) {
            return;
        }
        if (voters.size() < quorumSize()) {
            return;
        }
		// QC 不加强
        if (!certifiedViews.add(votedBlock.getView())) {
            return;
        }
        QuorumCertificate qc = new QuorumCertificate(votedBlock, votedBlock.getView(), voters);
        quorumCertificates.put(votedBlock.getId(), qc);
        adoptQC(qc);
        nextView(votedBlock.getView() + 1);
    }

    private void onProposalAcceptedLocally(HotStuffBlock proposal) {
        // leader 对自己的 proposal 也投一票，避免少算本节点投票。
        if (!isSafeToVote(proposal)) {
            return;
        }
        lastVotedView = Math.max(lastVotedView, proposal.getView());
        sendVoteToNextLeader(proposal);
    }

    private void sendProposalToPeer(HotStuffEnd peer, HotStuffBlock proposal) {
        RouteSelection routeSelection = selectRoute(peer.getNodeID());
        HotStuffProposalTask task = new HotStuffProposalTask(
                this,
                peer,
                DATA_SIZE_PP,
                proposal,
                proposal.getTime(),
                proposal.getView(),
                routeSelection.peerSP,
                routeSelection.allocatedSPLabel
        );
        task.StartTime = getCurrentTime();
        if (routeSelection.allocatedSPLabel == null) {
            task.EndSendMessage(getCurrentTime(), 0, true);
        } else {
            sendDataFragment(routeSelection.connection, routeSelection.allocatedSPLabel, task, getCurrentTime(), routeSelection.sendPort);
        }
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
        RouteSelection routeSelection = selectRoute(nextLeaderId);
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
        task.StartTime = getCurrentTime();
        if (routeSelection.allocatedSPLabel == null) {
            task.EndSendMessage(getCurrentTime(), 0, true);
        } else {
            sendDataFragment(routeSelection.connection, routeSelection.allocatedSPLabel, task, getCurrentTime(), routeSelection.sendPort);
        }
    }

    private boolean isSafeToVote(HotStuffBlock proposalBlock) {
        if (proposalBlock == null) {
            return false;
        }
        // #safeNode：高于 lockedQC 的 justify 可以解锁，否则必须扩展 locked block。
        if (lockedQC == null || proposalBlock.getJustifyQC() == null) {
            return true;
        }
        if (proposalBlock.getJustifyQC().getView() > lockedQC.getView()) {
            return true;
        }
        return extendsFrom(proposalBlock, lockedQC.getCertifiedBlock());
    }

    private void processProposalJustify(HotStuffBlock proposalBlock) {
        if (proposalBlock == null || proposalBlock.getJustifyQC() == null) {
            return;
        }
        QuorumCertificate justifyQC = proposalBlock.getJustifyQC();
        quorumCertificates.putIfAbsent(justifyQC.getCertifiedBlock().getId(), justifyQC);
        adoptQC(justifyQC);
        updateLockedQCFromJustify(justifyQC);
    }

    private void updateLockedQCFromJustify(QuorumCertificate justifyQC) {
        HotStuffBlock certifiedBlock = justifyQC.getCertifiedBlock();
        if (certifiedBlock == null || certifiedBlock.getJustifyQC() == null) {
            return;
        }
        QuorumCertificate lockCandidate = certifiedBlock.getJustifyQC();
        if (lockedQC == null || lockCandidate.getView() > lockedQC.getView()) {
            lockedQC = lockCandidate;
        }
    }

    private void adoptQC(QuorumCertificate qc) {
        if (qc == null) {
            return;
        }
        // highQC 表示当前看到的最高 justify，用于下一次 proposal 选择父块。
        if (highQC == null || qc.getView() > highQC.getView()) {
            highQC = qc;
        }
    }

    private void tryCommit(HotStuffBlock proposalBlock) {
        // Chain HotStuff 3-chain commit：b* <- b'' <- b' <- b，其中最低的 b 是提交块。
        HotStuffBlock bStar = proposalBlock;
        QuorumCertificate bStarJustify = bStar.getJustifyQC();
        if (bStar.getParent() == null || bStarJustify == null) {
            return;
        }
        HotStuffBlock bDoublePrime = bStarJustify.getCertifiedBlock();
        if (bDoublePrime == null || bStar.getParent().getId() != bDoublePrime.getId()) {
            return;
        }

        QuorumCertificate bDoublePrimeJustify = bDoublePrime.getJustifyQC();
        if (bDoublePrime.getParent() == null || bDoublePrimeJustify == null) {
            return;
        }
        HotStuffBlock bPrime = bDoublePrimeJustify.getCertifiedBlock();
        if (bPrime == null || bDoublePrime.getParent().getId() != bPrime.getId()) {
            return;
        }

        QuorumCertificate bPrimeJustify = bPrime.getJustifyQC();
        if (bPrime.getParent() == null || bPrimeJustify == null) {
            return;
        }
        HotStuffBlock b = bPrimeJustify.getCertifiedBlock();
        if (b == null || bPrime.getParent().getId() != b.getId()) {
            return;
        }

        receiveBlock(b);
        long consensusTime = getCurrentTime() - b.getTime();
        recordHotStuffCommit(b, consensusTime);
        printLeaderCommitHeight(b, proposalBlock, consensusTime);
    }

    private void recordHotStuffCommit(HotStuffBlock committedBlock, long commitTime) {
        // HotStuff 的 NodeConsensus 记录每个 block 在每个节点上的 commit 时间。
        registerConsensusBlock(committedBlock);
        if (NodeConsensus.get(committedBlock).containsKey(this)) {
            return;
        }
        NodeConsensus.get(committedBlock).put(this, commitTime);
        // BlockConsensus 在 HotStuff 中记录 Node 1 对应的 commit 时间。
        if (this.nodeID == 1) {
            BlockConsensus.put(committedBlock, Math.toIntExact(commitTime));
        }
    }

    private void registerKnownBlock(HotStuffBlock block) {
        if (block == null || knownBlocks.containsKey(block.getId())) {
            return;
        }
        // proposal 可能携带一段父链，递归注册可让乱序消息到达时仍能补齐上下文。
        if (block.getParent() != null) {
            registerKnownBlock(block.getParent());
        }
        knownBlocks.put(block.getId(), block);
        registerConsensusBlock(block);
        if (block.getJustifyQC() != null) {
            quorumCertificates.putIfAbsent(block.getJustifyQC().getCertifiedBlock().getId(), block.getJustifyQC());
        }
    }

    private boolean extendsFrom(HotStuffBlock descendant, HotStuffBlock ancestor) {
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

    private int leaderForView(long view) {
        return (int) (((view - 1) % NUM_OF_NODES) + 1);
    }

    private int quorumSize() {
        return (int) (Math.floor((NUM_OF_NODES - 1) / 3.0) * 2) + 1;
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
        System.out.println(new StringBuilder("HotStuff Commit Height:")
                .append(committedBlock.getHeight())
                .append(" View:")
                .append(proposalBlock.getView())
                .append(" Leader:")
                .append(this.nodeID)
                .append(" Block:")
                .append(committedBlock.getId())
                .append(" Time:")
                .append(getCurrentTime())
                .append(" ConsensusTime:")
                .append(consensusTime));
    }

    private RouteSelection selectRoute(int toNodeId) {
        // 复用现有 EndRoutingTable/MPTCP 路由选择逻辑，让 HotStuff 消息走同一套网络仿真。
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

    private static class RouteSelection {
        private final TCP connection;
        private final SPLabel allocatedSPLabel;
        private final SP peerSP;
        private final int sendPort;

        private RouteSelection(TCP connection, SPLabel allocatedSPLabel, SP peerSP, int sendPort) {
            this.connection = connection;
            this.allocatedSPLabel = allocatedSPLabel;
            this.peerSP = peerSP;
            this.sendPort = sendPort;
        }
    }
}
