package TSNBlock.node.traffic;

import TSNBlock.node.node.End;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.BlockchainTransactionBatchFlushTask;
import TSNBlock.node.task.BlockchainTransactionGeneratorTask;
import TSNBlock.simulator.ISSProcessingRatioDiagnosisCollector;
import TSNBlock.simulator.TimeSensitiveTransactionLatencyCollector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Simulator.getSimulatedEnds;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * 区块链交易到达与广播管理器。
 * 交易到达使用一般流量模型的可配置倍率；入口节点先本地记录交易，再把它广播到全区块链网络。
 *
 * 当前版本新增了一层“按 ingress 节点聚合广播”的状态机，目标是减少：
 * 1. 每笔交易都立即 fan-out 到所有副本时产生的任务数；
 * 2. 每笔交易单独走 TCP/MPTCP/MTU 分片时的发送与调度开销；
 * 3. 因此带来的长跑墙钟时间膨胀。
 */
public final class BlockchainTransactionManager {
    private static final List<BlockchainTransactionFlow> FLOWS = new ArrayList<>();
    /**
     * ExperimentC ramp generation. A ramp never removes already queued simulator tasks; instead it
     * advances this token and lets old generator tasks become no-ops. This preserves already emitted
     * transactions while ensuring every future arrival is sampled exactly once at the new rate.
     */
    private static long generatorGeneration;
    /**
     * 每个 ingress 节点各自维护一份待发送批次状态。
     *
     * 这里明确按 ingress 分片，而不是全局只维护一个大窗口，原因是：
     * - 每条区块链交易流一开始就绑定一个固定 ingress；
     * - 用户要求的语义是“每个 ingress 节点每轮 flush 时，对每个目标只发 1 条批量消息”；
     * - 因此窗口边界、flush timer 和幂等 generation 也都应按 ingress 独立维护。
     */
    private static final Map<Integer, PendingBatchState> PENDING_BATCH_STATES = new HashMap<>();

    private BlockchainTransactionManager() {
    }

    public static void reset() {
        FLOWS.clear();
        PENDING_BATCH_STATES.clear();
        generatorGeneration = 0L;
    }

    public static void startIfEnabled() {
        if (!ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC) {
            return;
        }
        FLOWS.clear();
        PENDING_BATCH_STATES.clear();
        generatorGeneration = 0L;
        List<End> blockchainEnds = new ArrayList<>(getSimulatedEnds());
        if (blockchainEnds.isEmpty()) {
            return;
        }
        Random selector = new Random(BACKGROUND_TRAFFIC_RANDOM_SEED ^ 0x5DEECE66DL);
        for (int flowId = 1; flowId <= BLOCKCHAIN_TRANSACTION_FLOW_COUNT; flowId++) {
            End ingress = blockchainEnds.get(selector.nextInt(blockchainEnds.size()));
            BlockchainTransactionFlow flow = new BlockchainTransactionFlow(
                    flowId,
                    ingress,
                    BACKGROUND_TRAFFIC_RANDOM_SEED + flowId * 7919L
            );
            FLOWS.add(flow);
            scheduleFirstArrival(flow);
        }
        if (ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG) {
            System.out.println("Blockchain transaction flows started:" + FLOWS.size()
                    + " time:" + getCurrentTime());
        }
    }

    public static void emit(BlockchainTransactionFlow flow) {
        End ingress = flow.getIngressNode();
        boolean timeSensitive = flow.sampleTimeSensitive();
        Transaction transaction = new Transaction(
                ingress.getBlock(),
                ingress,
                getCurrentTime(),
                BLOCKCHAIN_TRANSACTION_PAYLOAD_BYTES,
                flow.sampleValue(),
                flow.sampleFee(),
                timeSensitive
        );
        // Generation time is the user-visible start time of a TimeSensitive transaction.
        // The collector deliberately stores this before any ingress batching or network propagation.
        TimeSensitiveTransactionLatencyCollector.recordGenerated(transaction);
        // 这里是交易全局唯一的生成点；只在这里增加 offered-load/backlog，
        // 不能在 100 个副本各自 receiveTransaction 时重复累计。
        ISSProcessingRatioDiagnosisCollector.recordTransactionGenerated(transaction.getId(), getCurrentTime());
        // 入口节点先记录本地交易。这个时刻不因“是否采用批量广播”而改变：
        // 1. ingress 本地 TxnPool 观察到交易的时间仍然是原始生成时刻；
        // 2. ISSHotStuff 的 RAW_ARRIVAL 记账、epoch gate 唤醒也仍从这里开始；
        // 3. 我们只推迟“向其它副本传播普通交易”的时间，不推迟 ingress 本地看见交易的时间。
        ingress.receiveTransaction(transaction);

        // <= 0 时显式回退旧语义：普通交易与时间敏感交易都逐笔立即广播。
        if (BLOCKCHAIN_TRANSACTION_BATCH_BROADCAST_INTERVAL <= 0L) {
            ingress.broadcastTransaction(transaction);
            if (ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG) {
                System.out.println("Blockchain transaction emit immediate flow:" + flow.getFlowId()
                        + " ingress:" + ingress.getNodeID()
                        + " txn:" + transaction.getId()
                        + " timeSensitive:" + timeSensitive
                        + " time:" + getCurrentTime());
            }
            return;
        }

        PendingBatchState batchState = pendingBatchStateOf(ingress);
        batchState.pendingTransactions.add(transaction);

        if (timeSensitive) {
            if (ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG) {
                System.out.println("Blockchain transaction time-sensitive flush triggered flow:" + flow.getFlowId()
                        + " ingress:" + ingress.getNodeID()
                        + " txn:" + transaction.getId()
                        + " batchSizeBeforeFlush:" + batchState.pendingTransactions.size()
                        + " time:" + getCurrentTime());
            }
            flushPendingBatchNowAndRestartWindow(batchState, "time_sensitive");
            return;
        }

        if (!batchState.windowActive) {
            armBatchWindow(batchState, getCurrentTime(), "ordinary_first_tx");
        }

        if (ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG) {
            System.out.println("Blockchain transaction queued flow:" + flow.getFlowId()
                    + " ingress:" + ingress.getNodeID()
                    + " txn:" + transaction.getId()
                    + " timeSensitive:false"
                    + " batchSize:" + batchState.pendingTransactions.size()
                    + " nextDeadline:" + batchState.activeDeadline
                    + " generation:" + batchState.activeGeneration
                    + " time:" + getCurrentTime());
        }
    }

