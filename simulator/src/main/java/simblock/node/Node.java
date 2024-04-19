/*
 * Copyright 2019 Distributed Systems Group
 *
 * <p>Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package simblock.node;

import static simblock.settings.SimulationConfiguration.*;

import static simblock.simulator.Main.*;
import static simblock.simulator.Network.getBandwidth;
import static simblock.event.SimulateRandomEvent.processingTimeExtra;
import static simblock.simulator.Simulator.arriveBlock;
import static simblock.simulator.Timer.getCurrentTime;
import static simblock.simulator.Timer.putTask;
import static simblock.simulator.Timer.removeTask;

import java.util.*;

import simblock.node.block.Block;
import simblock.node.block.PoW_GHOSTBlock;
import simblock.node.consensus.AbstractConsensusAlgo;
import simblock.node.mempool.transactionPool;
import simblock.node.routing.AbstractRoutingTable;
import simblock.node.task.*;
import simblock.node.transaction.Transaction;

/**
 * A class representing a node in the network.
 */
public class Node {
    /**
     * Unique node ID.
     */
    protected final int nodeID;

    /**
     * Region assigned to the node.
     */
    protected final int region;

    /**
     * Mining power assigned to the node.
     * Which can Boost by the time minted.
     */
    protected long miningPower;

    /**
     * Mining power waste in compete.
     */
    // TODO verify
    protected long miningPowerWaste;

    /**
     * Coin that the Node has been rewarded.
     */
    // TODO verify
    protected float balance;

    /**
     * A nodes routing table.
     * current = inbound + outbound
     */
    protected AbstractRoutingTable routingTable;

    /**
     * The consensus algorithm used by the node.
     */
    protected AbstractConsensusAlgo consensusAlgo;

    /**
     * The TxPool used by the node.
     */
    protected transactionPool TxPool;

    /**
     * The TxPool used by the node.
     */
    // protected BlockChain chainPtr;

    /**
     * Whether the node uses compact block relay.
     * Hope Mind can't Change,so it's final
     */
    protected final boolean useCBR;

    /**
     * The node causes churn.
     * Hope Mind can't Change,so it's final
     */
    protected final boolean isChurnNode;

    /**
     * The node causes churn.
     * Hope Mind can't Change,so it's final
     */
    protected final boolean isInsistNode;

    /**
     * The current block.
     */
    protected Block block;

    /**
     * received blocks known to node.
     * receivedBlock = orphans + OnChain
     */
    private final Set<Block> receivedBlock = new HashSet<>();

    /**
     * received blocks known to node.
     * receivedBlock = orphans + OnChain
     */
    private final Set<Block> acceptedBlock = new HashSet<>();

    /**
     * Orphaned blocks receive to the node,while uncle OnChain do not count in
     * orphans = UncleOnChain + uncleCandidate + uncleOutDate
     */
    private final Set<Block> orphans = new HashSet<>();

    /**
     * Orphaned blocks On the chain to node.
     */
    private final Set<Block> UncleOnChain = new HashSet<>();

    /**
     * uncleCandidate
     */
    private final PriorityQueue<Block> uncleCandidate = new PriorityQueue<>();




    /**
     * The current minting task
     */
    protected AbstractMintingTask mintingTask = null;
    //******************@Process Status@******************//
    //TODO Node own it's status
    /**
     * time bring trouble.
     */
    protected long AliveTime ;
    /**
     * @sendingBlock    In the process of sending blocks.
     * @localBusying    In busy with local thread
     * @networkBusying  network are In busy
     * @crashed         Crashed
     */
    // TODO verify
    protected boolean sendingBlock = false;
    protected AbstractMessageTask sendingTask = null;
    protected boolean receivingBlock = false;
    protected long spareTime = 0;
    protected long priorityRecTime = 0;
    protected boolean localBusying = false;
    protected boolean networkBusying = false;
    protected boolean crashed = false;
    protected int spareLinks = 3;// 核心区块额外中继
    // RecRefuseTo Reconnect;
    public final  Map<Block, Map<Node,AbstractMessageTask>>ReConMap = new HashMap<>();
    public final  Map<Block, Map<Node,AbstractMessageTask>>BusyConMap = new HashMap<>();
    //******************@Process Status@******************//
    public final  Map<Transaction, Integer>PBFTMap = new HashMap<>();

    //TODO
    protected final ArrayList<AbstractMessageTask> messageQue = new ArrayList<>();
    // TODO
    protected final Set<Block> downloadingBlocks = new HashSet<Block>();

