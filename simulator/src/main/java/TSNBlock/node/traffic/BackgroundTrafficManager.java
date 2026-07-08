package TSNBlock.node.traffic;

import TSNBlock.node.node.End;
import TSNBlock.node.node.NetDev;
import TSNBlock.node.node.Node;
import TSNBlock.node.node.OuterEnd;
import TSNBlock.node.routing.EndCoreTable;
import TSNBlock.node.task.BackgroundTrafficGeneratorTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static TSNBlock.node.node.Node.NODE_MAP;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Simulator.*;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * 背景流量管理器。
 * 负责创建逻辑外部节点 OuterEnd、构造独立泊松流，并把生成器任务放入仿真事件队列。
 */
public final class BackgroundTrafficManager {
    private static final List<BackgroundTrafficFlow> FLOWS = new ArrayList<>();

    private BackgroundTrafficManager() {
    }

    public static void reset() {
        FLOWS.clear();
    }

    public static void constructOuterEndsIfEnabled() {
        if (!ENABLE_BACKGROUND_TRAFFIC || !getSimulatedOuterEnds().isEmpty()) {
            return;
        }
        // Dense/MPLS 的兼容路径：旧逻辑仍从已有网络设备中选择一个可用出口，但最多只创建一个 OuterEnd。
        constructSingleOuterEndIfEnabled(selectGateway());
    }

    public static void constructSingleOuterEndIfEnabled(NetDev gateway) {
        if (!ENABLE_BACKGROUND_TRAFFIC || !getSimulatedOuterEnds().isEmpty()) {
            return;
        }
        if (gateway == null || gateway.SpareInterfaces.isEmpty()) {
            throw new IllegalStateException("No available Gateway port for the single OuterEnd");
        }
        OuterEnd outerEnd = new OuterEnd(nextNodeId(), 1, gateway.getRegionID(), OUTER_END_ROUTING_TABLE);
        addOuterEnd(outerEnd);
        // OuterEnd 是虚拟外部边界。WAN 下 gateway 是显式生成的专用路由器，不再从原网络里随机挑。
        gateway.buildLink(outerEnd, Internetwork_Delay, EndMTUTransmissionDelay);
    }

    public static void startIfEnabled() {
        if (!ENABLE_BACKGROUND_TRAFFIC) {
            return;
        }
        FLOWS.clear();
        List<End> blockchainEnds = new ArrayList<>(getSimulatedEnds());
        List<OuterEnd> outerEnds = new ArrayList<>(getSimulatedOuterEnds());
        if (blockchainEnds.isEmpty()) {
            return;
        }
        Random selector = new Random(BACKGROUND_TRAFFIC_RANDOM_SEED);
        for (int flowId = 1; flowId <= BACKGROUND_TRAFFIC_FLOW_COUNT; flowId++) {
            End source = blockchainEnds.get(selector.nextInt(blockchainEnds.size()));
            boolean useOuterEnd = !outerEnds.isEmpty()
                    && selector.nextDouble() < BACKGROUND_TRAFFIC_OUTER_FLOW_RATIO;
            End destination = useOuterEnd
                    ? outerEnds.get(selector.nextInt(outerEnds.size()))
                    : selectInternalDestination(blockchainEnds, source, selector);
            if (destination == null) {
                continue;
            }
            ensureTrafficConnection(source, destination);
            BackgroundTrafficFlow flow = new BackgroundTrafficFlow(
                    flowId,
                    source,
                    destination,
                    useOuterEnd,
                    BACKGROUND_TRAFFIC_RANDOM_SEED + flowId * 9973L
            );
            FLOWS.add(flow);
            scheduleFirstArrival(flow);
        }
        if (ENABLE_BACKGROUND_TRAFFIC_LOG) {
            System.out.println("Background traffic flows started:" + FLOWS.size()
                    + " outerEnds:" + outerEnds.size()
                    + " time:" + getCurrentTime());
        }
    }

    public static void emit(BackgroundTrafficFlow flow) {
        int payloadBytes = flow.samplePayloadBytes();
        BackgroundTrafficSender.send(flow, payloadBytes);
        if (ENABLE_BACKGROUND_TRAFFIC_LOG) {
            System.out.println("Background traffic emit flow:" + flow.getFlowId()
                    + " from:" + flow.getSource().getNodeID()
                    + " to:" + flow.getDestination().getNodeID()
                    + " payload:" + payloadBytes
                    + " outer:" + flow.isOuterDestination()
                    + " time:" + getCurrentTime());
        }
    }

    private static void scheduleFirstArrival(BackgroundTrafficFlow flow) {
        long startTime = Math.max(getCurrentTime(), BACKGROUND_TRAFFIC_START_TIME);
        long firstArrival = flow.sampleNextArrivalTime(startTime);
        if (firstArrival <= BACKGROUND_TRAFFIC_END_TIME) {
            putTaskAbsoluteTime(new BackgroundTrafficGeneratorTask(flow.getSource(), flow, firstArrival), firstArrival);
        }
    }

    private static End selectInternalDestination(List<End> ends, End source, Random selector) {
        if (ends.size() <= 1) {
            return null;
        }
        End destination = source;
        while (destination == source) {
            destination = ends.get(selector.nextInt(ends.size()));
        }
        return destination;
    }

    private static void ensureTrafficConnection(End source, End destination) {
        if (source.getRoutingTable() instanceof EndCoreTable) {
            ((EndCoreTable) source.getRoutingTable()).addTrafficPeer(destination);
        }
    }

    private static NetDev selectGateway() {
        return getSimulatedHops().stream()
                .filter(netDev -> !netDev.SpareInterfaces.isEmpty())
                .min(java.util.Comparator.comparingInt(Node::getNodeID))
                .orElseThrow(() -> new IllegalStateException("No available NetDev port for OuterEnd"));
    }

    private static int nextNodeId() {
        return NODE_MAP.keySet().stream().max(Integer::compareTo).orElse(0) + 1;
    }
}
