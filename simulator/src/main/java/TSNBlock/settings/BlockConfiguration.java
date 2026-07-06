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
    // TODO 待确认
    static {
        genesisSizeConf.put("BITCOIN", 160L);
        genesisSizeConf.put("TSNBlock.node.consensus.ProofOfWorkEth", 160L);
        genesisSizeConf.put("TSNBlock.node.consensus.PBFT", 160L);
        genesisSizeConf.put("TSNBlock.node.consensus.HotStuff", 160L);
    }

}
