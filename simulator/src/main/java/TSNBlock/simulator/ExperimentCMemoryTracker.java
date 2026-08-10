package TSNBlock.simulator;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;

/**
 * Low-frequency JVM heap sampling for ExperimentC.
 *
 * <p>Sampling occurs only at load-ramp boundaries, full-block QCs and stop, so it does not add a
 * simulator task or retain protocol objects. The reported maximum is an observed process-local
 * heap maximum, not a forced-GC measurement; this is the useful value when verifying that a
 * long-running load ramp no longer grows with historical committed transactions.</p>
 */
public final class ExperimentCMemoryTracker {
    private static final MemoryMXBean MEMORY_BEAN = ManagementFactory.getMemoryMXBean();

    private static boolean active;
    private static long peakHeapUsedBytes;
    private static long peakHeapCommittedBytes;
    private static long finalHeapUsedBytes;
    private static long finalHeapCommittedBytes;
    private static int sampleCount;

    private ExperimentCMemoryTracker() {
    }

    public static synchronized void start() {
        active = true;
        peakHeapUsedBytes = 0L;
        peakHeapCommittedBytes = 0L;
        finalHeapUsedBytes = 0L;
        finalHeapCommittedBytes = 0L;
        sampleCount = 0;
        observe("START", 0L);
    }

    public static synchronized void observe(String reason, long simulationTime) {
        if (!active) {
            return;
        }
        MemoryUsage heap = MEMORY_BEAN.getHeapMemoryUsage();
        finalHeapUsedBytes = heap.getUsed();
        finalHeapCommittedBytes = heap.getCommitted();
        peakHeapUsedBytes = Math.max(peakHeapUsedBytes, finalHeapUsedBytes);
        peakHeapCommittedBytes = Math.max(peakHeapCommittedBytes, finalHeapCommittedBytes);
        sampleCount++;
        String line = "ExperimentC MemorySample Reason:" + reason
                + " SimulationTime:" + simulationTime
                + " HeapUsedBytes:" + finalHeapUsedBytes
                + " HeapCommittedBytes:" + finalHeapCommittedBytes
                + " PeakHeapUsedBytes:" + peakHeapUsedBytes
                + " PeakHeapCommittedBytes:" + peakHeapCommittedBytes;
        System.out.println(line);
        if (Main.DEBUGGER_TEXT_FILE != null) {
            Main.DEBUGGER_TEXT_FILE.println(line);
            Main.DEBUGGER_TEXT_FILE.flush();
        }
    }

    public static synchronized Snapshot snapshot() {
        return new Snapshot(
                peakHeapUsedBytes,
                peakHeapCommittedBytes,
                finalHeapUsedBytes,
                finalHeapCommittedBytes,
                sampleCount
        );
    }

    public static synchronized void reset() {
        active = false;
        peakHeapUsedBytes = 0L;
        peakHeapCommittedBytes = 0L;
        finalHeapUsedBytes = 0L;
        finalHeapCommittedBytes = 0L;
        sampleCount = 0;
    }

    public record Snapshot(
            long peakHeapUsedBytes,
            long peakHeapCommittedBytes,
            long finalHeapUsedBytes,
            long finalHeapCommittedBytes,
            int sampleCount
    ) {
    }
}
