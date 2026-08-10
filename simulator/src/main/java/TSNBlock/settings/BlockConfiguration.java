package TSNBlock.settings;

import java.util.HashMap;
import java.util.Map;

/**
 * @author: Bernard
 * @date: 2021/7/15 11:01
 * @description:
 */
public class BlockConfiguration {

    public final static Map<String, Long> genesisSizeConf = new HashMap<>();
    private static final long BFT_EMPTY_BLOCK_SIZE = 256L;
    // TODO 待确认
    static {
        genesisSizeConf.put("BITCOIN", 160L);
        genesisSizeConf.put("TSNBlock.node.consensus.ProofOfWorkEth", 160L);
        // BFT 类空块也按“256B 基础块头 + 0 交易 Merkle 树”计算，和普通动态出块模型保持一致。
        genesisSizeConf.put("TSNBlock.node.consensus.PBFT", BFT_EMPTY_BLOCK_SIZE);
        genesisSizeConf.put("TSNBlock.node.consensus.HotStuff", BFT_EMPTY_BLOCK_SIZE);
        genesisSizeConf.put("TSNBlock.node.consensus.ISSHotStuff", BFT_EMPTY_BLOCK_SIZE);
        genesisSizeConf.put("TSNBlock.node.consensus.OLGRBFT", BFT_EMPTY_BLOCK_SIZE);
    }

}
