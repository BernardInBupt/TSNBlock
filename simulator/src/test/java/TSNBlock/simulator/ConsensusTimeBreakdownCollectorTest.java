package TSNBlock.simulator;

import TSNBlock.node.task.ConsensusProcessingStage;
import TSNBlock.node.task.ConsensusProcessingSubject;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConsensusTimeBreakdownCollectorTest {

    @Test
    void leaderOneAndTwoProposalProcessingRemainIndependentAcrossIntervals() {
        ConsensusTimeBreakdownCollector.reset(1_000L);
        ConsensusTimeBreakdownCollector.recordProcessingSpan(
                "OLGR-BFT",
                3,
                ConsensusProcessingStage.REPLICA_PROCESS_PROPOSAL,
                ConsensusProcessingSubject.REAL,
                1,
                0L,
                100L
        );
        ConsensusTimeBreakdownCollector.recordProcessingSpan(
                "OLGR-BFT",
                3,
                ConsensusProcessingStage.REPLICA_PROCESS_PROPOSAL,
                ConsensusProcessingSubject.REAL,
                2,
                100L,
                250L
        );

        StringWriter buffer = new StringWriter();
        ConsensusTimeBreakdownCollector.dumpCsv(new PrintWriter(buffer));
        String[] rows = buffer.toString().trim().split("\\R");
        assertEquals(10, rows.length);

        assertProposalColumns(rows[0], 100L, 100L, 0L);
        assertProposalColumns(rows[1], 100L, 0L, 100L);
        assertProposalColumns(rows[2], 50L, 0L, 50L);
    }

    private void assertProposalColumns(
            String csvRow,
            long totalProposalTime,
            long leaderOneProposalTime,
            long leaderTwoProposalTime
    ) {
        String[] values = csvRow.split(",", -1);
        assertEquals(23, values.length, "新增 leader 2 列必须追加在旧 CSV 列之后");
        assertEquals(totalProposalTime, Long.parseLong(values[6]));
        assertEquals(leaderOneProposalTime, Long.parseLong(values[7]));
        assertEquals(leaderTwoProposalTime, Long.parseLong(values[22]));
    }
}
