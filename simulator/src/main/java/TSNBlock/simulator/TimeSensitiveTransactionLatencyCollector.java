package TSNBlock.simulator;

import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.Transaction;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static TSNBlock.settings.SimulationConfiguration.TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US;
import static TSNBlock.settings.SimulationConfiguration.TIME_SENSITIVE_LATENCY_INTERVAL_COUNT;

/**
 * Collects a single canonical on-chain latency for each TimeSensitive transaction.
 *
 * <p>OLGR/ISS may recognize Three-Chain logical finality before their simulated
 * {@code REPLICA_COMMIT_EXECUTE} task finishes. The requested metric deliberately uses the latter:
 * a transaction becomes on-chain only when the first replica finishes that background execution.
 * Multiple replicas execute the same block, so the first callback wins by transaction ID and later
 * callbacks are ignored. This prevents a 100-node run from counting one transaction 100 times.</p>
 */
public final class TimeSensitiveTransactionLatencyCollector {
    private static final Object LOCK = new Object();
    private static final Map<Integer, Record> RECORDS = new HashMap<>();

    private static long experimentEndTimeUs = 1L;
    private static boolean transactionCsvDumped;
    private static boolean intervalCsvDumped;

    private TimeSensitiveTransactionLatencyCollector() {
    }

    /** Clears all experiment-scoped state before a fresh simulator run. */
    public static void reset(long stopTimeUs) {
        synchronized (LOCK) {
            RECORDS.clear();
            experimentEndTimeUs = Math.max(1L, stopTimeUs);
            transactionCsvDumped = false;
            intervalCsvDumped = false;
        }
    }

    /** Records the canonical transaction generation timestamp for a TimeSensitive transaction. */
    public static void recordGenerated(Transaction transaction) {
        if (transaction == null || !transaction.isTimeSensitive()) {
            return;
        }
        synchronized (LOCK) {
            RECORDS.putIfAbsent(transaction.getId(), new Record(transaction.getId(), transaction.getTime()));
        }
    }

    /**
     * Records the first completed replica commit/execute event for every TimeSensitive transaction
     * in a block. The simulator executes tasks in timestamp order, therefore the first successful
     * put is the earliest observed completion time.
     */
    public static void recordFirstCommitExecuteCompletion(Block block, int nodeId, long completionTimeUs) {
        if (block == null || block.getTransactions().isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            for (Transaction transaction : block.getTransactions()) {
                if (transaction == null || !transaction.isTimeSensitive()) {
                    continue;
                }
                Record record = RECORDS.get(transaction.getId());
                if (record == null) {
                    continue;
                }
                if (completionTimeUs < record.generationTimeUs) {
                    throw new IllegalStateException(
                            "TimeSensitive completion precedes generation: transaction=" + transaction.getId()
                                    + " generation=" + record.generationTimeUs
                                    + " completion=" + completionTimeUs
                    );
                }
                // Tasks normally execute in timestamp order, but the metric must stay correct even
                // when a unit test or a future scheduler reports replicas out of order. Keep the
                // globally earliest completed replica rather than merely the first callback seen.
                if (!record.completed || completionTimeUs < record.firstCompletionTimeUs) {
                    record.completed = true;
                    record.firstCompletionTimeUs = completionTimeUs;
                    record.firstCompletionNodeId = nodeId;
                    record.blockId = block.getId();
                }
            }
        }
    }

    public static Snapshot snapshot() {
        synchronized (LOCK) {
            int generated = RECORDS.size();
            int completed = 0;
            int exceeded = 0;
            long cumulative = 0L;
            for (Record record : RECORDS.values()) {
                if (!record.completed) {
                    continue;
                }
                completed++;
                if (record.contributionUs() > 0L) {
                    exceeded++;
                    cumulative += record.contributionUs();
                }
            }
            return new Snapshot(generated, completed, generated - completed, exceeded, cumulative);
        }
    }

    public static void dumpTransactionCsv(PrintWriter writer, String protocol) {
        if (writer == null) {
            return;
        }
        synchronized (LOCK) {
            if (transactionCsvDumped) {
                return;
            }
            writer.println("TransactionId,GenerationTime,FirstCommitExecuteCompletionTime,ActualLatencyUs,"
                    + "ExpectedOnChainIntervalUs,ExceededExpectedInterval,CumulativeContributionUs,"
                    + "GenerationIntervalIndex,FirstCompletionNodeId,BlockId,Protocol");
            for (Record record : sortedRecords()) {
                long latency = record.actualLatencyUs();
                writer.println(record.transactionId + ","
                        + record.generationTimeUs + ","
                        + (record.completed ? record.firstCompletionTimeUs : "") + ","
                        + (record.completed ? latency : "") + ","
                        + TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US + ","
                        + record.exceeded() + ","
                        + record.contributionUs() + ","
                        + intervalIndex(record.generationTimeUs) + ","
                        + (record.completed ? record.firstCompletionNodeId : "") + ","
                        + (record.completed ? record.blockId : "") + ","
                        + protocol);
            }
            writer.flush();
            transactionCsvDumped = true;
        }
    }

