/**
 * @file: transactionPool.java
 * @Description: 节点的交易池。矿工都拥有的交易池，完整区块链节点不会拥有，只有验证交易的区块链
 * @author Bernard
 * @date 2021/7/18
 */
package simblock.node.structure;

import simblock.node.node.MiningEnd;

import java.util.*;

import static simblock.settings.SimulationConfiguration.ENABLE_DEBBUGER_LOG;
import static simblock.simulator.Main.DEBUGGER_TEXT_FILE;

/**
 * @author: Bernard
 * @date: 2021/7/18 19:44
 * @description:
 */
public class transactionPool {
    private final MiningEnd selfMiningEnd;

    // 内存空间，分配的
    private long capacity;
    // 内存内容，交易实例
    private Map<Integer, transactionSmall> transactions;

    // 添加交易
    public void addTransactions(transactionSmall A){
        try{
            transactions.put(A.hashCode(),A);
        }
        catch (RuntimeException e){
            if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("可能是哈希碰撞了：" + e);
        }
    };
    // 去除交易
    public void removeTransactions(int transactionHash){ transactions.remove(transactionHash);};
    // 批量去除交易
    public void removeTransactionsBatch(int[] transactionHash){
        Iterator entriesIterator = Arrays.stream(transactionHash).iterator();
        while (entriesIterator.hasNext()) {
            transactions.remove( entriesIterator.next());
        }
    };
    // 初始化区块链体
    public List<transactionSmall> generateBlockTransactions(int packNum){
        Object[] transactionsHash = transactions.keySet().toArray().clone();
        Iterator entriesIterator = Arrays.stream(transactionsHash).iterator();
        List<transactionSmall> blockTransactionSmalls = new ArrayList<>();
        while (entriesIterator.hasNext() && packNum>0) {
            blockTransactionSmalls.add(transactions.get(entriesIterator.next()));
            packNum --;
        }
        return blockTransactionSmalls;
    }

    public transactionPool(MiningEnd selfMiningEnd, long capacity) {
        this.transactions = new HashMap<>();
        this.selfMiningEnd = selfMiningEnd;
        this.capacity = capacity;
    }
}
