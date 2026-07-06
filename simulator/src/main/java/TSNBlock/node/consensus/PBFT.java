package TSNBlock.node.consensus;

import TSNBlock.node.node.End;
import TSNBlock.node.node.PBFTEnd;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.PBFTBlock;
import TSNBlock.node.task.AbstractMintingTask;

/**
 * PBFT 共识适配类。
 * PBFT 的阶段推进在 PBFTEnd 中完成，这里只提供区块校验和 genesis 创建接口。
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
     * PBFT 当前只做最小类型检查，具体投票合法性由 PBFTEnd 的阶段逻辑保证。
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

        // TODO 当前保留原仿真器的宽松验证语义，后续可补父链/高度检查。
        return (
                receivedBlockHeight == 0 || true //新块难度需要合规
        ) && (
                currentBlock == null || true //创世块合法
        );
    }

    @Override
    public PBFTBlock genesisBlock() {
        return PBFTBlock.genesisBlock(((PBFTEnd) this.getSelfNode()));
    }
}