    public static void dumpIntervalCsv(PrintWriter writer) {
        if (writer == null) {
            return;
        }
        synchronized (LOCK) {
            if (intervalCsvDumped) {
                return;
            }
            IntervalAggregate[] intervals = new IntervalAggregate[TIME_SENSITIVE_LATENCY_INTERVAL_COUNT];
            for (int index = 0; index < intervals.length; index++) {
                intervals[index] = new IntervalAggregate(index);
            }
            for (Record record : RECORDS.values()) {
                IntervalAggregate aggregate = intervals[intervalIndex(record.generationTimeUs)];
                aggregate.generatedCount++;
                if (!record.completed) {
                    aggregate.uncommittedCount++;
                    continue;
                }
                aggregate.completedCount++;
                long contribution = record.contributionUs();
                if (contribution > 0L) {
                    aggregate.exceededCount++;
                    aggregate.cumulativeContributionUs += contribution;
                }
            }
            writer.println("IntervalIndex,IntervalStartTime,IntervalEndTime,GeneratedTimeSensitiveTxnCount,"
                    + "CompletedTimeSensitiveTxnCount,ExceededTimeSensitiveTxnCount,"
                    + "UncommittedTimeSensitiveTxnCount,TimeCumulativeValueUs,TimeCumulativeValueMs");
            for (IntervalAggregate aggregate : intervals) {
                writer.println(aggregate.index + "," + intervalStart(aggregate.index) + ","
                        + intervalEnd(aggregate.index) + "," + aggregate.generatedCount + ","
                        + aggregate.completedCount + "," + aggregate.exceededCount + ","
                        + aggregate.uncommittedCount + "," + aggregate.cumulativeContributionUs + ","
                        + (aggregate.cumulativeContributionUs / 1000.0d));
            }
            writer.flush();
            intervalCsvDumped = true;
        }
    }

    private static List<Record> sortedRecords() {
        List<Record> records = new ArrayList<>(RECORDS.values());
        records.sort(Comparator.comparingInt(record -> record.transactionId));
        return records;
    }

    private static int intervalIndex(long generationTimeUs) {
        long nonNegativeTime = Math.max(0L, generationTimeUs);
        int index = (int) Math.min(
                TIME_SENSITIVE_LATENCY_INTERVAL_COUNT - 1L,
                (nonNegativeTime * TIME_SENSITIVE_LATENCY_INTERVAL_COUNT) / experimentEndTimeUs
        );
        return Math.max(0, index);
    }

    private static long intervalStart(int intervalIndex) {
        return experimentEndTimeUs * intervalIndex / TIME_SENSITIVE_LATENCY_INTERVAL_COUNT;
    }

    private static long intervalEnd(int intervalIndex) {
        return experimentEndTimeUs * (intervalIndex + 1L) / TIME_SENSITIVE_LATENCY_INTERVAL_COUNT;
    }

    public record Snapshot(
            int generatedTimeSensitiveTxnCount,
            int completedTimeSensitiveTxnCount,
            int uncommittedTimeSensitiveTxnCount,
            int exceededTimeSensitiveTxnCount,
            long timeCumulativeValueUs
    ) {
    }

    private static final class Record {
        private final int transactionId;
        private final long generationTimeUs;
        private boolean completed;
        private long firstCompletionTimeUs;
        private int firstCompletionNodeId;
        private int blockId;

        private Record(int transactionId, long generationTimeUs) {
            this.transactionId = transactionId;
            this.generationTimeUs = generationTimeUs;
        }

        private long actualLatencyUs() {
            return completed ? firstCompletionTimeUs - generationTimeUs : 0L;
        }

        private boolean exceeded() {
            return completed && actualLatencyUs() > TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US;
        }

        private long contributionUs() {
            return exceeded() ? actualLatencyUs() : 0L;
        }
    }

    private static final class IntervalAggregate {
        private final int index;
        private int generatedCount;
        private int completedCount;
        private int exceededCount;
        private int uncommittedCount;
        private long cumulativeContributionUs;

        private IntervalAggregate(int index) {
            this.index = index;
        }
    }
}