    /**
     * Processing time of tasks expressed in milliseconds.
     * average ,while in simulation ,processed error will consume more time.
     * 3、4 in local busy, rand(300) when network busy ,30000 in crashed.
     */
    // TODO verify
    protected final long processingTime = 2;

    /**
     * Instantiates a new Node.
     *
     * @param nodeID            the node id
     * @param numConnection     the number of connections a node can have
     * @param region            the region
     * @param miningPower       the mining power
     * @param routingTableName  the routing table name
     * @param consensusAlgoName the consensus algorithm name
     * @param useCBR            whether the node uses compact block relay
     * @param isChurnNode       whether the node causes churn
     */
    public Node(
            int nodeID, int numConnection, int region, long miningPower, String routingTableName,
            String consensusAlgoName, boolean useCBR, boolean isChurnNode, boolean isInsistNode
    ) {
        this.nodeID = nodeID;
        this.region = region;
        this.miningPower = miningPower;
        this.useCBR = useCBR;
        this.isChurnNode = isChurnNode;
        this.balance = 0;
        this.miningPowerWaste = 0;
        this.AliveTime = getCurrentTime();
        this.isInsistNode = isInsistNode;

        try {
            this.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    Node.class).newInstance(this);
            this.consensusAlgo = (AbstractConsensusAlgo) Class.forName(consensusAlgoName).getConstructor(
                    Node.class).newInstance(this);
            this.setNumConnection(numConnection);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    /**
     * Generates a uncle
     */
    public Block generateUncleA() {
        checkUncleCandidate(7);
        return this.uncleCandidate.peek();
    }
    public Block generateUncleB() {
        Block uncleA = this.uncleCandidate.poll();
        if(uncleA == null)
            return null;
        Block uncleB = this.uncleCandidate.poll();
        if(uncleB != null)
            this.uncleCandidate.add(uncleB);
        this.uncleCandidate.add(uncleA);
        return uncleB;
    }
    /**
     * Gets the node id.
     *
     * @return the node id
     */
    public int getNodeID() {
        return this.nodeID;
    }

    /**
     * Gets the region ID assigned to a node.
     *
     * @return the region
     */
    public int getRegion() {
        return this.region;
    }

    /**
     * Gets mining power.
     *
     * @return the mining power
     */
    public long getMiningPower() { return this.miningPower; }

    /**
     * Gets mining power.
     *
     * @return the mining power that waste in compete
     */
    public long getMiningPowerWaste() {
        return this.miningPowerWaste;
    }

    /**
     * Gets balance.
     *
     * @return the balance
     */
    public float getBalance() { return this.balance; }

    /**
     * Gets IsInsistNode.
     *
     * @return true or false
     */
    public boolean getIsInsistNode() { return this.isInsistNode; }

    /**
     * Gets IsInsistNode.
     *
     * @return true or false
     */
    public ArrayList<simblock.node.task.AbstractMessageTask> getMessageQue() {
        return this.messageQue;
    }

    /**
     * Gets balance.
     *
     * @return the balance
     */
    public void addBalance(float coin) {
        if(coin>0) {
            this.balance += coin;
        }
    }
    /**
     * Gets the consensus algorithm.
     *
     * @return the consensus algorithm. See {@link AbstractConsensusAlgo}
     */
    @SuppressWarnings("unused")
    public AbstractConsensusAlgo getConsensusAlgo() {
        return this.consensusAlgo;
    }

    /**
     * Gets routing table.
     *
     * @return the routing table
     */
    public AbstractRoutingTable getRoutingTable() {
        return this.routingTable;
    }

    /**
     * Gets the current block.
     *
     * @return the block
     */
    public Block getBlock() {
        return this.block;
    }

    /**
     * Gets all orphans known to node.
     *
     * @return the orphans
     */
    public Set<Block> getOrphans() {
        return this.orphans;
    }

    /**
     * Gets all uncleCandidate known to node.
     *
     * @return the uncleCandidate
     */
    public PriorityQueue<Block> getUncleCandidate() {
        return this.uncleCandidate;
    }

    /**
     * Gets the number of connections a node can have.
     *
     * @return the number of connection
     */
    @SuppressWarnings("unused")
    public int getNumConnection() {
        return this.routingTable.getNumConnection();
    }

    /**
     * Sets the number of connections a node can have.
     *
     * @param numConnection the n connection
     */
    public void setNumConnection(int numConnection) {
        this.routingTable.setNumConnection(numConnection);
    }

    /**
     * Gets the nodes neighbors.
     *
     * @return the neighbors
     */
    public ArrayList<Node> getNeighbors() {
        return this.routingTable.getNeighbors();
    }

    /**
     * Adds the node as a neighbor.
     *
     * @param node the node to be added as a neighbor
     * @return the success state of the operation
     */
    @SuppressWarnings("UnusedReturnValue")
    public boolean addNeighbor(Node node) {
        return this.routingTable.addNeighbor(node);
    }

    /**
     * Removes the neighbor form the node.
     *
     * @param node the node to be removed as a neighbor
     * @return the success state of the operation
     */
    @SuppressWarnings("unused")
    public boolean removeNeighbor(Node node) {
        return this.routingTable.removeNeighbor(node);
    }

    /**
     * Initializes the routing table.
     */
    public void joinNetwork() {
        this.routingTable.initTable();
    }

    /**
     * Mint the genesis block.
     */
    public void genesisBlock() {
        Block genesis = this.consensusAlgo.genesisBlock();
        this.receiveBlock(genesis);
    }

    /**
     * Adds a new block to the to chain. If node was minting that task instance is abandoned, and
     * the new block arrival is handled.
     *
     * @param newBlock the new block
     */
    public void addToChain(PoW_GHOSTBlock newBlock) {
        // If the node has been minting
        if (this.mintingTask != null) {
            removeTask(this.mintingTask);
            this.mintingTask = null;
        }
        // Update the current block
        this.block = newBlock;

        if(newBlock.getUncleA()!=null){
            if(!this.uncleCandidate.isEmpty()){
                this.uncleCandidate.remove(newBlock.getUncleA());
            }
            this.UncleOnChain.add(newBlock.getUncleA());
        }
        if(newBlock.getUncleB()!=null){
            if(!this.uncleCandidate.isEmpty()){
                this.uncleCandidate.remove(newBlock.getUncleB());
            }
            this.UncleOnChain.add(newBlock.getUncleB());
        }

    }
    /**
     * Adds a new block to the to chain. If node was minting that task instance is abandoned, and
     * the new block arrival is handled.
     *
     * @param newBlock the new block
     */
    public void addToChain(Block newBlock) {
        // TODO if accept block need chain relay
        // If the node has been minting
        if (this.mintingTask != null) {
            removeTask(this.mintingTask);
            this.mintingTask = null;
        }
        // Update the current block
        this.block = newBlock;
    }

    /**
     * Logs the provided block to the logfile.
     *
     * @param newBlock the block to be logged
     */
    protected void printAddBlock(Block newBlock) {
        if(!PRINTADDBLOCK)
            return;
        OUT_JSON_FILE.print("{");
        OUT_JSON_FILE.print("\"kind\":\"add-block\",");
        OUT_JSON_FILE.print("\"content\":{");
        OUT_JSON_FILE.print("\"timestamp\":" + getCurrentTime() + ",");
        OUT_JSON_FILE.print("\"node-id\":" + this.getNodeID() + ",");
        OUT_JSON_FILE.print("\"block-id\":" + newBlock.getId());
        OUT_JSON_FILE.print("}");
        OUT_JSON_FILE.print("},");
        OUT_JSON_FILE.flush();
    }
    /**
     * @author: Bernard
     * @date: 2021/4/22 11:15
     * @description: uncleCandidate should above -8
     */
    public void checkUncleCandidate() {
        // 当前高度
        int currHeight = this.block.getHeight();
        // 合法高度 -8
        int validHeight = currHeight - 8;

        // 低于合法高度的候选叔叔出列
        while(!this.uncleCandidate.isEmpty()&&this.uncleCandidate.peek().getHeight() <= validHeight){
            this.uncleCandidate.poll();
        }
        this.uncleCandidate.removeAll(this.UncleOnChain);
    }
    /**
     * @param Height: Custom Height
     * @author: Bernard
     * @date: 2021/4/22 11:17
     * @description: UncleCandidate should above -Height
     */
    public void checkUncleCandidate(int Height) {
        // 当前高度
        int currHeight = this.block.getHeight();
        // 合法高度 -8
        int validHeight = currHeight - Height;

        // 低于合法高度的候选叔叔出列
        while(!this.uncleCandidate.isEmpty()&&this.uncleCandidate.peek().getHeight() <= validHeight){
            this.uncleCandidate.poll();
        }

        this.uncleCandidate.removeAll(this.UncleOnChain);

    }
    /**
     * @param orphanBlock:
     * @param validBlock:
     * @author: Bernard
     * @date: 2021/4/22 11:01
     * @description: nominate Uncle Candidates
     */
    public void nominateUncleCandidate(Block orphanBlock, Block validBlock) {
        // 避免重复招安
        if(this.UncleOnChain.contains(orphanBlock)){
            return;
        }
        // TODO 7 Height to deNominate
        uncleCandidate.add(orphanBlock);
        checkUncleCandidate();
        if(uncleCandidate.peek().getHeight() - orphanBlock.getHeight()>5){
            System.out.println(uncleCandidate.peek().getHeight() + "\"HEIGHT\":" + orphanBlock.getHeight());// 加在最末尾
        }
    }
    public void denyUncle(PoW_GHOSTBlock orphanBlock){
        if(orphanBlock.getUncleA()!=null){
            this.UncleOnChain.remove(orphanBlock.getUncleA());
            nominateUncleCandidate(orphanBlock.getUncleA(),this.block);
        }
        if(orphanBlock.getUncleB()!=null){
            this.UncleOnChain.remove(orphanBlock.getUncleB());
            nominateUncleCandidate(orphanBlock.getUncleB(),this.block);
        }
    }

    /**
     * Add orphans.
     *
     * @param orphanBlock the orphan block  作为孤块
     * @param validBlock  the valid block   作为合法块
     */
    //TODO check this out later
    public void addOrphans(Block orphanBlock, Block validBlock) {
        if (orphanBlock != validBlock) {
            // TODO Abandon Design
            // receiveOrphanCount += 1;

            this.orphans.add(orphanBlock);
            this.orphans.remove(validBlock);
            if (validBlock == null || orphanBlock.getHeight() > validBlock.getHeight()) {//
                this.addOrphans(orphanBlock.getParent(), validBlock); // 发现分叉
            } else if (orphanBlock.getHeight() == validBlock.getHeight()) {
                this.addOrphans(orphanBlock.getParent(), validBlock.getParent()); // 发现竞争分叉
            } else {//合法链更长 开始承认合法链
                this.addOrphans(orphanBlock, validBlock.getParent());
            }
        }
    }
    /**
     * Add orphans.
     *
     * @param orphanBlock the orphan block  作为孤块
     * @param validBlock  the valid block   作为合法块
     */
    //TODO check this out later
    public void addOrphans(PoW_GHOSTBlock orphanBlock, PoW_GHOSTBlock validBlock) {
        if (orphanBlock != validBlock) {
            nominateUncleCandidate(orphanBlock,validBlock);
            this.orphans.add(orphanBlock);
            this.orphans.remove(validBlock);
            this.uncleCandidate.remove(validBlock);

            if (validBlock == null || orphanBlock.getHeight() > validBlock.getHeight()) {// 发现分叉
                this.addOrphans(orphanBlock.getParent(), validBlock);
            } else if (orphanBlock.getHeight() == validBlock.getHeight()) {// 发现竞争分叉
                this.addOrphans(orphanBlock.getParent(), validBlock.getParent());
            } else {//合法链更长 开始承认合法链
                this.addOrphans(orphanBlock, validBlock.getParent());
            }
        }
    }
    /**
     * Generates a new minting task and registers it
     */
    public void minting() {
        AbstractMintingTask task = this.consensusAlgo.minting();
        this.mintingTask = task;
        if (task != null) {
            putTask(task);
        }
    }

    /**
     * Send inv.
     *
     * @param block the block
     */
    public void sendInv(Block block) {
        for (Node to : this.routingTable.getNeighbors()) {
            long processInterval = processingTime;
            if(true == VALIDBOOST){
                processInterval = (long) (processInterval * 0.5);
            }
            AbstractMessageTask task = new InvMessageTask(this, to, block, processInterval);
            putTask(task);
        }
    }
    /**
     * surrender and fake own block.
     *
     * @param block the block
     */
    private void surrender(PoW_GHOSTBlock block){
        // 招安成功
        if (block.getUncleA() == this.block && block.getUncleB() == this.block) {
            System.out.println("Thanks,I give in" + "\tcurrentBlockHeight:" + block.getHeight() + "\tMineBlockHeight:" + this.block.getHeight());
        }
        else{
            System.out.println("Yes,I surrender" + "\tcurrentBlockHeight:" + block.getHeight() + "\tMineBlockHeight:" + this.block.getHeight());
        }

        this.addOrphans((PoW_GHOSTBlock)this.block, (PoW_GHOSTBlock)block);
        acceptBlock((PoW_GHOSTBlock)block);
    }
    /**
     * surrender and fake own block.
     *
     * @param block the block
     */
    private void surrender(Block block){
        System.out.println("Yes,I surrender" + "\tcurrentBlockHeight:" + block.getHeight() + "\tMineBlockHeight:" + this.block.getHeight());

        this.addOrphans(this.block, block);
        acceptBlock(block);
    }
    /**
     * giveIn and fake own block.
     *
     * @param block the block
     */
    private boolean giveIn(PoW_GHOSTBlock block){
        if (((block.getUncleA()!=null && block.getUncleA() == this.block.getBlockWithHeight(block.getUncleA().getHeight())) || // A招安失败为false
                (block.getUncleB()!=null && block.getUncleB() == this.block.getBlockWithHeight(block.getUncleB().getHeight()))) // B招安失败为false
                == false)
        {
            // 招安失败
            if(!INSISTNOTPROUD) {System.out.println("NOT!!!I wanna not give up" + "\tcurrentBlockHeight:" + block.getHeight() + "\tMineBlockHeight:" + this.block.getHeight()); }

            this.addOrphans((PoW_GHOSTBlock)block, (PoW_GHOSTBlock)this.block);
            return false;
        }
        else{
            // 招安成功
            if(!GIVEINNOTCOMPLAIN) {System.out.println("All right,I give in" + "\tcurrentBlockHeight:" + block.getHeight() + "\tMineBlockHeight:" + this.block.getHeight()); }

            Block forkBlock = findForkBlock(block);
            int Height = forkBlock.getHeight() + 1;
            while (this.block != forkBlock){
                denyUncle(((PoW_GHOSTBlock)this.block));
                this.block = this.block.getParent();
            }
            while (this.block != block){
                addToChain(((PoW_GHOSTBlock)block.getBlockWithHeight(Height)));
                Height ++;
            }


            // 否定招安
            // Block uncle;
            //  if(block.getUncleA() == this.block.getBlockWithHeight(block.getUncleA().getHeight())){
            //     uncle = block.getUncleA();
            // }//A招安了
            // else{
            //     uncle = block.getUncleB();
            // }
            //
            // PoW_GHOSTBlock parent = (PoW_GHOSTBlock)this.block;
            // while(parent != uncle){
            //     denyUncle(parent);
            //     parent = parent.getParent();
            // }

            this.addOrphans((PoW_GHOSTBlock)this.block, (PoW_GHOSTBlock)block);
            acceptBlock((PoW_GHOSTBlock)block);
            return true;
        }
    }

    /**
     * acceptBlock a block.
     *
     * @param block the block
     */
    private void acceptBlock(Block block){
        // Else add to canonical chain
        this.addToChain(block);
        printAddBlock(block);
        arriveBlock(block, this);
        // Generates a new minting task
        this.minting();
        // Advertise received block
        this.sendInv(block);
    }
    /**
     * acceptBlock a block.
     *
     * @param block the block
     */
    private void acceptBlock(PoW_GHOSTBlock block){
        // Else add to canonical chain
        this.addToChain(block);
        // Observe and handle new block arrival
        arriveBlock(block, this);
        printAddBlock(block);
        // Generates a new minting task
        this.minting();
        // Advertise received block
        this.sendInv(block);

    }
    /**
     * Make Node Keep Insisting.
     *
     * @param block the block
     */
    private void insistBlock(PoW_GHOSTBlock block){
        // 不同链竞争策略
        if(this.block.getHeight() > (block.getHeight() - INSISTNUM)){
            giveIn(block);
        }
        else{
            // 竞争失败
            surrender(block);
        }
    }
    /**
     * Make Node Keep Insisting.
     *
     * @param block the block
     */
    private void insistBlock(Block block){
        // 不同链竞争策略
        if(this.block.getHeight() > (block.getHeight() - INSISTNUM)){
            this.addOrphans(block, this.block);//拒绝

        }
        else{
            // 竞争失败
            surrender(block);
        }
    }
    /**
     * Receive block.
     *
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
            // Origin
            if(false == GHOST_USE_MODE){
                if(this.block.getHeight() >= block.getHeight()) {// 旧区块不要(保护)
                    addOrphans(block,this.block);
                    return;
                }

                if (!this.block.isOnSameChainAs(block)) {// 不同链则丢弃自己的区块，接受新链，
                    // 竞争策略
                    if(this.isInsistNode){
                        insistBlock(block);// 竞争坚持
                    }
                    else {
                        // If orphan mark orphan
                        this.addOrphans(this.block, block);
                        acceptBlock(block);// 最长链共识
                    }
                }
                else{// 同链的新区块接受
                    acceptBlock(block);
                }
            }
            // GHOST
            else{
                if(this.block.getHeight() >= block.getHeight()) {// 旧区块不要(保护)
                    addOrphans((PoW_GHOSTBlock)block,(PoW_GHOSTBlock)this.block);
                    return;
                }

                if (!this.block.isOnSameChainAs(block)){// 不同链
                    // 竞争策略
                    if(this.isInsistNode){
                        insistBlock((PoW_GHOSTBlock)block);// 竞争坚持
                    }
                    else {
                        // If orphan mark orphan
                        this.addOrphans((PoW_GHOSTBlock)this.block, (PoW_GHOSTBlock)block);
                        acceptBlock((PoW_GHOSTBlock)block);// 最长链共识
                    }
                }
                else{// 同链的新区块接受
                    acceptBlock((PoW_GHOSTBlock)block);
                }
            }


            return;
        }
        // 如果难度不够变成孤块  注册未登记的孤块
        else if (!this.orphans.contains(block) && !block.isOnSameChainAs(this.block)) {

            // TODO better understand - what if orphan is not valid?
            // If the block was not valid but was an unknown orphan and is not on the same chain as the
            // current block
            if(GHOST_USE_MODE) {// 招安：最长链共识 及时消除分叉
                this.addOrphans((PoW_GHOSTBlock)block, (PoW_GHOSTBlock)this.block);
            }
            else{
                this.addOrphans(block, this.block);
            }
            arriveBlock(block, this);
            return;
        }
    }

    public boolean putBusyConMap(Block block, AbstractMessageTask message, Node oppositeNode){
        if(spareLinks <= 0){
            return false;
        }

        if(this.BusyConMap.containsKey(block)){//
            this.BusyConMap.get(block).put(oppositeNode,message);// 排队重传
        }
        else {
            Map<Node,AbstractMessageTask> collisionTable = new HashMap<>();
            collisionTable.put(oppositeNode,message);
            this.BusyConMap.put(block, collisionTable);// 排队重传
        }
        return true;
    };// 排队重传
    public void DeBusyConMap(Block block, Node oppositeNode){
    // 再次发送时去除BusyConMap
        if(false == this.BusyConMap.containsKey(block)){//
            // System.out.println("Where is my Map?");
            return;
        }else if(true == this.BusyConMap.containsKey(block)) {
            if(this.BusyConMap.containsKey(block)){
                this.BusyConMap.get(block).remove(oppositeNode);// 排队重传
            }
            if(this.BusyConMap.get(block).isEmpty())this.BusyConMap.remove(block);
        }
    }
    public boolean putReConMap(Block block, AbstractMessageTask message, Node oppositeNode){
        if(spareLinks <= 0){
            return false;
        }

        if(this.ReConMap.containsKey(block)){
            this.ReConMap.get(block).put(oppositeNode,message);// 排队重传
        }
        else {
            Map<Node,AbstractMessageTask> collisionTable = new HashMap<>();
            collisionTable.put(oppositeNode,message);
            this.ReConMap.put(block, collisionTable);// 排队重传
        }
        return true;
    }
    public void RSTAllConnection(Block block, Node offerNode){
        if(ReConMap.containsKey(block)){
            this.ReConMap.get(block).remove(offerNode);// 正常传输不需要终止
//            if(this.ReConMap.get(block).size()>50){
//                System.out.println("Size:" + this.ReConMap.get(block).size());
//            }
            // 传输完毕，放弃备胎
            for (Node RstNode:this.ReConMap.get(block).keySet()){
                // RST
                AbstractMessageTask task = new RSTMessageTask(this, RstNode, block);
                putTask(task);
            }
            this.ReConMap.remove(block);
        }
        else{
            if(this.block == block){
                return;// TODO 不同端口重复传输
            }
            return;
        }
    }
//    public void BusyRST(Block block, Node offerNode) {
//
//    }

        /**
         * Receive message.
         *
         * @param message the message
         */
    public void receiveMessage(AbstractMessageTask message) {
        Node from = message.getFrom();
        if(this.downloadingBlocks.size()>3){
            System.out.println(from + "Should Not Be More Link" + this);
        }
        if (message instanceof InvMessageTask) {// 接收节点收到新区块通知
            Block block = ((InvMessageTask) message).getBlock();
            if(false == (receivedBlock.contains(block))){
                receivedBlock.add(block);
                if (!this.orphans.contains(block) && !this.downloadingBlocks.contains(block)) {// 孤块里没有区块且没在下载 则开始下载
                    if (this.consensusAlgo.isReceivedBlockValid(block, this.block)) {// 合法块
                        AbstractMessageTask task = new RecMessageTask(this, from, block);
                        putTask(task);
                        downloadingBlocks.add(block);
                        spareLinks = 2;
                    } else if (!block.isOnSameChainAs(this.block)) {// 不合法区块且不同链则接受孤块
                        // get new orphan block
                        AbstractMessageTask task = new RecMessageTask(this, from, block);
                        putTask(task);
                        downloadingBlocks.add(block);
                    }
                }
            }
            else if(downloadingBlocks.contains(block)){
                // 区块连接可以重新路由
                if(ReConMap.containsKey(block)&&spareLinks>0) {//接收繁忙
                    // 新路由可以中继
                    /*TODO BlockMessage Should been Splited*/
                    // this.interval = getLatency(this.getFrom().getRegion(), this.getTo().getRegion()) + delay;
                    AbstractMessageTask task = new RecMessageTask(this, from, block);
                    if(putReConMap(block, task, from)){
                        spareLinks --;
                        putTask(task);
                    };// 排队重传
                }
                else{//冗余接受 海王
                    AbstractMessageTask task = new RecMessageTask(this, from, block);
                    if(putReConMap(block, task, from)){
                        SpareLinkTimes ++;
                        spareLinks --;
                        putTask(task);
                    };// 排队重传
                }
                if(this.block == block){
                    System.out.println("Should Not Be More Link");
                }
            }
//            else{
//                if ((block != this.block)&&(false==this.orphans.contains(block)))
//                    System.out.println("Should Not Be ?");
//            }
        }

        if (message instanceof RecMessageTask) {// 发送节点收到获取区块请求
            this.messageQue.add((RecMessageTask) message);
            Block block = ((RecMessageTask) message).getBlock();
            if (true == sendingBlock) {
                putBusyConMap(block, message, message.getFrom());// 排队重传
                AbstractMessageTask task = new BusyMessageTask(this, from,(RecMessageTask)message);
                putTask(task);
            }
            else{
                this.sendNextBlockMessage();
            }
        }
        if (message instanceof BusyMessageTask) {// 接受节点服务繁忙通知
            BusyTimes ++;
            spareLinks ++;
            RecMessageTask busyMessage = ((BusyMessageTask) message).getMessage();
            Block block = busyMessage.getBlock();
            if (true == downloadingBlocks.contains(block)){// 排队重连
                if(false == putReConMap(block, busyMessage, from)){
                    System.out.println("There should not be can't");
                };
            }
            else{// 不需要下载RST连接
                // RST
                // AbstractMessageTask task = new RSTMessageTask(this, RstNode, block);
                // putTask(task);
                return;
            }
        }

        if (message instanceof GetBlockTxnMessageTask){// 发送节点收到获取交易请求
            this.messageQue.add((GetBlockTxnMessageTask) message);
            if (false == sendingBlock) {
                this.sendNextBlockMessage();
            }
        }

        if (message instanceof CmpctBlockMessageTask){// 接收节点
            Block block = ((CmpctBlockMessageTask) message).getBlock();
            Random random = new Random();
            float CBRfailureRate = this.isChurnNode ? CBR_FAILURE_RATE_FOR_CHURN_NODE : CBR_FAILURE_RATE_FOR_CONTROL_NODE;
            boolean success = random.nextDouble() > CBRfailureRate ? true : false;
            if(success){
                if(this.acceptedBlock.contains(block)){
                    if(this.ReConMap.containsKey(block)){
                        System.out.println("Should Not Be");// TODO Should BE
                    }
                    DelaySuccessRelayDenyTimes ++ ;
                }
                else{
                    // ReConMap
                    RSTAllConnection(block, message.getFrom());
                    downloadingBlocks.remove(block);
                    this.receiveBlock(block);
                }
            }else{
                AbstractMessageTask task = new GetBlockTxnMessageTask(this, from, block);
                putTask(task);
            }
        }

        if (message instanceof BlockMessageTask) {// 接收节点收到区块
            Block block = ((BlockMessageTask) message).getBlock();
            if(this.acceptedBlock.contains(block)){
                if(this.ReConMap.containsKey(block)){
                    System.out.println("Should Not Be");// TODO Should BE
                }
                DelaySuccessRelayDenyTimes ++ ;
            }
            else{
                // ReConMap
                RSTAllConnection(block, message.getFrom());
                downloadingBlocks.remove(block);
                this.receiveBlock(block);
            }
        }

        if (message instanceof RSTMessageTask) {// 发送节点收到拒绝区块
            Block block = ((RSTMessageTask) message).getBlock();
            RSTTimes += 1;
            if(false == this.BusyConMap.containsKey(block)){
                // Interupt block
                interuptBlock(null);
            }else if(true == this.BusyConMap.containsKey(block)) {
                Node raiseRstNode = ((RSTMessageTask) message).getFrom();
                AbstractMessageTask cancelMessageTask = this.BusyConMap.get(block).get(raiseRstNode);
                // DeMap
                DeBusyConMap(block,raiseRstNode);
                // DeQue
                if(this.messageQue.contains(cancelMessageTask)){
                    // Disconnect
                    this.messageQue.remove(cancelMessageTask);
                } else{
                    // Interupt block
                    interuptBlock(cancelMessageTask);
                }
            }



        }
        // if(this.block == null||block.getHeight() > this.block.getHeight()) {// 接受的话必须得是新的才接受
        //   this.receiveBlock(block);
        // }
        if (message instanceof PBFTVoteTask) {// 发送节点收到拒绝区块
        // Block block = ((PBFTVoteTask) message).getBlock();
        }
    }


    /**
     * Gets block size when the node fails compact block relay.
     */
    protected long getFailedBlockSize(){
        Random random = new Random();
        if(this.isChurnNode){
            int index = random.nextInt(CBR_FAILURE_BLOCK_SIZE_DISTRIBUTION_FOR_CHURN_NODE.length);
            return (long)(BLOCK_SIZE * CBR_FAILURE_BLOCK_SIZE_DISTRIBUTION_FOR_CHURN_NODE[index]);
        }else{
            int index = random.nextInt(CBR_FAILURE_BLOCK_SIZE_DISTRIBUTION_FOR_CONTROL_NODE.length);
            return (long)(BLOCK_SIZE * CBR_FAILURE_BLOCK_SIZE_DISTRIBUTION_FOR_CONTROL_NODE[index]);
        }
    }

    /**
     * Send next block message.
     */
    // send a block to the sender of the next queued recMessage
    public void sendNextBlockMessage() {
        if (this.messageQue.size() > 0) {
            Node to = this.messageQue.get(0).getFrom();
            long bandwidth = getBandwidth(this.getRegion(), to.getRegion());
            AbstractMessageTask messageTask;

            if(this.messageQue.get(0) instanceof RecMessageTask){
                Block block = ((RecMessageTask) this.messageQue.get(0)).getBlock();
                // If use compact block relay.
                if(this.messageQue.get(0).getFrom().useCBR && this.useCBR) {
                    // Convert bytes to bits and divide by the bandwidth expressed as bit per millisecond, add
                    // processing time.
                    long delay = COMPACT_BLOCK_SIZE * 8 / (bandwidth / 1000) + processingTimeExtra(processingTime, -1);

                    // Send compact block message.
                    messageTask = new CmpctBlockMessageTask(this, to, block, delay);
                } else {
                    // Else use lagacy protocol.
                    long delay = block.getSize() * 8 / (bandwidth / 1000) + processingTimeExtra(processingTime, -1);
                    messageTask = new BlockMessageTask(this, to, block, delay);
                }
            } else if(this.messageQue.get(0) instanceof GetBlockTxnMessageTask) {
                // Else from requests missing transactionPool.
                Block block = ((GetBlockTxnMessageTask) this.messageQue.get(0)).getBlock();
                long delay = getFailedBlockSize() * 8 / (bandwidth / 1000) + processingTimeExtra(processingTime, -1);
                messageTask = new BlockMessageTask(this, to, block, delay);
            } else {
                throw new UnsupportedOperationException();
            }

            sendingBlock = true;
            sendingTask = messageTask;
            putTask(messageTask);
            // 除非是交易请求否则不DeMap
            if(false == (this.messageQue.get(0) instanceof GetBlockTxnMessageTask)){
                DeBusyConMap(((RecMessageTask) this.messageQue.get(0)).getBlock(),
                                ((RecMessageTask) this.messageQue.get(0)).getFrom());
            }

            this.messageQue.remove(0);
        } else {
            sendingTask = null;
            sendingBlock = false;
        }
    }
    public void interuptBlock(AbstractMessageTask cancelTask){
        if(sendingTask == cancelTask){
            removeTask(sendingTask);
            sendingTask = null;
            if(!this.messageQue.isEmpty()){
                this.sendNextBlockMessage();
            } else {
                sendingBlock = false;
            }
        }
        else if(cancelTask == null){// Deny Task,nothing to do as you can see.What about count How many waste tra
            return;
        }

    }
    /**
     * find ForkBlock to revert BlockChain.
     *
     * @param validBlock the validBlock
     */
    private Block findForkBlock(Block validBlock){
        int acceptHeight = this.block.getHeight();
        while(validBlock.getBlockWithHeight(acceptHeight) != this.block.getBlockWithHeight(acceptHeight)){
            if(acceptHeight != 0){ acceptHeight --;}
            else{ System.out.println("acceptHeight should Not Be negative"); return null;}
        }
        return validBlock.getBlockWithHeight(acceptHeight);
    }

}
