package TSNBlock.node.traffic;

import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.TransactionBatchBroadcastTask;
import TSNBlock.node.task.TransactionBroadcastTask;
import TSNBlock.node.task.SharedTransactionBatch;

import java.util.Collection;
import java.util.Map;

import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Timer.getCurrentTime;

/**
 * 交易广播发送器。
 * 和背景流量一样复用现有 TCP/MPTCP 传输路径，但消息到达后会进入交易记录逻辑。
 */
public final class TransactionTrafficSender {
    private TransactionTrafficSender() {
    }

    public static void send(End source, End destination, Transaction transaction) {
        RouteSelection routeSelection = selectRoute(source, destination.getNodeID());
        TransactionBroadcastTask task = new TransactionBroadcastTask(
                source,
                destination,
                BLOCKCHAIN_TRANSACTION_PAYLOAD_BYTES,
                routeSelection.connection,
                routeSelection.allocatedSPLabel,
                routeSelection.peerSP,
                transaction,
                getCurrentTime()
        );
        sendPreparedTask(source, routeSelection, task);
    }

    /**
     * 发送“一次批量广播消息”。
     *
     * 注意这里不是逐笔复用 send(...) 再循环调用：
     * - send(...) 循环会重新回到“1 条交易 = 1 条网络消息”的旧粒度；
     * - 而 sendBatch(...) 的目标正是把一个窗口内累计的多条交易压缩成 1 条业务层广播消息，
     *   再交给现有 TCP/MPTCP/MTU/ACK 模型去传输。
     */
    public static void sendBatch(End source, End destination, Collection<Transaction> transactions) {
        if (transactions == null || transactions.isEmpty()) {
            return;
        }
        RouteSelection routeSelection = selectRoute(source, destination.getNodeID());
        TransactionBatchBroadcastTask task = new TransactionBatchBroadcastTask(
                source,
                destination,
                payloadForBatch(transactions),
                routeSelection.connection,
                routeSelection.allocatedSPLabel,
                routeSelection.peerSP,
                transactions,
                getCurrentTime()
        );
        sendPreparedTask(source, routeSelection, task);
    }

    public static void sendBatch(End source, End destination, SharedTransactionBatch batch) {
        if (batch == null || batch.size() == 0) {
            return;
        }
        RouteSelection routeSelection = selectRoute(source, destination.getNodeID());
        TransactionBatchBroadcastTask task = new TransactionBatchBroadcastTask(
                source,
                destination,
                Math.multiplyExact(batch.size(), BLOCKCHAIN_TRANSACTION_PAYLOAD_BYTES),
                routeSelection.connection,
                routeSelection.allocatedSPLabel,
                routeSelection.peerSP,
                batch,
                getCurrentTime()
        );
        sendPreparedTask(source, routeSelection, task);
    }

    private static int payloadForBatch(Collection<Transaction> transactions) {
        return Math.multiplyExact(transactions.size(), BLOCKCHAIN_TRANSACTION_PAYLOAD_BYTES);
    }

    private static void sendPreparedTask(End source, RouteSelection routeSelection, TransactionBroadcastTask task) {
        task.StartTime = getCurrentTime();
        // 普通 TCP 的 allocatedSPLabel 本来就为空，但仍必须走 MTU 分片和发送端带宽占用。
        // 直接 EndSendMessage(..., 0) 会把整批交易变成零发送时延，进而绕开 1Gbps 链路模型。
        source.sendDataFragment(routeSelection.connection, routeSelection.allocatedSPLabel, task,
                getCurrentTime(), routeSelection.sendPort);
    }

    private static void sendPreparedTask(End source, RouteSelection routeSelection, TransactionBatchBroadcastTask task) {
        task.StartTime = getCurrentTime();
        source.sendDataFragment(routeSelection.connection, routeSelection.allocatedSPLabel, task,
                getCurrentTime(), routeSelection.sendPort);
    }

    private static RouteSelection selectRoute(End source, int toNodeId) {
        TCP peerTCP = ((EndRoutingTable) source.getRoutingTable()).TCPs.get(toNodeId);
        if (peerTCP == null) {
            throw new IllegalStateException("Transaction broadcast TCP connection is missing: from="
                    + source.getNodeID() + " to=" + toNodeId);
        }
        if (!PeerMPTCPMode) {
            return new RouteSelection(peerTCP, null, null, 0);
        }
        MPTCP peerMptcp = (MPTCP) peerTCP;
        int priority = 1;
        long minTime = Long.MAX_VALUE;
        for (Map.Entry<Integer, Long> entry : source.EndAvailableTransmissionTime.entrySet()) {
            if (entry.getValue() < minTime) {
                minTime = entry.getValue();
                priority = entry.getKey();
            }
        }
        int sendPort = priority + MPTCP_Start_Port - 1;
        SPLabel allocatedSPLabel = peerMptcp.SPort_RPort2SPLabel.get(sendPort).get(Basic_LSP_ReceiverPort);
        SP peerSP = null;
        if (peerMptcp.SPUnits.get(allocatedSPLabel) != null) {
            peerSP = peerMptcp.SPUnits.get(allocatedSPLabel).clone();
        }
        return new RouteSelection(peerTCP, allocatedSPLabel, peerSP, sendPort);
    }

    private static class RouteSelection {
        private final TCP connection;
        private final SPLabel allocatedSPLabel;
        private final SP peerSP;
        private final int sendPort;

        private RouteSelection(TCP connection, SPLabel allocatedSPLabel, SP peerSP, int sendPort) {
            this.connection = connection;
            this.allocatedSPLabel = allocatedSPLabel;
            this.peerSP = peerSP;
            this.sendPort = sendPort;
        }
    }
}
