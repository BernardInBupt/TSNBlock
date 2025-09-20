package TSNBlock.node.consensus;

import TSNBlock.node.node.ElectEnd;
import TSNBlock.node.node.End;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.PBFTBlock;
import TSNBlock.node.task.AbstractMintingTask;

/**
 * The type Proof of work In Eth.
 */
@SuppressWarnings("unused")
public class PBFT extends AbstractConsensusAlgo {
    public PBFT(End selfElectEnd) {
        super(selfElectEnd);
    }

    @Override
    public AbstractMintingTask minting() {
        return null;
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
        if (!(receivedBlock instanceof PBFTBlock)) {//需要是个正常的块
            return false;
        }
        PBFTBlock recPoWBlock = (PBFTBlock) receivedBlock;
        PBFTBlock currPoWBlock = (PBFTBlock) currentBlock;
        int receivedBlockHeight = receivedBlock.getHeight();
        PBFTBlock receivedBlockParent = receivedBlockHeight == 0 ? null :
                (PBFTBlock) receivedBlock.getBlockWithHeight(receivedBlockHeight - 1);

        //TODO - dangerous to split due to short circuit operators being used, refactor?
        return (
                receivedBlockHeight == 0 || true //新块难度需要合规
        ) && (
                currentBlock == null || true //创世块合法
        );
    }

    @Override
    public PBFTBlock genesisBlock() {
        return PBFTBlock.genesisBlock(((ElectEnd)this.getSelfNode()));
    }
}
