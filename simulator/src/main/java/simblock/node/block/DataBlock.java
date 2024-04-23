package simblock.node.block;

import simblock.node.node.MiningEnd;

public class DataBlock {
    /**
     * the Block size, relative with propagation_delay
     */
    protected final long size;
    /**
     * Instantiates a new DataBlock.
     */
    public DataBlock(long size) {
        this.size = size;
    }
}
