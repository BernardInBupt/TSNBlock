package TSNBlock.node.traffic;

import TSNBlock.node.node.End;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.BlockchainTransactionGeneratorTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Simulator.getSimulatedEnds;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * 区块链交易到达与广播管理器。
 * 交易到达使用一般流量模型的 20% 速率；入口节点记录交易后再广播到全区块链网络。
 */
public final class BlockchainTransactionManager {
    private static final List<BlockchainTransactionFlow> FLOWS = new ArrayList<>();

    private BlockchainTransactionManager() {
    }

    public static void reset() {
        FLOWS.clear();
    }

    public static void startIfEnabled() {
        if (!ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC) {
            return;
        }
        FLOWS.clear();
        List<End> blockchainEnds = new ArrayList<>(getSimulatedEnds());
        if (blockchainEnds.isEmpty()) {
            return;
        }
        Random selector = new Random(BACKGROUND_TRAFFIC_RANDOM_SEED ^ 0x5DEECE66DL);
        for (int flowId = 1; flowId <= BLOCKCHAIN_TRANSACTION_FLOW_COUNT; flowId++) {
            End ingress = blockchainEnds.get(selector.nextInt(blockchainEnds.size()));
            BlockchainTransactionFlow flow = new BlockchainTransactionFlow(
                    flowId,
                    ingress,
                    BACKGROUND_TRAFFIC_RANDOM_SEED + flowId * 7919L
            );
            FLOWS.add(flow);
            scheduleFirstArrival(flow);
        }
        if (ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG) {
            System.out.println("Blockchain transaction flows started:" + FLOWS.size()
                    + " time:" + getCurrentTime());
        }
    }

    public static void emit(BlockchainTransactionFlow flow) {
        End ingress = flow.getIngressNode();
        boolean timeSensitive = flow.sampleTimeSensitive();
        Transaction transaction = new Transaction(
                ingress.getBlock(),
                ingress,
                getCurrentTime(),
                BLOCKCHAIN_TRANSACTION_PAYLOAD_BYTES,
                flow.sampleValue(),
                flow.sampleFee(),
                timeSensitive
        );
        // 入口节点先记录本地交易，再广播。重复交易在 End.receiveTransaction 中统一去重。
        ingress.receiveTransaction(transaction);
        ingress.broadcastTransaction(transaction);
        if (ENABLE_BLOCKCHAIN_TRANSACTION_TRAFFIC_LOG) {
            System.out.println("Blockchain transaction emit flow:" + flow.getFlowId()
                    + " ingress:" + ingress.getNodeID()
                    + " txn:" + transaction.getId()
                    + " timeSensitive:" + timeSensitive
                    + " time:" + getCurrentTime());
        }
    }

    private static void scheduleFirstArrival(BlockchainTransactionFlow flow) {
        long startTime = Math.max(getCurrentTime(), BACKGROUND_TRAFFIC_START_TIME);
        long firstArrival = flow.sampleNextArrivalTime(startTime);
        if (firstArrival <= BACKGROUND_TRAFFIC_END_TIME) {
            putTaskAbsoluteTime(new BlockchainTransactionGeneratorTask(flow.getIngressNode(), flow, firstArrival),
                    firstArrival);
        }
    }
}
