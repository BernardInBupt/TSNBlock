package TSNBlock.settings;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_LEADER_BUILD_QC_BASE_TIME;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_PROCESSING_BASELINE_LABEL;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_PROCESSING_CONSTANT_SCALE;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_PROCESSING_LINEAR_SCALE;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_REPLICA_COMMIT_EXECUTE_BASE_TIME;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_REPLICA_COMMIT_EXECUTE_PER_TX_TIME;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME;
import static TSNBlock.settings.SimulationConfiguration.CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME;
import static TSNBlock.settings.SimulationConfiguration.PBFT_REPLICA_PROCESS_VOTE_BASE_TIME;

class ConsensusProcessingConfigurationTest {
    @Test
    void currentProcessingValuesAreTheRebasedOneXConfiguration() {
        assertEquals("1x", CONSENSUS_PROCESSING_BASELINE_LABEL);
        assertEquals(20L, CONSENSUS_PROCESSING_LINEAR_SCALE);
        assertEquals(40L, CONSENSUS_PROCESSING_CONSTANT_SCALE);

        assertEquals(4_000L, CONSENSUS_LEADER_BUILD_BLOCK_BASE_TIME);
        assertEquals(200L, CONSENSUS_LEADER_BUILD_BLOCK_PER_TX_TIME);
        assertEquals(2_400L, CONSENSUS_REPLICA_PROCESS_PROPOSAL_BASE_TIME);
        assertEquals(120L, CONSENSUS_REPLICA_PROCESS_PROPOSAL_PER_TX_TIME);
        assertEquals(800L, CONSENSUS_LEADER_BUILD_QC_BASE_TIME);
        assertEquals(40L, CONSENSUS_LEADER_BUILD_QC_PER_VOTE_TIME);
        assertEquals(8_000L, CONSENSUS_REPLICA_COMMIT_EXECUTE_BASE_TIME);
        assertEquals(600L, CONSENSUS_REPLICA_COMMIT_EXECUTE_PER_TX_TIME);
        assertEquals(1_000L, PBFT_REPLICA_PROCESS_VOTE_BASE_TIME);
    }
}
