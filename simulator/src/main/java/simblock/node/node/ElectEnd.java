package simblock.node.node;

import simblock.node.structure.Block;
import simblock.node.structure.DataBlock;
import simblock.node.consensus.AbstractConsensusAlgo;
import simblock.node.routing.AbstractRoutingTable;
import simblock.node.task.*;

import java.util.HashMap;
import java.util.Map;

import static simblock.simulator.Simulator.arriveBlock;
import static simblock.simulator.Timer.putTask;

public class ElectEnd extends End {

    public static final Integer makeVoteProcessDuration = 2;
    public final  Map<DataBlock, Map<Integer,Integer>>theVoteCount = new HashMap<>();//
    /**
     * Instantiates a new Node.
     * @param nodeID            the node id
     * @param numConnection     the number of connections a node can have
     * @param regionID            the region
     * @param routingTableName  the routing table name
     * @param consensusAlgoName the consensus algorithm name
     */
    public ElectEnd(
            int nodeID, int numConnection, int regionID, String routingTableName, String consensusAlgoName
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
                putTask(new PBFTVoteTask(this,this, dataBlock, makeVoteProcessDuration, 1));//TODO to is wrong role
                break;
            case 2:
                //#寻找全部其他节点
                //#向其他节点发送Prepare
                putTask(new PBFTVoteTask(this,this, dataBlock, makeVoteProcessDuration, 2));//TODO to is wrong role
                break;
            case 3:
                //#寻找全部其他节点
                //#向其他节点发送Prepare
                putTask(new PBFTVoteTask(this,this, dataBlock, makeVoteProcessDuration, 3));//TODO to is wrong role
                break;
        }
    }
    /**
     * Receive message.
     *
     * @param message the message
     */
    public void receiveMessage(AbstractMessageTask message) {
        ElectEnd from = (ElectEnd) message.getFrom();
        if (message instanceof PBFTVoteTask) {// 接收节点收到新选票
            DataBlock dataBlock = ((PBFTVoteTask) message).getBlock();
            if(message instanceof PBFTVoteBlockTask){
                if(!(receivedBlock.contains(dataBlock))){// 首次收到区块
                    receivedBlock.add((Block) dataBlock);
                    Map<Integer, Integer> tempPhase = new HashMap<>();
                    tempPhase.put(1,0);
                    tempPhase.put(2,0);
                    tempPhase.put(3,0);
                    theVoteCount.put(dataBlock, tempPhase);
                    if (this.consensusAlgo.isReceivedBlockValid((Block) dataBlock, this.block)) {// 合法块
                        countTheVote((PBFTVoteTask)message, ((PBFTVoteTask)message).getPhase());
                    }else{// 应该没有合法块
                        theVoteCount.remove(dataBlock);
                        System.out.println("出现非法块" + dataBlock);
                    }
                }
                if (this.consensusAlgo.isReceivedBlockValid((Block) dataBlock, this.block)) {// 合法块
                    countTheVote((PBFTVoteTask)message, ((PBFTVoteTask)message).getPhase());
                }else{// 应该没有合法块
                    System.out.println("出现非法块" + dataBlock);
                }
            }else if(message instanceof PBFTVoteTxnTask){//TODO 交易接受过程

            }
        }
    }
    /**
     * countTheVote
     * @param Vote the Vote from peer
     * @param phase the phase number, 1 as pre-prepare, 2 as prepare, 3 as commit
     */
    private void countTheVote(PBFTVoteTask Vote, Integer phase){
        theVoteCount.get(Vote.getBlock()).put(phase, theVoteCount.get(Vote.getBlock()).get(phase)+1);//记票加一
        if(theVoteCount.get(Vote.getBlock()).get(phase)==30){//TODO 三阶段大于三分之二
            if(phase!=3){
                makeFastPath(Vote.getBlock(),phase+1);
            }
            else{
                addToChain((Block)Vote.getBlock());
            }
        }
    }


}
