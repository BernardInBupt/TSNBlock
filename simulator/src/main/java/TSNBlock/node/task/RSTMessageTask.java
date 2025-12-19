package TSNBlock.node.task;

import TSNBlock.node.structure.Block;
import TSNBlock.node.node.MiningEnd;

/**
 * @author: Bernard
 * @date: 2021/5/10 17:33
 * @description:自建，未实现
 */

/**
 * The type RST message task deny receive.
 */
public class RSTMessageTask extends AbstractMessageTask {
    /**
     * The sending entity.
     */
    public final MiningEnd from;
    /**
     * The receiving entity.
     */
    private final MiningEnd to;
    /**
     * The block to  be received.
     */
    private final Block block;

    /**
     * Instantiates a new Rec message task.
     *
     * @param from  the sending node
     * @param to    the receiving node
     * @param block the block to be received
     */
    public RSTMessageTask(MiningEnd from, MiningEnd to, Block block) {
        super(from, to, 1460, null);
        this.from = from;
        this.to = to;
        this.block = block;
    }

    /**
     * Gets the block to be received.
     *
     * @return the block
     */
    public Block getBlock() {
        return this.block;
    }
    /**
     * Make Transation Stop
     */
    @Override
    public void run() {
        super.run();
    }
}