    /**
     * 定时 flush task 的统一入口。
     *
     * 这里不能简单地“任务一到点就发送”，因为时间敏感交易可能已经提前 flush 并重开新窗口：
     * - 旧窗口的 task 这时就必须失效；
     * - 否则它会把上一轮已经清空的批次重复发送一次。
     */
    public static void runScheduledBatchFlush(BlockchainTransactionBatchFlushTask task) {
        if (task == null || !(task.getScheduledNode() instanceof End)) {
            return;
        }
        PendingBatchState batchState = PENDING_BATCH_STATES.get(task.getScheduledNode().getNodeID());
        if (batchState == null) {
            return;
        }
        if (!batchState.windowActive) {
            return;
        }
        if (task.getGeneration() != batchState.activeGeneration) {
            return;
        }
        if (task.getScheduledFlushDeadline() != batchState.activeDeadline) {
            return;
        }
        completeTimerDrivenWindow(batchState);
    }

    private static void scheduleFirstArrival(BlockchainTransactionFlow flow) {
        long startTime = Math.max(getCurrentTime(), BACKGROUND_TRAFFIC_START_TIME);
        scheduleNextArrival(flow, startTime, generatorGeneration);
    }

    /** Called by the ExperimentC controller after a completed-cycle load step. */
    public static void applyExperimentCLoadMultiplier(double multiplierXBase) {
        if (!(multiplierXBase > 0.0d) || Double.isInfinite(multiplierXBase) || Double.isNaN(multiplierXBase)) {
            throw new IllegalArgumentException("Invalid ExperimentC multiplier=" + multiplierXBase);
        }
        BLOCKCHAIN_TRANSACTION_RATE_RATIO = EXPERIMENT_C_BASE_RATE_SCALE * multiplierXBase;
        generatorGeneration++;
        long generation = generatorGeneration;
        long currentTime = getCurrentTime();
        // FLOWS retains deterministic creation order, so all 100 sources receive the same step at the
        // same simulation instant without changing their independent random sequences or ingress nodes.
        for (BlockchainTransactionFlow flow : FLOWS) {
            scheduleNextArrival(flow, currentTime, generation);
        }
    }

    public static boolean isCurrentGeneratorGeneration(long generation) {
        return generation == generatorGeneration;
    }

    public static long currentGeneratorGeneration() {
        return generatorGeneration;
    }

    public static void scheduleNextArrival(BlockchainTransactionFlow flow, long fromTime, long generation) {
        if (flow == null || generation != generatorGeneration) {
            return;
        }
        long nextArrivalTime = flow.sampleNextArrivalTime(fromTime);
        if (nextArrivalTime <= BACKGROUND_TRAFFIC_END_TIME) {
            putTaskAbsoluteTime(
                    new BlockchainTransactionGeneratorTask(flow.getIngressNode(), flow, nextArrivalTime, generation),
                    nextArrivalTime
            );
        }
    }

    private static PendingBatchState pendingBatchStateOf(End ingress) {
        return PENDING_BATCH_STATES.computeIfAbsent(
                ingress.getNodeID(),
                ignored -> new PendingBatchState(ingress)
        );
    }

