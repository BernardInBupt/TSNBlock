package TSNBlock.simulator;

import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static TSNBlock.settings.SimulationConfiguration.TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US;

class TimeSensitiveTransactionLatencyCollectorTest {

    @BeforeEach
    void resetCollector() {
        Transaction.resetLatestIdCounter();
        Block.resetLatestIdCounter();
        TimeSensitiveTransactionLatencyCollector.reset(1_000_000L);
    }

    @Test
    void ordinaryTransactionsAreIgnoredAndEarliestReplicaCompletionWins() {
        Transaction ordinary = transaction(20L, false);
        Transaction timeSensitive = transaction(100L, true);
        TimeSensitiveTransactionLatencyCollector.recordGenerated(ordinary);
        TimeSensitiveTransactionLatencyCollector.recordGenerated(timeSensitive);

        Block laterBlock = block(timeSensitive);
        Block earlierBlock = block(timeSensitive);
        TimeSensitiveTransactionLatencyCollector.recordFirstCommitExecuteCompletion(laterBlock, 8, 800_100L);
        TimeSensitiveTransactionLatencyCollector.recordFirstCommitExecuteCompletion(earlierBlock, 3, 700_100L);

        TimeSensitiveTransactionLatencyCollector.Snapshot snapshot =
                TimeSensitiveTransactionLatencyCollector.snapshot();
        assertEquals(1, snapshot.generatedTimeSensitiveTxnCount());
        assertEquals(1, snapshot.completedTimeSensitiveTxnCount());
        assertEquals(1, snapshot.exceededTimeSensitiveTxnCount());
        assertEquals(700_000L, snapshot.timeCumulativeValueUs());

        String[] values = transactionRows().get(timeSensitive.getId());
        assertEquals("700100", values[2]);
        assertEquals("700000", values[3]);
        assertEquals("3", values[8]);
        assertEquals(Integer.toString(earlierBlock.getId()), values[9]);
    }

    @Test
    void strictThresholdAndGenerationIntervalsAreAppliedExactly() {
        Transaction exactThreshold = transaction(0L, true);
        Transaction oneMicrosecondOver = transaction(100_000L, true);
        Transaction uncommitted = transaction(999_999L, true);
        TimeSensitiveTransactionLatencyCollector.recordGenerated(exactThreshold);
        TimeSensitiveTransactionLatencyCollector.recordGenerated(oneMicrosecondOver);
        TimeSensitiveTransactionLatencyCollector.recordGenerated(uncommitted);

        TimeSensitiveTransactionLatencyCollector.recordFirstCommitExecuteCompletion(
                block(exactThreshold), 1, TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US
        );
        TimeSensitiveTransactionLatencyCollector.recordFirstCommitExecuteCompletion(
                block(oneMicrosecondOver), 2,
                100_000L + TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US + 1L
        );

        TimeSensitiveTransactionLatencyCollector.Snapshot snapshot =
                TimeSensitiveTransactionLatencyCollector.snapshot();
        assertEquals(3, snapshot.generatedTimeSensitiveTxnCount());
        assertEquals(2, snapshot.completedTimeSensitiveTxnCount());
        assertEquals(1, snapshot.uncommittedTimeSensitiveTxnCount());
        assertEquals(1, snapshot.exceededTimeSensitiveTxnCount());
        assertEquals(TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US + 1L, snapshot.timeCumulativeValueUs());

        Map<Integer, String[]> rows = transactionRows();
        assertEquals("false", rows.get(exactThreshold.getId())[5]);
        assertEquals("0", rows.get(exactThreshold.getId())[6]);
        assertEquals("true", rows.get(oneMicrosecondOver.getId())[5]);
        assertEquals(
                Long.toString(TIME_SENSITIVE_EXPECTED_ON_CHAIN_INTERVAL_US + 1L),
                rows.get(oneMicrosecondOver.getId())[6]
        );
        assertEquals("29", rows.get(uncommitted.getId())[7]);
        assertEquals("", rows.get(uncommitted.getId())[2]);
        assertEquals("0", rows.get(uncommitted.getId())[6]);
    }

    @Test
    void intervalTotalsEqualPerTransactionContributionsAndResetClearsState() {
        Transaction first = transaction(0L, true);
        Transaction second = transaction(500_000L, true);
        Transaction third = transaction(900_000L, true);
        TimeSensitiveTransactionLatencyCollector.recordGenerated(first);
        TimeSensitiveTransactionLatencyCollector.recordGenerated(second);
        TimeSensitiveTransactionLatencyCollector.recordGenerated(third);
        TimeSensitiveTransactionLatencyCollector.recordFirstCommitExecuteCompletion(block(first), 1, 600_000L);
        TimeSensitiveTransactionLatencyCollector.recordFirstCommitExecuteCompletion(block(second), 2, 900_000L);

        long transactionTotal = transactionRows().values().stream()
                .mapToLong(values -> Long.parseLong(values[6]))
                .sum();
        StringWriter intervalBuffer = new StringWriter();
        TimeSensitiveTransactionLatencyCollector.dumpIntervalCsv(new PrintWriter(intervalBuffer));
        String[] lines = intervalBuffer.toString().trim().split("\\R");
        assertEquals(31, lines.length, "one header plus thirty fixed ExperimentB intervals");
        long intervalTotal = 0L;
        int uncommitted = 0;
        for (int index = 1; index < lines.length; index++) {
            String[] values = lines[index].split(",", -1);
            assertEquals(index - 1, Integer.parseInt(values[0]));
            intervalTotal += Long.parseLong(values[7]);
            uncommitted += Integer.parseInt(values[6]);
        }
        assertEquals(transactionTotal, intervalTotal);
        assertEquals(1, uncommitted);

        TimeSensitiveTransactionLatencyCollector.reset(1_000_000L);
        TimeSensitiveTransactionLatencyCollector.Snapshot reset = TimeSensitiveTransactionLatencyCollector.snapshot();
        assertEquals(0, reset.generatedTimeSensitiveTxnCount());
        assertEquals(0L, reset.timeCumulativeValueUs());
    }

    private static Transaction transaction(long generationTimeUs, boolean timeSensitive) {
        return new Transaction(null, null, generationTimeUs, 1L, 0.0d, 0.0d, timeSensitive);
    }

    private static Block block(Transaction transaction) {
        return new Block(null, null, 0L, 1L, Set.of(transaction));
    }

    private static Map<Integer, String[]> transactionRows() {
        StringWriter buffer = new StringWriter();
        TimeSensitiveTransactionLatencyCollector.dumpTransactionCsv(new PrintWriter(buffer), "TEST");
        String[] lines = buffer.toString().trim().split("\\R");
        assertTrue(lines.length >= 1);
        return java.util.Arrays.stream(lines)
                .skip(1)
                .map(line -> line.split(",", -1))
                .collect(Collectors.toMap(values -> Integer.parseInt(values[0]), values -> values));
    }
}
