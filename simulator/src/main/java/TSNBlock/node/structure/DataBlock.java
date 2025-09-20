package TSNBlock.node.structure;

public class DataBlock {
    /**
     * the Block size, relative with propagation_delay
     */
    protected final long size;
    /**
     * The target block propagation finished time in milliseconds.
     */
    public long propagationFinished;
    /**
     * Instantiates a new DataBlock.
     */
    public DataBlock(long size) {
        this.size = size;
    }
}
