package simblock.node.transaction;

/**
 * @author: Bernard
 * @date: 2023/8/16 16:57
 * @description:
 */
import simblock.node.Node;
import simblock.node.block.Block;

import static simblock.settings.BlockConfiguration.genesisSizeConf;
import static simblock.settings.SimulationConfiguration.ALGO;
/**
 * The representation of a Transaction.
 */
public class Transaction implements Comparable<Transaction>{

    /**
     * The current height of the Transaction.
     */
    private final int height;

    /**
     * The parent {@link Block}.
     */
    private final Block parent;

    /**
     * The {@link Node} that raise the Transaction.
     */
    private final Node sender;

    /**
     * Minting timestamp, absolute time since the beginning of the simulation.
     */
    private final long time;

    /**
     * the Transaction size, relative with propagation_delay
     */
    private final long size;

    /**
     * The target Transaction propagation finished time in milliseconds.
     */
    public long propagationFinished;

    /**
     * Transaction unique id.
     */
    private final int id;

    /**
     * Transaction unique id.
     */
    private final double value;

    /**
     * Transaction unique id.
     */
    private final double fee;


    /**
     * Latest known Transaction id.
     */
    private static int latestId = 0;

    /**
     * Instantiates a new Transaction.
     *
     * @param parent the parent
     * @param sender the minter
     * @param time   the time
     */
    public Transaction(Block parent, Node sender, long time, long size, double value, double fee) {
        this.height = parent == null ? 0 : parent.getHeight() + 1;
        this.parent = parent;
        this.sender = sender;
        this.time = time;
        this.propagationFinished = time;
        this.size = size;
        this.id = latestId;
        this.value = value;
        this.fee = fee;
        latestId++;
    }

    /**
     * Get height int.
     *
     * @return the int
     */
    public int getHeight() {    return this.height;  }

    /**
     * Get parent Transaction.
     *
     * @return the Transaction
     */
    public Block getParent() {    return this.parent;  }

    /**
     * Get minter node.
     *
     * @return the node
     */
    @SuppressWarnings("unused")
    public Node getSender() {    return this.sender;  }

    /**
     * Get time.
     *
     * @return the time
     */
    public long getTime() {    return this.time;  }

    /**
     * Get Size.
     *
     * @return the Size
     */
    public long getSize() {    return this.size;  }

    /**
     * Gets the Transaction id.
     *
     * @return the id
     */
    public int getId() {    return this.id;  }


    /**
     * Recursively searches for the Transaction at the provided height.
     *
     * @param height the height
     * @return the Transaction with the provided height
     */
    public Block getBlockWithHeight(int height) {
        if (this.height < height) {// 错误查询
            return null;
        }
        if (this.height == height) {
            return this.parent;
        } else {// 递归寻找父区块
            return this.parent.getBlockWithHeight(height);
        }
    }

    /**
     * Checks if the provided Transaction is on the same chain as self.
     *
     * @param Transaction the Transaction to be checked
     * @return true if Transaction are on the same chain false otherwise
     */
    public boolean isOnSameChainAs(Transaction Transaction) {
        if (Transaction == null) {//空
            return false;
        } else if (this.height <= Transaction.height) {//非空 该区块超前 //T我过时了 F我的区块被否定了
            return this.equals(Transaction.getBlockWithHeight(this.height));// T 我认可的区块已经被接受并有新的人支持 F 这是一个比我超前的竞争区块链条
        } else {//非空 该区块落后 //T过时   F失败竞争
            // TODO return T时 会发生冒险，下游程序会接受旧区块
            // 已经补充
            return this.getBlockWithHeight(Transaction.height).equals(Transaction);// T 我收到的块已经被我认可了 F 这是一个比我劣势的竞争区块
        }
    }
    /**
     * Compares the two Transaction Height.
     */
    @Override
    public int compareTo(Transaction o) {
        int order = this.getHeight() - o.getHeight();
        if(order == 0){
            order = o.id - this.id;
        }
        return order;
    }
    /**
     * A sorted queue of scheduled tasks.
     */
    // private static final PriorityQueue<Timer.ScheduledTask> BlockQueue = new PriorityQueue<>();

}