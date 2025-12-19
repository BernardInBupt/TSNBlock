package TSNBlock.node.structure;

import TSNBlock.node.node.MiningEnd;

/**
 * @author: Bernard
 * @date: 2021/7/18 20:06
 * @description:不可篡改的交易
 */
public class transactionSmall {
    /**
     * The sending entity.
     */
    public final MiningEnd from;
    /**
     * The receiving entity.
     */
    public final MiningEnd to;

    /**
     * The fee for miner.
     */
    public final float fee;
    /**
     * The volume that transfer.
     */
    public final float volume;


    /**
     * Instantiates a new Abstract message task.
     *
     * @param from the sending entity
     * @param to   the receiving entity
     */
    public transactionSmall(MiningEnd from, MiningEnd to, float fee, float volume) {
        this.from = from;
        this.to = to;
        this.fee = fee;
        this.volume = volume;
    }

}
