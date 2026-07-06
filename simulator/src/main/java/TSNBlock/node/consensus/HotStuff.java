package TSNBlock.node.consensus;

import TSNBlock.node.node.End;
import TSNBlock.node.node.HotStuffEnd;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.HotStuffBlock;
import TSNBlock.node.task.AbstractMintingTask;

/**
 * HotStuff 共识适配类。
 * 协议状态机主体在 HotStuffEnd，这里只负责和 AbstractConsensusAlgo 对接。
 */
public class HotStuff extends AbstractConsensusAlgo {
    public HotStuff(End selfEnd) {
        super(selfEnd);
    }

    @Override
    public AbstractMintingTask minting() {
        return null;
    }

    @Override
    public boolean isReceivedBlockValid(Block receivedBlock, Block currentBlock) {
        // 第一版 HotStuff 不做额外密码学验证，只保证进入链逻辑的是 HotStuffBlock。
        return receivedBlock instanceof HotStuffBlock;
    }

    @Override
    public Block genesisBlock() {
        return HotStuffBlock.genesisBlock((HotStuffEnd) this.getSelfNode());
    }
}
