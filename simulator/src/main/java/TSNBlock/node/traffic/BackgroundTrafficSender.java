package TSNBlock.node.traffic;

import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.End;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.task.BackgroundTrafficTask;

import java.util.Map;

import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Timer.getCurrentTime;

/**
 * 背景流量发送辅助类。
 * 这里复用 HotStuff/PBFT 已使用的 EndRoutingTable + MPTCP 路径选择，不单独发明新网络模型。
 */
public final class BackgroundTrafficSender {
    private BackgroundTrafficSender() {
    }

    public static void send(BackgroundTrafficFlow flow, int payloadBytes) {
        End source = flow.getSource();
        End destination = flow.getDestination();
        RouteSelection routeSelection = selectRoute(source, destination.getNodeID());
        BackgroundTrafficTask task = new BackgroundTrafficTask(
                source,
                destination,
                payloadBytes,
                routeSelection.connection,
                routeSelection.allocatedSPLabel,
                routeSelection.peerSP,
                flow.getFlowId(),
                getCurrentTime(),
                flow.isOuterDestination(),
                "GENERAL_REQUEST"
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
            throw new IllegalStateException("Background traffic TCP connection is missing: from="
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