    /**
     * 开启一轮新的聚合窗口。
     *
     * 普通交易采用懒启动：
     * - 只有当窗口当前未激活、且收到一笔新的普通交易时才真正建 timer。
     *
     * 时间敏感 flush 后则采用“立刻重启下一窗”：
     * - 下一轮 500ms 从 flush 时刻开始算；
     * - 即便此时窗口里还没有普通交易，也先把 deadline 固定下来，
     *   让后续 500ms 内到达的普通交易都进入同一轮新窗口。
     */
    private static void armBatchWindow(PendingBatchState batchState, long windowStartTime, String reason) {
        batchState.windowActive = true;
        batchState.activeDeadline = windowStartTime + BLOCKCHAIN_TRANSACTION_BATCH_BROADCAST_INTERVAL;
        batchState.activeGeneration++;
        putTaskAbsoluteTime(
                new BlockchainTransactionBatchFlushTask(
                        batchState.ingressNode,
                        batchState.activeGeneration,
                        batchState.activeDeadline,
                        batchState.activeDeadline
                ),
                batchState.activeDeadline
        );
        if (ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG) {
            System.out.println("Blockchain transaction batch window armed ingress:" + batchState.ingressNode.getNodeID()
                    + " reason:" + reason
                    + " nextDeadline:" + batchState.activeDeadline
                    + " generation:" + batchState.activeGeneration
                    + " time:" + getCurrentTime());
        }
    }

    /**
     * 时间敏感交易触发的立即 flush。
     *
     * 这里有一个和普通 timer flush 不同的关键语义：
     * - flush 完当前批次后，不是简单回到 idle；
     * - 而是立刻从“本次 flush 时刻”重新开始一轮新的 500ms 窗口。
     *
     * 这样就满足了你刚刚确认的要求：
     * “时间敏感触发 flush 后，500ms 的计时从 flush 开始算”。
     */
    private static void flushPendingBatchNowAndRestartWindow(PendingBatchState batchState, String reason) {
        long flushTime = getCurrentTime();
        List<Transaction> snapshot = snapshotPendingTransactions(batchState);
        if (!snapshot.isEmpty()) {
            batchState.ingressNode.broadcastTransactionBatch(snapshot);
        }

        // 先清空当前批次并失效旧窗口，再从 flush 时刻开启新窗口。
        batchState.pendingTransactions.clear();
        batchState.windowActive = false;
        batchState.activeDeadline = -1L;
        armBatchWindow(batchState, flushTime, "post_" + reason + "_flush");

        if (ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG) {
            System.out.println("Blockchain transaction batch flushed ingress:" + batchState.ingressNode.getNodeID()
                    + " triggerReason:" + reason
                    + " batchSize:" + snapshot.size()
                    + " nextDeadline:" + batchState.activeDeadline
                    + " generation:" + batchState.activeGeneration
                    + " time:" + flushTime);
        }
    }

    /**
     * 普通 timer 到点后的 flush 逻辑。
     *
     * 这里和时间敏感 flush 的区别是：
     * 1. 普通 timer flush 后恢复成 idle；
     * 2. 不会自动再起一轮空窗口；
     * 3. 若后续还有普通交易到达，再按懒启动方式重新 arm 下一轮窗口。
     */
    private static void completeTimerDrivenWindow(PendingBatchState batchState) {
        long flushTime = getCurrentTime();
        List<Transaction> snapshot = snapshotPendingTransactions(batchState);
        if (!snapshot.isEmpty()) {
            batchState.ingressNode.broadcastTransactionBatch(snapshot);
        }
        batchState.pendingTransactions.clear();
        batchState.windowActive = false;
        batchState.activeDeadline = -1L;
        if (ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG) {
            System.out.println("Blockchain transaction timer window completed ingress:" + batchState.ingressNode.getNodeID()
                    + " batchSize:" + snapshot.size()
                    + " time:" + flushTime);
        }
    }

    private static List<Transaction> snapshotPendingTransactions(PendingBatchState batchState) {
        return new ArrayList<>(batchState.pendingTransactions);
    }

    /**
     * 每个 ingress 节点独立维护的批量广播窗口状态。
     */
    private static final class PendingBatchState {
        private final End ingressNode;
        private final List<Transaction> pendingTransactions = new ArrayList<>();
        /**
         * 当前激活窗口对应的 generation。
         *
         * 每次重新 arm 窗口都会自增一次：
         * - 普通交易首次启动窗口时 +1；
         * - 时间敏感交易提前 flush 并重启窗口时也 +1。
         *
         * 这样旧 timer 就算还留在 future event list 中，执行时也会因为 generation 不匹配而自动失效。
         */
        private long activeGeneration = 0L;
        /**
         * 当前窗口的 deadline。
         *
         * 对普通交易懒启动窗口来说，它表示“首笔普通交易到达后 + interval”；
         * 对时间敏感 flush 后的新窗口来说，它表示“本次 flush 时刻 + interval”。
         */
        private long activeDeadline = -1L;
        private boolean windowActive = false;

        private PendingBatchState(End ingressNode) {
            this.ingressNode = ingressNode;
        }
    }
}
