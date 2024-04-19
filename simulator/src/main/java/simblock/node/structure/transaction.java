package simblock.node.structure;

import simblock.node.Node;

/**
 * @author: Bernard
 * @date: 2021/7/18 20:06
 * @description:不可篡改的交易
 */
public class transaction {
    /**
     * The sending entity.
     */
    public final Node from;
    /**
     * The receiving entity.
     */
    public final Node to;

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
    public transaction(Node from, Node to, float fee, float volume) {
        this.from = from;
        this.to = to;
        this.fee = fee;
        this.volume = volume;
    }

}
