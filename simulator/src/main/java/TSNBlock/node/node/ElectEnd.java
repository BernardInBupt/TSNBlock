package TSNBlock.node.node;

import TSNBlock.node.consensus.AbstractConsensusAlgo;
import TSNBlock.node.routing.AbstractRoutingTable;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.BestEffortNextBlockTask;

import java.util.HashMap;
import java.util.Map;

import static TSNBlock.settings.SimulationConfiguration.BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME;
import static TSNBlock.settings.SimulationConfiguration.BEST_EFFORT_WAIT_MIN_TRANSACTIONS;
import static TSNBlock.settings.SimulationConfiguration.Block_Consensus_Mode;
import static TSNBlock.settings.SimulationConfiguration.NUM_OF_NODES;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * BFT 类共识终端的抽象基类。
 * PBFT/HotStuff/ISSHotStuff 共享上链逻辑和共识统计入口。
 */
public abstract class ElectEnd extends End {
    // 节点级完成时间：一个区块被不同共识节点确认时，在这里记录各自 finality。
    public static final Map<Block, Map<ElectEnd, Long>> NodeConsensus = new HashMap<>();
    // 区块级统计：先计数，达到阈值后把 value 替换为区块 finality 时间。
    public static final Map<Block, Integer> BlockConsensus = new HashMap<>();
    // 调度时间早于当前时间时的全局超时次数统计。
    public static long OverTimeTimes = 0;

    // 候选节点标记保留给 PBFT/旧拓扑实验；HotStuff/ISSHotStuff 构造时固定为 false。
    private final boolean candidateFlag;
    // BEST_EFFORT/BEST_EFFORT_WAIT 交易驱动出块等待起点；-1 表示当前没有处于“等交易”状态。
    private long bestEffortWaitStartTime = -1L;
    // 由 50s 兜底任务置位，只对当前 nextBlock 调用生效，用于允许空块出块。
    private boolean bestEffortAllowEmptyBlockOnce = false;

