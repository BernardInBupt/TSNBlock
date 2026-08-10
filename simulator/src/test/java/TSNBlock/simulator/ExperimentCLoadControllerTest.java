package TSNBlock.simulator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import TSNBlock.node.traffic.BlockchainTransactionManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Focused unit coverage for ExperimentC's exact ramp arithmetic and global idempotence. */
class ExperimentCLoadControllerTest {
    @AfterEach
    void resetController() {
        ExperimentCLoadController.reset();
        BlockchainTransactionManager.reset();
    }

    @Test
    void rampsExactlyAtEveryTwentyCycles() {
        ExperimentCLoadController.start();
        assertEquals("1XBase", ExperimentCLoadController.formattedCurrentMultiplier());

        for (int cycle = 1; cycle <= 19; cycle++) {
            ExperimentCLoadController.recordCompletedCycle("cycle-" + cycle, cycle);
        }
        assertEquals(19, ExperimentCLoadController.completedCycles());
        assertEquals("1XBase", ExperimentCLoadController.formattedCurrentMultiplier());

        ExperimentCLoadController.recordCompletedCycle("cycle-20", 20L);
        assertEquals("1.5XBase", ExperimentCLoadController.formattedCurrentMultiplier());

        for (int cycle = 21; cycle <= 1000; cycle++) {
            ExperimentCLoadController.recordCompletedCycle("cycle-" + cycle, cycle);
        }
        assertEquals(1000, ExperimentCLoadController.completedCycles());
        assertEquals("26XBase", ExperimentCLoadController.formattedCurrentMultiplier());
        assertEquals(520.0d, ExperimentCLoadController.currentRateScale());
        assertEquals(26.0d, ExperimentCLoadController.currentUniformRatePerFlowTxPerSec());
    }

    @Test
    void duplicateCycleAndQcIdsDoNotChangeCounters() {
        ExperimentCLoadController.start();
        ExperimentCLoadController.recordCompletedCycle("hotstuff-height-1", 1L);
        ExperimentCLoadController.recordCompletedCycle("hotstuff-height-1", 2L);
        assertEquals(1, ExperimentCLoadController.completedCycles());

        for (int id = 1; id <= 9; id++) {
            ExperimentCLoadController.recordFullBlockQc(id);
        }
        ExperimentCLoadController.recordFullBlockQc(9);
        assertEquals(9, ExperimentCLoadController.fullBlockQcCount());
        assertFalse(ExperimentCLoadController.isStopReached());

        ExperimentCLoadController.recordFullBlockQc(10);
        assertEquals(10, ExperimentCLoadController.fullBlockQcCount());
        assertTrue(ExperimentCLoadController.isStopReached());
        ExperimentCLoadController.recordFullBlockQc(11);
        assertEquals(10, ExperimentCLoadController.fullBlockQcCount());
    }

    @Test
    void rampInvalidatesEarlierGeneratorGeneration() {
        BlockchainTransactionManager.reset();
        ExperimentCLoadController.start();
        long oldGeneration = BlockchainTransactionManager.currentGeneratorGeneration();
        for (int cycle = 1; cycle <= 20; cycle++) {
            ExperimentCLoadController.recordCompletedCycle("generation-cycle-" + cycle, cycle);
        }
        long currentGeneration = BlockchainTransactionManager.currentGeneratorGeneration();
        assertEquals(oldGeneration + 1L, currentGeneration);
        assertFalse(BlockchainTransactionManager.isCurrentGeneratorGeneration(oldGeneration));
        assertTrue(BlockchainTransactionManager.isCurrentGeneratorGeneration(currentGeneration));
    }

    @Test
    void memoryTrackerRecordsObservedHeapSamplesWithoutSchedulingProtocolWork() {
        ExperimentCMemoryTracker.start();
        ExperimentCMemoryTracker.observe("TEST", 123L);

        ExperimentCMemoryTracker.Snapshot snapshot = ExperimentCMemoryTracker.snapshot();
        assertTrue(snapshot.sampleCount() >= 2);
        assertTrue(snapshot.peakHeapCommittedBytes() > 0L);
        assertTrue(snapshot.peakHeapUsedBytes() > 0L);
        ExperimentCMemoryTracker.reset();
    }
}
