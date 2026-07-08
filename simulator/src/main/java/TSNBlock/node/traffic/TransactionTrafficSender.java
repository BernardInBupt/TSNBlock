package TSNBlock.node.traffic;

import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.structure.Transaction;
import TSNBlock.node.task.TransactionBroadcastTask;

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
        task.StartTime = getCurrentTime();
        if (routeSelection.allocatedSPLabel == null) {
            task.EndSendMessage(getCurrentTime(), 0, routeSelection.connection instanceof MPTCP);
        } else {
            source.sendDataFragment(routeSelection.connection, routeSelection.allocatedSPLabel, task,
                    getCurrentTime(), routeSelection.sendPort);
        }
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
