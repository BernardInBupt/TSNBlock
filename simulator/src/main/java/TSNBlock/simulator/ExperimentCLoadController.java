package TSNBlock.simulator;

import TSNBlock.node.traffic.BlockchainTransactionManager;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import static TSNBlock.settings.SimulationConfiguration.EXPERIMENT_C_BASE_RATE_SCALE;
import static TSNBlock.settings.SimulationConfiguration.EXPERIMENT_C_UNIFORM_RATE_PER_FLOW_TX_PER_SEC;
import static TSNBlock.settings.SimulationConfiguration.EXPERIMENT_C_FULL_BLOCK_QC_TARGET;
import static TSNBlock.settings.SimulationConfiguration.EXPERIMENT_C_LOAD_STEP_TENTHS;
import static TSNBlock.settings.SimulationConfiguration.EXPERIMENT_C_CYCLE_INTERVAL;

/**
 * ExperimentC 的唯一全局阶梯加压控制器。
 *
 * <p>协议副本会重复观察同一个 QC 和同一个 logical commit，因此这里绝不能按“收到次数”计数。
 * 全部入口都以 block/cycle 的稳定 ID 去重，只有 node 1 的连续提交前缀会报告周期。倍率用十分之一
 * 的整数保存，因此默认的 {@code +0.5XBase} 阶梯以及通过 JVM 参数覆盖的其它十分之一倍率都没有
 * 浮点累计误差。</p>
 */
public final class ExperimentCLoadController {
    private static final Object LOCK = new Object();
    private static final Set<String> SEEN_CYCLE_IDS = new HashSet<>();
    private static final Set<Integer> SEEN_FULL_BLOCK_IDS = new HashSet<>();

    private static boolean active;
    private static boolean stopReached;
    private static int completedCycles;
    private static int fullBlockQcCount;
    /** 10 means 1.0XBase, 15 means 1.5XBase, and so on. */
    private static int multiplierTenths = 10;

    private ExperimentCLoadController() {
    }

    public static void start() {
        synchronized (LOCK) {
            active = true;
            stopReached = false;
            completedCycles = 0;
            fullBlockQcCount = 0;
            multiplierTenths = 10;
            SEEN_CYCLE_IDS.clear();
            SEEN_FULL_BLOCK_IDS.clear();
        }
    }

    public static void reset() {
        synchronized (LOCK) {
            active = false;
            stopReached = false;
            completedCycles = 0;
            fullBlockQcCount = 0;
            multiplierTenths = 10;
            SEEN_CYCLE_IDS.clear();
            SEEN_FULL_BLOCK_IDS.clear();
        }
    }

    public static boolean isActive() {
        synchronized (LOCK) {
            return active;
        }
    }

    public static boolean isStopReached() {
        synchronized (LOCK) {
            return active && stopReached;
        }
    }

    /** Registers one protocol cycle after its unique global commit boundary has been reached. */
    public static void recordCompletedCycle(String cycleId, long simulationTime) {
        if (cycleId == null) {
            return;
        }
        int oldTenths;
        int newTenths;
        int completed;
        synchronized (LOCK) {
            if (!active || !SEEN_CYCLE_IDS.add(cycleId)) {
                return;
            }
            completedCycles++;
            if (completedCycles % EXPERIMENT_C_CYCLE_INTERVAL != 0) {
                return;
            }
            oldTenths = multiplierTenths;
            multiplierTenths += EXPERIMENT_C_LOAD_STEP_TENTHS;
            newTenths = multiplierTenths;
            completed = completedCycles;
        }

        // Replacing generator tasks is deliberately outside the controller lock: scheduling can execute
        // user-visible simulator code, while this controller only owns deterministic counting state.
        BlockchainTransactionManager.applyExperimentCLoadMultiplier(newTenths / 10.0d);
        ExperimentCMemoryTracker.observe("LOAD_RAMP_" + completed, simulationTime);
        String line = "ExperimentC LoadRamp CompletedCycles:" + completed
                + " OldMultiplierXBase:" + formatMultiplier(oldTenths)
                + " NewMultiplierXBase:" + formatMultiplier(newTenths)
                + " RateScale:" + formatDouble(EXPERIMENT_C_BASE_RATE_SCALE * newTenths / 10.0d)
                + " UniformRatePerFlowTxPerSec:"
                + formatDouble(EXPERIMENT_C_UNIFORM_RATE_PER_FLOW_TX_PER_SEC * newTenths / 10.0d)
                + " SimulationTime:" + simulationTime;
        System.out.println(line);
        if (Main.DEBUGGER_TEXT_FILE != null) {
            Main.DEBUGGER_TEXT_FILE.println(line);
            Main.DEBUGGER_TEXT_FILE.flush();
        }
    }

    /** Counts only a caller-validated full real user block QC. */
    public static void recordFullBlockQc(int blockId) {
        recordFullBlockQc(blockId, -1L);
    }

    /** Counts a caller-validated full real user block QC and samples heap at the same boundary. */
    public static void recordFullBlockQc(int blockId, long simulationTime) {
        int count;
        synchronized (LOCK) {
            if (!active || stopReached || !SEEN_FULL_BLOCK_IDS.add(blockId)) {
                return;
            }
            fullBlockQcCount++;
            count = fullBlockQcCount;
            if (fullBlockQcCount >= EXPERIMENT_C_FULL_BLOCK_QC_TARGET) {
                stopReached = true;
            }
        }
        ExperimentCMemoryTracker.observe("FULL_BLOCK_QC_" + count, simulationTime);
    }

    public static int completedCycles() {
        synchronized (LOCK) {
            return completedCycles;
        }
    }

    public static int fullBlockQcCount() {
        synchronized (LOCK) {
            return fullBlockQcCount;
        }
    }

    public static double currentMultiplierXBase() {
        synchronized (LOCK) {
            return multiplierTenths / 10.0d;
        }
    }

    public static double currentRateScale() {
        return EXPERIMENT_C_BASE_RATE_SCALE * currentMultiplierXBase();
    }

    public static double currentUniformRatePerFlowTxPerSec() {
        return EXPERIMENT_C_UNIFORM_RATE_PER_FLOW_TX_PER_SEC * currentMultiplierXBase();
    }

    public static String formattedCurrentMultiplier() {
        synchronized (LOCK) {
            return formatMultiplier(multiplierTenths);
        }
    }

    private static String formatMultiplier(int tenths) {
        return String.format(Locale.ROOT, "%.1fXBase", tenths / 10.0d).replace(".0XBase", "XBase");
    }

    private static String formatDouble(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
