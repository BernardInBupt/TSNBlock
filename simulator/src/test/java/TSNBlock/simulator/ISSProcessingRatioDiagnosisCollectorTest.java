package TSNBlock.simulator;

import TSNBlock.node.task.ConsensusProcessingStage;
import TSNBlock.node.task.ConsensusProcessingSubject;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ISSProcessingRatioDiagnosisCollectorTest {

    @Test
    void processingComponentsRemainExactWhenTaskCrossesIntervals() {
        ISSProcessingRatioDiagnosisCollector.reset(1_000L);
        ISSProcessingRatioDiagnosisCollector.recordProcessingSpan(
                "ISS-HOTSTUFF",
                1,
                ConsensusProcessingStage.LEADER_BUILD_BLOCK,
                ConsensusProcessingSubject.REAL,
                10,
                0,
                50L,
                250L
        );

        StringWriter buffer = new StringWriter();
        ISSProcessingRatioDiagnosisCollector.dumpCsv(new PrintWriter(buffer));
        String[] lines = buffer.toString().trim().split("\\R");
        assertEquals(10, lines.length, "一个节点必须固定输出 10 个区间");

        String[] headers = ISSProcessingRatioDiagnosisCollector.csvHeader().split(",");
        for (String line : lines) {
            String[] values = line.split(",", -1);
            assertEquals(headers.length, values.length, "表头与数据列必须严格对齐");
            Map<String, String> row = row(headers, values);
            long fixed = Long.parseLong(row.get("FixedProcessingTime"));
            long perTransaction = Long.parseLong(row.get("PerTransactionProcessingTime"));
            long perVote = Long.parseLong(row.get("PerVoteProcessingTime"));
            long processing = Long.parseLong(row.get("ProcessingTime"));
            assertEquals(processing, fixed + perTransaction + perVote);
        }

        Map<String, String> first = row(headers, lines[0].split(",", -1));
        Map<String, String> second = row(headers, lines[1].split(",", -1));
        Map<String, String> third = row(headers, lines[2].split(",", -1));
        assertEquals(50L, Long.parseLong(first.get("ProcessingTime")));
        assertEquals(100L, Long.parseLong(second.get("ProcessingTime")));
        assertEquals(50L, Long.parseLong(third.get("ProcessingTime")));
    }

    @Test
    void tailDummyLifecycleCountsOnlyTheConfiguredDummyIndex() {
        ISSProcessingRatioDiagnosisCollector.reset(1_000L);
        ISSProcessingRatioDiagnosisCollector.recordProposalBroadcast(
                "ISS-HOTSTUFF", 1, 101, ConsensusProcessingSubject.TAIL_DUMMY,
                0, 7, 0, 3, 100L
        );
        ISSProcessingRatioDiagnosisCollector.recordQuorumReached("ISS-HOTSTUFF", 1, 101, 180L);
        ISSProcessingRatioDiagnosisCollector.recordQcBuilt("ISS-HOTSTUFF", 1, 101, 200L);
        ISSProcessingRatioDiagnosisCollector.recordSegmentStarted("ISS-HOTSTUFF", 1, 7, 0, 50L);
        ISSProcessingRatioDiagnosisCollector.recordSegmentCommitReady("ISS-HOTSTUFF", 1, 7, 0, 190L);
        ISSProcessingRatioDiagnosisCollector.recordSegmentConsensusCompleted("ISS-HOTSTUFF", 1, 7, 0, 200L);

        StringWriter buffer = new StringWriter();
        ISSProcessingRatioDiagnosisCollector.dumpCsv(new PrintWriter(buffer));
        String[] headers = ISSProcessingRatioDiagnosisCollector.csvHeader().split(",");
        long dummy3Count = 0L;
        long completedSegments = 0L;
        long tailQcToCommit = 0L;
        for (String line : buffer.toString().trim().split("\\R")) {
            Map<String, String> row = row(headers, line.split(",", -1));
            dummy3Count += Long.parseLong(row.get("Dummy3ToQcCount"));
            completedSegments += Long.parseLong(row.get("CompletedSegmentCount"));
            tailQcToCommit += Long.parseLong(row.get("TailQcToContiguousCommitTime"));
        }
        assertEquals(1L, dummy3Count);
        assertEquals(1L, completedSegments);
        assertEquals(0L, tailQcToCommit, "commit 早于 final dummy QC 时不能产生负跨度");
        assertTrue(buffer.toString().contains("ISS-HOTSTUFF"));
    }

    private static Map<String, String> row(String[] headers, String[] values) {
        Map<String, String> result = new HashMap<>();
        for (int index = 0; index < headers.length; index++) {
            result.put(headers[index], values[index]);
        }
        return result;
    }
}
