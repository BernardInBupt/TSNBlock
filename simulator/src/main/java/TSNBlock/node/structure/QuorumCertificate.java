package TSNBlock.node.structure;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * HotStuff 的逻辑 QC。
 * 仿真器暂不做签名验证，这里只记录被证明的区块、view 和投票者集合。
 */
public class QuorumCertificate {
    // 收到 2f+1 票后被证明的区块。
    private final HotStuffBlock certifiedBlock;
    // QC 对应的 view，HotStuff 使用它推进 highQC/lockedQC。
    private final long view;
    // 记录投票者 ID，既用于计数，也用于避免重复投票。
    private final Set<Integer> voterIds;

    public QuorumCertificate(HotStuffBlock certifiedBlock, long view, Set<Integer> voterIds) {
        this.certifiedBlock = certifiedBlock;
        this.view = view;
        this.voterIds = new HashSet<>(voterIds);
    }

    public HotStuffBlock getCertifiedBlock() {
        return certifiedBlock;
    }

    public long getView() {
        return view;
    }

    public Set<Integer> getVoterIds() {
        return Collections.unmodifiableSet(voterIds);
    }
}
