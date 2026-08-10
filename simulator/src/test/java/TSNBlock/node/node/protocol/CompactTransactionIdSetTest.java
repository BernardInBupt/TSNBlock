package TSNBlock.node.node.protocol;

import org.junit.jupiter.api.Test;
import TSNBlock.node.node.End;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.structure.Block;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CompactTransactionIdSetTest {
    @Test
    void tracksDenseIdsWithoutBoxedHashSetEntries() {
        CompactTransactionIdSet ids = new CompactTransactionIdSet();

        assertTrue(ids.add(0));
        assertTrue(ids.add(795_195));
        assertFalse(ids.add(795_195));
        assertTrue(ids.contains(0));
        assertTrue(ids.contains(795_195));
        assertFalse(ids.contains(795_196));
        assertEquals(2, ids.size());

        assertTrue(ids.remove(0));
        assertFalse(ids.contains(0));
        assertEquals(1, ids.size());
        ids.clear();
        assertTrue(ids.isEmpty());
    }

    @Test
    void tracksAcceptedBlockMembershipByStableBlockId() {
        CompactBlockIdSet blocks = new CompactBlockIdSet();
        TestEnd proposer = new TestEnd(1);
        Block first = new Block(null, proposer, 1L, 256L);

        assertTrue(blocks.add(first));
        assertTrue(blocks.contains(first));
        assertFalse(blocks.add(first));
        blocks.clear();
        assertFalse(blocks.contains(first));
    }

    private static final class TestEnd extends End {
        private TestEnd(int nodeId) {
            super(nodeId, 0, EndRoutingTable.class.getName(), 0, "");
        }
    }
}
