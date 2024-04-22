package simblock.node.structure;

import simblock.node.block.Block;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @author: Bernard
 * @date: 2021/7/19 17:37
 * @description:
 */
public class Chains {
    // Height col
     public Map<Integer, List<Block>> blockChainTree = new HashMap<>();
    // Hash col
    public Map<Block, BlockChain> Forks = new HashMap<>();

    public Chains(Block genesis){
        // BlockChain genesisChain = new BlockChain(genesis);
        // Forks.put(genesis,genesisChain);
    }

    public BlockChain enFork(Block forkBlock){
        // 不存在该分叉则生成分叉
        if(true == Forks.keySet().contains(forkBlock)){
            Forks.get(forkBlock).JoinChain();
            return Forks.get(forkBlock);
        }
        else {
            BlockChain fork = new BlockChain(forkBlock);
            Forks.put(forkBlock,fork);
            return fork;
        }
    }
}