    protected ElectEnd(
            int nodeID,
            int numConnection,
            int regionID,
            String routingTableName,
            String consensusAlgoName,
            boolean candidateFlag
    ) {
        super(nodeID, regionID, routingTableName, numConnection, consensusAlgoName);
        this.candidateFlag = candidateFlag;
        try {
            this.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    End.class).newInstance(this);
            this.consensusAlgo = (AbstractConsensusAlgo) Class.forName(consensusAlgoName).getConstructor(
                    End.class).newInstance(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public boolean isCandidateNode() {
        return candidateFlag;
    }

    @Override
    public void reset() {
        super.reset();
        resetBestEffortWait();
        bestEffortAllowEmptyBlockOnce = false;
    }

    public void receiveBlock(Block block) {
        // 不同 BFT 协议在达成提交后都走这里，统一处理重复块、孤块和主链切换。
        if (acceptedBlock.contains(block)) {
            DEBUGGER_TEXT_FILE.println("Error Why Tell Me TWICE");
            return;
        }
        acceptedBlock.add(block);
        if (this.consensusAlgo.isReceivedBlockValid(block, this.block)) {
            if (this.block == null) {
                acceptBlock(block);
                return;
            }
            if (this.block.getHeight() >= block.getHeight()) {
                addOrphans(block, this.block);
                return;
            }
            if (!this.block.IsValidWhereDifferentParent(block)) {
                this.addOrphans(this.block, block);
                acceptBlock(block);
            } else {
                acceptBlock(block);
            }
        }
    }

    protected void acceptBlock(Block block) {
        super.addToChain(block);
        // 共识完成后再移除交易：pending 阶段只锁定，commit 阶段才真正从 TxnPool 删除。
        commitTransactionsForBlock(block);
        printAddBlock(block);
    }

    protected void registerConsensusBlock(Block block) {
        NodeConsensus.computeIfAbsent(block, ignored -> new HashMap<>());
        BlockConsensus.putIfAbsent(block, 0);
    }

    protected void recordConsensusFinality(Block block, long consensusTime) {
        // 先记录节点级 finality，再在达到 BFT 阈值时写入块级 finality。
        registerConsensusBlock(block);
        if (NodeConsensus.get(block).containsKey(this)) {
            return;
        }
        NodeConsensus.get(block).put(this, consensusTime);
        int countThreshold = ((int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) + 1) - 1;
        int currentValue = BlockConsensus.get(block);
        if (currentValue < countThreshold) {
            BlockConsensus.put(block, currentValue + 1);
        } else if (currentValue == countThreshold) {
            BlockConsensus.put(block, Math.toIntExact(consensusTime));
        }
    }

    public static void addOverTimeTimes() {
        OverTimeTimes++;
    }

    public void runBestEffortNextBlock(boolean allowEmptyBlock) {
        boolean previousAllowEmpty = bestEffortAllowEmptyBlockOnce;
        bestEffortAllowEmptyBlockOnce = allowEmptyBlock;
        try {
            nextBlock();
        } finally {
            bestEffortAllowEmptyBlockOnce = previousAllowEmpty;
        }
    }

    protected boolean shouldStartBestEffortBlock() {
        if (!isBestEffortLikeMode()) {
            return true;
        }
        if (hasBestEffortTriggeringTransactions()) {
            // 当前模式的交易条件已经满足：BEST_EFFORT 是至少1笔，BEST_EFFORT_WAIT 是TimeSensitive或达到X笔。
            resetBestEffortWait();
            return true;
        }
        long currentTime = getCurrentTime();
        boolean fallbackTaskStillValid = bestEffortAllowEmptyBlockOnce && bestEffortWaitStartTime >= 0;
        if (bestEffortWaitStartTime < 0) {
            bestEffortWaitStartTime = currentTime;
        }
        if (fallbackTaskStillValid
                || currentTime - bestEffortWaitStartTime >= BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME) {
            // 等到 GST-10s 后允许出一个空块，避免链在低负载或交易不足X笔时永久停住。
            resetBestEffortWait();
            return true;
        }
        long fallbackTime = bestEffortWaitStartTime + BEST_EFFORT_EMPTY_BLOCK_WAIT_TIME;
        scheduleBestEffortNextBlock(fallbackTime, true);
        return false;
    }

    protected boolean isBestEffortLikeMode() {
        return "BEST_EFFORT".equals(Block_Consensus_Mode) || "BEST_EFFORT_WAIT".equals(Block_Consensus_Mode);
    }

    protected boolean isBestEffortWaitMode() {
        return "BEST_EFFORT_WAIT".equals(Block_Consensus_Mode);
    }

    protected boolean hasBestEffortTriggeringTransactions() {
        if (isBestEffortWaitMode()) {
            // BEST_EFFORT_WAIT 优先响应 TimeSensitive；否则普通交易必须累计到 X 笔才出块。
            return hasPackableTimeSensitiveTransactionForBlock()
                    || countPackableTransactionsForBlock() >= BEST_EFFORT_WAIT_MIN_TRANSACTIONS;
        }
        return hasPackableTransactionForBlock();
    }

    protected boolean shouldWakeBestEffortOnTransaction(Transaction transaction) {
        if (!isBestEffortWaitMode()) {
            // BEST_EFFORT 仍维持旧语义：任意一笔新交易都可以唤醒 leader 重试出块。
            return true;
        }
        if (transaction != null && transaction.isTimeSensitive()) {
            // TimeSensitive 交易绕过 X 笔阈值，收到后立刻唤醒等待中的 leader。
            return true;
        }
        // 普通交易只有在累计达到 X 笔后才唤醒，避免低水位时为每笔交易都排一个重试任务。
        return countPackableTransactionsForBlock() >= BEST_EFFORT_WAIT_MIN_TRANSACTIONS;
    }

    protected void resetBestEffortWait() {
        bestEffortWaitStartTime = -1L;
    }

    protected boolean isBestEffortProposalLeader() {
        return false;
    }

    @Override
    protected void onTransactionAccepted(Transaction transaction) {
        if (!isBestEffortLikeMode()
                || bestEffortWaitStartTime < 0
                || !isBestEffortProposalLeader()
                || !shouldWakeBestEffortOnTransaction(transaction)) {
            return;
        }
        // leader 正在等待交易时，满足当前模式触发条件就立刻重试，不必等 50s 兜底空块。
        scheduleBestEffortNextBlock(getCurrentTime(), false);
    }

    protected void scheduleBestEffortNextBlock(long scheduledTime, boolean allowEmptyBlock) {
        long targetTime = Math.max(getCurrentTime(), scheduledTime);
        putTaskAbsoluteTime(new BestEffortNextBlockTask(this, targetTime, allowEmptyBlock), targetTime);
    }

    /**
     * 返回当前共识节点在实验层使用的统一进度索引。
     *
     * 对 PBFT / HotStuff 来说，这里直接返回当前链高；
     * 对 ISS-HotStuff，子类会把它改写成“连续交付的全局 sequence number”，
     * 这样停止条件、统计输出和可视化摘要就不会把 segment-local 高度误当成全局高度。
     */
    public int getConsensusProgressIndex() {
        return this.block == null ? -1 : this.block.getHeight();
    }

    public abstract void genesisBlock();

    public abstract void nextBlock();

    @Override
    public abstract void receiveMessage(AbstractMessageTask message);
}
