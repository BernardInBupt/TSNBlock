package TSNBlock.node.consensus;

import TSNBlock.node.node.MiningEnd;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.PoW_GHOSTBlock;

import TSNBlock.node.task.EthMiningTask;

import java.math.BigInteger;

import static TSNBlock.settings.SimulationConfiguration.ENABLE_DEBBUGER_LOG;
import static TSNBlock.settings.SimulationConfiguration.INTERVAL;
import static TSNBlock.simulator.Main.random;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;

/**
 * The type Proof of work In Eth.
 */
@SuppressWarnings("unused")
public class ProofOfWorkEth extends AbstractConsensusAlgo {
    public ProofOfWorkEth(MiningEnd selfMiningEnd) {
        super(selfMiningEnd);
    }

    /**
     * Mints a new block by simulating Proof of Work.
     */
    @Override
    public EthMiningTask minting() {
        MiningEnd selfMiningEnd = (MiningEnd) super.getSelfNode();
        PoW_GHOSTBlock parent = (PoW_GHOSTBlock) selfMiningEnd.getBlock();
        BigInteger difficulty = parent.getNextDifficulty();
        double p = 1.0 / difficulty.doubleValue();
        double u = random.nextDouble();
        long interval = (long) (Math.log(u) / Math.log(
                1.0 - p) / selfMiningEnd.getMiningPower());
        if(interval< INTERVAL){
            if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println(interval);
        }
        return p <= Math.pow(2, -53) ? null : new EthMiningTask(selfMiningEnd, interval, difficulty, selfMiningEnd.generateUncleA(), selfMiningEnd.generateUncleB());
    }

    /**
     * Tests if the receivedBlock is valid with regards to the current block. The receivedBlock
     * is valid if it is an instance of a Proof of Work block and the received block needs to have
     * a bigger difficulty than its parent next difficulty and a bigger total difficulty compared to
     * the current block.
     *
     * @param receivedBlock the received block
     * @param currentBlock  the current block
     * @return true if block is valid false otherwise
     */
    @Override
    public boolean isReceivedBlockValid(Block receivedBlock, Block currentBlock) {
        if (!(receivedBlock instanceof PoW_GHOSTBlock)) {//需要是个正常的块
            return false;
        }
        PoW_GHOSTBlock recPoWBlock = (PoW_GHOSTBlock) receivedBlock;
        PoW_GHOSTBlock currPoWBlock = (PoW_GHOSTBlock) currentBlock;
        int receivedBlockHeight = receivedBlock.getHeight();
        PoW_GHOSTBlock receivedBlockParent = receivedBlockHeight == 0 ? null :
                (PoW_GHOSTBlock) receivedBlock.getBlockWithHeight(receivedBlockHeight - 1);

        //TODO - dangerous to split due to short circuit operators being used, refactor?
        return (
                receivedBlockHeight == 0 ||
                        recPoWBlock.getDifficulty().compareTo(receivedBlockParent.getNextDifficulty()) >= 0//新块难度需要合规
        ) && (
                currentBlock == null ||
                        recPoWBlock.getTotalDifficulty().compareTo(currPoWBlock.getTotalDifficulty()) > 0//创世块合法
        );
    }

    @Override
    public PoW_GHOSTBlock genesisBlock() {
        return PoW_GHOSTBlock.genesisBlock(((MiningEnd)this.getSelfNode()));
    }
}
