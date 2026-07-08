package TSNBlock.node.consensus;

import TSNBlock.node.node.End;
import TSNBlock.node.node.ISSHotStuffEnd;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.ISSHotStuffBlock;
import TSNBlock.node.task.AbstractMintingTask;

/**
 * ISS-HotStuff 共识适配类。
 * 协议主体在 ISSHotStuffEnd，这里只负责 genesis 创建和进入链逻辑前的最小类型校验。
 */
public class ISSHotStuff extends AbstractConsensusAlgo {
    public ISSHotStuff(End selfEnd) {
        super(selfEnd);
    }

    @Override
    public AbstractMintingTask minting() {
        // BFT 类共识由事件消息驱动，不走 PoW 的 minting task。
        return null;
    }

    @Override
    public boolean isReceivedBlockValid(Block receivedBlock, Block currentBlock) {
        // 第一版只做类型门禁，HotStuff 安全性检查放在 ISSHotStuffEnd 的 proposal/vote 流程中。
        return receivedBlock instanceof ISSHotStuffBlock;
    }

    @Override
    public Block genesisBlock() {
        return ISSHotStuffBlock.genesisBlock((ISSHotStuffEnd) this.getSelfNode());
    }
}
