package TSNBlock.node.consensus;

import TSNBlock.node.node.End;
import TSNBlock.node.node.OLGRBFTEnd;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.OLGRBFTBlock;

/**
 * OLGR-BFT 共识适配类。
 *
 * OLGR-BFT 明确继承 ISSHotStuff：它继续采用多个 Segment 并行处理不同 bucket 的总体结构，
 * 但移除每个 Segment 尾部的 tail dummy，并让同一 Segment 的 HotStuff 链跨 Year 延续。
 * 协议状态机主体位于 OLGRBFTEnd；本类只负责反射构造所需的适配入口、区块类型门禁和 genesis 创建。
 */
public class OLGRBFT extends ISSHotStuff {
    public OLGRBFT(End selfEnd) {
        super(selfEnd);
    }

    @Override
    public boolean isReceivedBlockValid(Block receivedBlock, Block currentBlock) {
        return receivedBlock instanceof OLGRBFTBlock;
    }

    @Override
    public Block genesisBlock() {
        return OLGRBFTBlock.genesisBlock((OLGRBFTEnd) this.getSelfNode());
    }
}
