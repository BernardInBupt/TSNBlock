package TSNBlock.node.structure;

import TSNBlock.node.node.HotStuffEnd;

import java.util.Set;

import static TSNBlock.simulator.Main.GENESIS_SIZE;

/**
 * Chain HotStuff 区块。
 * parent 表示链式扩展关系，view 表示提案轮次，justifyQC 是该提案携带的安全证明。
 */
public class HotStuffBlock extends Block {
    // 使用具体 HotStuffBlock 类型，避免提交规则中频繁向下转型父块。
    private final HotStuffBlock parent;
    // HotStuff 的 view，相当于 leader 轮转和投票归属的轮次。
    private final long view;
    // proposal 的 justify QC，用于安全投票和 3-chain commit 检查。
    private final QuorumCertificate justifyQC;

    public HotStuffBlock(
            HotStuffBlock parent,
            HotStuffEnd proposer,
            long time,
            long size,
            Set<Transaction> txns,
            long view,
            QuorumCertificate justifyQC
    ) {
        super(parent, proposer, time, size, txns);
        this.parent = parent;
        this.view = view;
        this.justifyQC = justifyQC;
    }

    public static HotStuffBlock genesisBlock(HotStuffEnd proposer) {
        return new HotStuffBlock(null, proposer, 0, GENESIS_SIZE, null, 0L, null);
    }

    @Override
    public HotStuffBlock getParent() {
        return parent;
    }

    public long getView() {
        return view;
    }

    public QuorumCertificate getJustifyQC() {
        return justifyQC;
    }
}
