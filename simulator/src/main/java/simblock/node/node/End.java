package simblock.node.node;

import simblock.node.block.Block;
import simblock.node.consensus.AbstractConsensusAlgo;
import simblock.node.task.*;

import java.util.Random;

import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Main.*;
import static simblock.simulator.Timer.getCurrentTime;
import static simblock.simulator.Timer.putTask;

public abstract class End extends Node {
    /**
     * Coin that the Node has been rewarded.
     */
    // TODO verify
    protected float balance;
    /**
     * Gets balance.
     *
     * @return the balance
     */
    public float getBalance() { return this.balance; }
    /**
     * The consensus algorithm used by the node.
     */
    protected AbstractConsensusAlgo consensusAlgo;
    /**
     * The current minting task
     */
    protected AbstractMintingTask mintingTask = null;

    public End(int nodeID, int regionID, String routingTableName, int numConnection, String consensusAlgoName) {
        super(nodeID, regionID, routingTableName, numConnection);
        this.balance = 0;
        // try {
        //     this.consensusAlgo = (AbstractConsensusAlgo) Class.forName(consensusAlgoName).getConstructor(
        //             End.class).newInstance(this);
        // } catch (Exception e) {
        //     e.printStackTrace();
        // }
    }
    /**
     * addBalance.
     */
    public void addBalance(float coin) {
        if(coin>0) {
            this.balance += coin;
        }
    }
    /**
     * Gets the consensus algorithm.
     *
     * @return the consensus algorithm. See {@link AbstractConsensusAlgo}
     */
    @SuppressWarnings("unused")
    public AbstractConsensusAlgo getConsensusAlgo() {
        return this.consensusAlgo;
    }
    /**
     * Generates a new minting task and registers it
     */
    public void minting() {
        AbstractMintingTask task = this.consensusAlgo.minting();
        this.mintingTask = task;
        if (task != null) {
            putTask(task);
        }
    }
    /**
     * Logs the provided block to the logfile.
     *
     * @param newBlock the block to be logged
     */
    protected void printAddBlock(Block newBlock) {
        if(!PRINTADDBLOCK)
            return;
        OUT_JSON_FILE.print("{");
        OUT_JSON_FILE.print("\"kind\":\"add-block\",");
        OUT_JSON_FILE.print("\"content\":{");
        OUT_JSON_FILE.print("\"timestamp\":" + getCurrentTime() + ",");
        OUT_JSON_FILE.print("\"node-id\":" + this.getNodeID() + ",");
        OUT_JSON_FILE.print("\"block-id\":" + newBlock.getId());
        OUT_JSON_FILE.print("}");
        OUT_JSON_FILE.print("},");
        OUT_JSON_FILE.flush();
    }

}
