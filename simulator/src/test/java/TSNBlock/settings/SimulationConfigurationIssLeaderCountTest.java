package TSNBlock.settings;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Regression coverage for fixed ISS P values that numerically match the pre-expansion node count. */
class SimulationConfigurationIssLeaderCountTest {
    private final int originalNodeCount = SimulationConfiguration.NUM_OF_NODES;
    private final int originalParallelLeaderCount = SimulationConfiguration.ISS_PARALLEL_LEADER_COUNT;
    private final int originalBucketCount = SimulationConfiguration.ISS_BUCKET_COUNT;
    private final String originalSystemProperty = System.getProperty("tsn.study.issParallelLeaders");

    @AfterEach
    void restoreConfiguration() {
        SimulationConfiguration.NUM_OF_NODES = originalNodeCount;
        SimulationConfiguration.ISS_PARALLEL_LEADER_COUNT = originalParallelLeaderCount;
        SimulationConfiguration.ISS_BUCKET_COUNT = originalBucketCount;
        if (originalSystemProperty == null) {
            System.clearProperty("tsn.study.issParallelLeaders");
        } else {
            System.setProperty("tsn.study.issParallelLeaders", originalSystemProperty);
        }
    }

    @Test
    void explicitP10DoesNotBecomeOneHundredOwnersWhenNodesExpand() {
        SimulationConfiguration.NUM_OF_NODES = 100;
        SimulationConfiguration.ISS_PARALLEL_LEADER_COUNT = 10;
        SimulationConfiguration.ISS_BUCKET_COUNT = 10;
        System.setProperty("tsn.study.issParallelLeaders", "10");

        SimulationConfiguration.refreshIssDefaultsForNodeCountChange(10);

        assertEquals(10, SimulationConfiguration.ISS_PARALLEL_LEADER_COUNT);
        assertEquals(10, SimulationConfiguration.ISS_BUCKET_COUNT);
    }

    @Test
    void legacyUnspecifiedAllOwnerConfigurationStillFollowsNodeExpansion() {
        SimulationConfiguration.NUM_OF_NODES = 100;
        SimulationConfiguration.ISS_PARALLEL_LEADER_COUNT = 10;
        SimulationConfiguration.ISS_BUCKET_COUNT = 10;
        System.clearProperty("tsn.study.issParallelLeaders");

        SimulationConfiguration.refreshIssDefaultsForNodeCountChange(10);

        assertEquals(100, SimulationConfiguration.ISS_PARALLEL_LEADER_COUNT);
        assertEquals(100, SimulationConfiguration.ISS_BUCKET_COUNT);
    }
}
