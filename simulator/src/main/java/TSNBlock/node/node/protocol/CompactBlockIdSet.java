package TSNBlock.node.node.protocol;

import TSNBlock.node.structure.Block;

import java.util.BitSet;

/**
 * Compact per-replica membership index for blocks that have reached local finality.
 *
 * <p>Every block id is globally allocated, non-negative and reset at experiment reset. End nodes
 * only use {@code acceptedBlock} for membership checks and reset; they never enumerate the set.
 * Replacing a HashSet&lt;Block&gt; with this bitset therefore preserves duplicate-finality and parent-chain
 * stopping semantics while avoiding one HashMap node per committed block at every replica.</p>
 */
public final class CompactBlockIdSet {
    private final BitSet blockIds = new BitSet();

    public boolean add(Block block) {
        if (block == null || blockIds.get(block.getId())) {
            return false;
        }
        blockIds.set(block.getId());
        return true;
    }

    public boolean contains(Block block) {
        return block != null && blockIds.get(block.getId());
    }

    public void clear() {
        blockIds.clear();
    }
}
