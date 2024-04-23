package simblock.node.node;

import simblock.node.block.Block;
import simblock.node.block.DataBlock;
import simblock.node.block.PoW_GHOSTBlock;
import simblock.node.consensus.AbstractConsensusAlgo;
import simblock.node.routing.AbstractRoutingTable;
import simblock.node.task.PBFTVoteTask;

import static simblock.simulator.Main.GHOST_USE_MODE;
import static simblock.simulator.Simulator.arriveBlock;
import static simblock.simulator.Timer.getCurrentTime;

public class ElectEnd extends End {
    /**
     * Instantiates a new Node.
     * @param nodeID            the node id
     * @param numConnection     the number of connections a node can have
     * @param regionID            the region
     * @param miningPower       the mining power
     * @param routingTableName  the routing table name
     * @param consensusAlgoName the consensus algorithm name
     */
    public ElectEnd(
            int nodeID, int numConnection, int regionID, long miningPower, String routingTableName,
            String consensusAlgoName
    ) {
        super(nodeID, regionID, routingTableName, numConnection, consensusAlgoName);

        try {
            this.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    ElectEnd.class).newInstance(this);
            this.consensusAlgo = (AbstractConsensusAlgo) Class.forName(consensusAlgoName).getConstructor(
                    MiningEnd.class).newInstance(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    /**
     * Mint the genesis block.
     */
    public void genesisBlock() {
        Block genesis = this.consensusAlgo.genesisBlock();
        this.receiveBlock(genesis);
    }
    /**
     * Receive block.
     * @param block the block
     */
    public void receiveBlock(Block block) {
        if(true == acceptedBlock.contains(block)){
            System.out.println("Why Tell Me TWICE");
            return;
        }
        acceptedBlock.add(block);
        // 合法块
        if (this.consensusAlgo.isReceivedBlockValid(block, this.block)) {
            // 创世块
            if (this.block == null) {
                acceptBlock(block);
                return;
            }

            if(this.block.getHeight() >= block.getHeight()) {// 旧区块不要(保护)
                addOrphans(block,this.block);
                return;
            }

            if (!this.block.isOnSameChainAs(block)) {// 不同链则丢弃自己的区块，接受新链，
                // If orphan mark orphan
                this.addOrphans(this.block, block);
                acceptBlock(block);// 最长链共识
            }
            else{// 同链的新区块接受
                acceptBlock(block);
            }
            return;
        }
    }
    /**
     * 上链并记录传播时间acceptBlock a block.
     * @param block the block
     */
    private void acceptBlock(Block block){
        // Else add to canonical chain
        super.addToChain(block);//上链
        printAddBlock(block);//记录区块
        arriveBlock(block, this);//记录区块抵达节点的传播时间
    }

    /**
     * raiseProposal.
     * @param dataBlock the DataBlock
     */
    private void raiseProposal(DataBlock dataBlock){
        makeFastPath(dataBlock, 1);
    }

    /**
     * makeFastPath
     * @param dataBlock the dataBlock
     * @param phase the phase number, 1 as pre-prepare, 2 as prepare, 3 as commit
     */
    private void makeFastPath(DataBlock dataBlock, Integer phase){
        // Else add to canonical chain
        switch (phase) {
            case 1:
                //#主节点寻找全部从节点
                //#向从节点发送PrePrepare
                break;
            case 2:
                //#寻找全部其他节点
                //#向其他节点发送Prepare
                break;
            case 3:
                //#寻找全部其他节点
                //#向其他节点发送Prepare
                break;
        }
    }

    /**
     * countTheVote
     * @param dataBlock the dataBlock
     * @param phase the phase number, 1 as pre-prepare, 2 as prepare, 3 as commit
     */
    private void countTheVote(PBFTVoteTask Vote, Integer phase){
        // Block Phase
    }


}
