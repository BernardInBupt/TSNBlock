package TSNBlock.node.node;

import TSNBlock.node.consensus.AbstractConsensusAlgo;
import TSNBlock.node.routing.AbstractRoutingTable;
import TSNBlock.node.structure.Block;
import TSNBlock.node.task.AbstractMessageTask;

import java.util.HashMap;
import java.util.Map;

import static TSNBlock.settings.SimulationConfiguration.NUM_OF_NODES;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;

/**
 * BFT 类共识终端的抽象基类。
 * PBFTEnd 和 HotStuffEnd 共享候选节点标记、上链逻辑和共识统计入口。
 */
public abstract class ElectEnd extends End {
    // 节点级完成时间：一个区块被不同共识节点确认时，在这里记录各自 finality。
    public static final Map<Block, Map<ElectEnd, Long>> NodeConsensus = new HashMap<>();
    // 区块级统计：先计数，达到阈值后把 value 替换为区块 finality 时间。
    public static final Map<Block, Integer> BlockConsensus = new HashMap<>();
    // 调度时间早于当前时间时的全局超时次数统计。
    public static long OverTimeTimes = 0;

    // 目前主要用于 PBFT/HotStuff 拓扑和调度中的候选节点分组语义。
    private final boolean candidateFlag;

    protected ElectEnd(
            int nodeID,
            int numConnection,
            int regionID,
            String routingTableName,
            String consensusAlgoName,
            boolean candidateFlag
    ) {
        super(nodeID, regionID, routingTableName, numConnection, consensusAlgoName);
        this.candidateFlag = candidateFlag;
        try {
            this.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    End.class).newInstance(this);
            this.consensusAlgo = (AbstractConsensusAlgo) Class.forName(consensusAlgoName).getConstructor(
                    End.class).newInstance(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public boolean isCandidateNode() {
        return candidateFlag;
    }

    public void receiveBlock(Block block) {
        // 不同 BFT 协议在达成提交后都走这里，统一处理重复块、孤块和主链切换。
        if (acceptedBlock.contains(block)) {
            DEBUGGER_TEXT_FILE.println("Error Why Tell Me TWICE");
            return;
        }
        acceptedBlock.add(block);
        if (this.consensusAlgo.isReceivedBlockValid(block, this.block)) {
            if (this.block == null) {
                acceptBlock(block);
                return;
            }
            if (this.block.getHeight() >= block.getHeight()) {
                addOrphans(block, this.block);
                return;
            }
            if (!this.block.IsValidWhereDifferentParent(block)) {
                this.addOrphans(this.block, block);
                acceptBlock(block);
            } else {
                acceptBlock(block);
            }
        }
    }

    protected void acceptBlock(Block block) {
        super.addToChain(block);
        printAddBlock(block);
    }

    protected void registerConsensusBlock(Block block) {
        NodeConsensus.computeIfAbsent(block, ignored -> new HashMap<>());
        BlockConsensus.putIfAbsent(block, 0);
    }

    protected void recordConsensusFinality(Block block, long consensusTime) {
        // 先记录节点级 finality，再在达到 BFT 阈值时写入块级 finality。
        registerConsensusBlock(block);
        if (NodeConsensus.get(block).containsKey(this)) {
            return;
        }
        NodeConsensus.get(block).put(this, consensusTime);
        int countThreshold = ((int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) + 1) - 1;
        int currentValue = BlockConsensus.get(block);
        if (currentValue < countThreshold) {
            BlockConsensus.put(block, currentValue + 1);
        } else if (currentValue == countThreshold) {
            BlockConsensus.put(block, Math.toIntExact(consensusTime));
        }
    }

    public static void addOverTimeTimes() {
        OverTimeTimes++;
    }

    public abstract void genesisBlock();

    public abstract void nextBlock();

    @Override
    public abstract void receiveMessage(AbstractMessageTask message);
}
