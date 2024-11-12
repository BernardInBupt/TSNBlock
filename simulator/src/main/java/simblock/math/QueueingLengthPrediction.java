package simblock.math;


import simblock.node.SMR3Scheduling;
import simblock.node.node.End;
import simblock.node.node.NetDev;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


// import static simblock.math.Scenario.mergeSituations;
import static simblock.math.Situation.AbandonSituationProbability;
import static simblock.node.SMR3Scheduling.startTime;
import static simblock.node.node.Node.NODE_MAP;
import static simblock.node.routing.AbstractRoutingTable.*;
import static simblock.node.routing.AbstractRoutingTable.distanceGraph_Node;
import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Simulator.SIMULATED_ENDS;
import static simblock.simulator.Simulator.SIMULATED_NET_DEVS;

public class QueueingLengthPrediction {
    public static long MaxUsedMemory = 0;
    public static Map<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>> OLDMESSAGESCHEDULED = new HashMap<>();
    public static Map<Integer,Map<Integer, Map<Integer, Map<Integer, QueueTime>>>> QUEUEMESSAGESCHEDULED = new HashMap<>();
    public QueueingLengthPrediction() {
        Map<Integer, Map<Integer, Map<Integer, QueueTime>>> hafromMap;
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
        QUEUEMESSAGESCHEDULED.put(1,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
        QUEUEMESSAGESCHEDULED.put(2,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
        QUEUEMESSAGESCHEDULED.put(3,hafromMap);
        Map<Integer, Map<Integer, QueueTime>> ptimeMap;
        ptimeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
        for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
            Map<Integer, QueueTime> patimeMap = new HashMap<Integer, QueueTime>();
            ptimeMap.put(neighbor.getNodeID(), patimeMap);
        }
        QUEUEMESSAGESCHEDULED.get(1).put(NODE_MAP.get(1).getNodeID(),ptimeMap);
        for (End from: NODE_MAP.get(1).getRoutingTable().getPeers()) {
            Map<Integer, Map<Integer, QueueTime>> timeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, QueueTime> atimeMap = new HashMap<Integer, QueueTime>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            QUEUEMESSAGESCHEDULED.get(2).put(from.getNodeID(),timeMap);
        }
        for (End from: SIMULATED_ENDS) {
            Map<Integer, Map<Integer, QueueTime>> timeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, QueueTime> atimeMap = new HashMap<Integer, QueueTime>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            QUEUEMESSAGESCHEDULED.get(3).put(from.getNodeID(),timeMap);
        }
    }
    public static void CheckQUEUEMESSAGESCHEDULED() {

        for (Integer rootKey : OLDMESSAGESCHEDULED.keySet()) {
            // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, Integer>>> Phase
            Map<Integer, Map<Integer, Map<Integer, Integer>>> level1Map = OLDMESSAGESCHEDULED.get(rootKey);

            // 遍历第一层 Map From
            for (Integer level1Key : level1Map.keySet()) {
                // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
                Map<Integer, Map<Integer, Integer>> level2Map = level1Map.get(level1Key);

                // 遍历第二层 Map To
                for (Integer level2Key : level2Map.keySet()) {
                    // 获取第三层 Map 的值，即 Map<Integer, Integer>
                    Map<Integer, Integer> level3Map = level2Map.get(level2Key);

                    // 遍历第三层 Map Node
                    for (Integer level3Key : level3Map.keySet()) {
                        // 获取最内层的 Integer 值
                        if(NODE_MAP.get(level3Key).identify() == "NetDev"){
                            if(QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber()==0){
                                QueueTime aqueuetime = QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).get(level3Key);
                                System.out.println("Phase:" + rootKey + "from:" + level1Key+" to:"+level2Key+" at:"+level3Key + "start:" + aqueuetime.StartQueueTime + " end:" + aqueuetime.EndQueueTime);
                            }
                        }
                    }
                }
            }
        }
    }
    public static void anti_CheckQUEUEMESSAGESCHEDULED() {

        for (Integer rootKey : OLDMESSAGESCHEDULED.keySet()) {
            // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, Integer>>> Phase
            Map<Integer, Map<Integer, Map<Integer, Integer>>> level1Map = OLDMESSAGESCHEDULED.get(rootKey);

            // 遍历第一层 Map From
            for (Integer level1Key : level1Map.keySet()) {
                // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
                Map<Integer, Map<Integer, Integer>> level2Map = level1Map.get(level1Key);

                // 遍历第二层 Map To
                for (Integer level2Key : level2Map.keySet()) {
                    // 获取第三层 Map 的值，即 Map<Integer, Integer>
                    Map<Integer, Integer> level3Map = level2Map.get(level2Key);

                    // 遍历第三层 Map Node
                    for (Integer level3Key : level3Map.keySet()) {
                        // 获取最内层的 Integer 值
                        if(NODE_MAP.get(level3Key).identify() == "NetDev"){
                            if(QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).get(level3Key).StartQueueTime!=0){
                                QueueTime aqueuetime = QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).get(level3Key);
                                System.out.println("Phase:" + rootKey+ "from:" + level1Key+" to:"+level2Key+" at:"+level3Key + "start:" + aqueuetime.StartQueueTime + " end:" + aqueuetime.EndQueueTime);
                            }
                        }
                    }
                }
            }
        }
    }
    public static class QueueTime {
        public double StartQueueTime; // 传输时延
        public double EndQueueTime; // 上一个发送节点，可以是终端
        public QueueTime() {
            this.StartQueueTime = 0;
            this.EndQueueTime = 0;
        }
        public int toNumber() {
            if(StartQueueTime < 1){
                System.out.println("StartQueueTime Error" );
                return 0;
            }
            if(EndQueueTime < 1){
                System.out.println("EndQueueTime Error" );
                return 0;
            }

            if(StartQueueTime > EndQueueTime){
                System.out.println("QueueTime Error" );
                return 0;
            }
            return (int) (EndQueueTime - StartQueueTime);
        }
    }
    public static void main(Map<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>>OLDmessageScheduled) {
        OLDMESSAGESCHEDULED = OLDmessageScheduled;
        for (Integer rootKey : OLDmessageScheduled.keySet()) {
            // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, Integer>>> Phase
            Map<Integer, Map<Integer, Map<Integer, Integer>>> level1Map = OLDmessageScheduled.get(rootKey);

            // 遍历第一层 Map From
            for (Integer level1Key : level1Map.keySet()) {
                // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
                Map<Integer, Map<Integer, Integer>> level2Map = level1Map.get(level1Key);

                // 遍历第二层 Map To
                for (Integer level2Key : level2Map.keySet()) {
                    // 获取第三层 Map 的值，即 Map<Integer, Integer>
                    Map<Integer, Integer> level3Map = level2Map.get(level2Key);

                    // 遍历第三层 Map Node
                    for (Integer level3Key : level3Map.keySet()) {
                        // 获取最内层的 Integer 值
                        QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).put(level3Key,new QueueTime());
                    }
                }
            }
        }
        anti_CheckQUEUEMESSAGESCHEDULED();
        Map<Situation.RelayingMessage, Situation.Transmission> PPMessageProbability = new HashMap<Situation.RelayingMessage, Situation.Transmission>();
        int L = 1;
        for(int j = 2; j <= NUM_OF_NODES; j++) {
            SMR3Scheduling.ScheduledRequest NewSCHEDULEDREQUEST = new SMR3Scheduling.ScheduledRequest((End) NODE_MAP.get(L), (End) NODE_MAP.get(j), 1, -1);
            // 下一跳耗时
            int nextHopDelay = distanceGraph_Node(NODE_MAP.get(L), NODE_MAP.get(getIdOfNext(L, j)));
            Situation.Transmission transmission = new Situation.Transmission(startTime + OLDMESSAGESCHEDULED.get(1).get(L).get(j).get(L) +nextHopDelay, L);
            PPMessageProbability.put(new Situation.RelayingMessage((End) NODE_MAP.get(L), (End) NODE_MAP.get(j), 1, DATA_SIZE_PP,
                    startTime + OLDmessageScheduled.get(1).get(L).get(j).get(L), -1, distanceGraph_Node(NODE_MAP.get(L), NODE_MAP.get(j)),
                    NewSCHEDULEDREQUEST), transmission);
        }
        Set<Integer> NetDevSet  = new HashSet<Integer>();
        for(NetDev netdev : SIMULATED_NET_DEVS){
            NetDevSet.add(netdev.getNodeID());
        }
        Situation StartSituation = new Situation(PPMessageProbability,1.0, NetDevSet);
        Scenario Scenario = new Scenario(StartSituation);
        boolean endDetectFlag = false; // 检测结束的指示器
        // int NumberOfSituationsLastRound = Scenario.scenario.size(); // 前一轮情况数目
        Set<Situation>  FinishSituations = new HashSet<Situation>(); //
        // // 获取 Java 运行时的 Runtime 对象
        // Runtime runtime = Runtime.getRuntime();


        while(!Scenario.scenario.isEmpty()&&(Scenario.SumSituation()>0.1)){
            Set<Situation> NewScenario = new HashSet<Situation>();
            // 将NewScenario 移动到 Scenario.scenario 减少内存开销
            while(!Scenario.scenario.isEmpty()){
                NewScenario.addAll(Scenario.NetSlotSituation(Scenario.scenario.iterator().next(), FinishSituations));
            }

            // 将NewScenario 移动到 Scenario.scenario 减少内存开销
            if(Scenario.scenario.isEmpty()){
                while(!NewScenario.isEmpty()){
                    Situation ASituation = NewScenario.iterator().next();
                    Scenario.scenario.add(ASituation);
                    NewScenario.remove(ASituation);
                }
            }
            else {
                System.out.println("ERROR");
            }

            Situation SampleSituation = null;
            if(!Scenario.scenario.isEmpty()){
                SampleSituation = Scenario.scenario.iterator().next();
            }
            else{
                break;
            }
            if(ENABLE_PREDICTION_CONFIDENCE){
                System.out.println("Total Propability:" + Scenario.SumSituation() + " Time:" + SampleSituation.Time + "Total Abandon:" + AbandonSituationProbability+ "Total :" + (AbandonSituationProbability+ Scenario.SumSituation()));
            }
            if(ENABLE_PREDICTION_MEMORYUSED){
                MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
                // 获取堆内存的使用情况
                MemoryUsage heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
                System.out.println("Heap Memory Usage:");
                System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
                System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
                if(heapMemoryUsage.getUsed() / 1024 / 1024 > MaxUsedMemory){
                    MaxUsedMemory = heapMemoryUsage.getUsed() / 1024 / 1024;
                }
                System.out.println("  ConfidenceLevel: " + ConfidenceLevel);
                // 超过24G裁剪情况
                if(heapMemoryUsage.getUsed() / 1024 / 1024 > 24000 && Scenario.scenario.size()> 1000000){//1901200 && Scenario.scenario.size()> 1500000
                    System.out.println("  Scenario.scenario.size: " + Scenario.scenario.size());
                    ConfidenceLevel = ConfidenceLevel *10;
                    heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
                    System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
                    System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
                    Runtime.getRuntime().gc();
                    heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
                    System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
                    System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
                }
            }
        }
        CheckQUEUEMESSAGESCHEDULED();


        Situation.printConsensusTimeDistribution();
        System.out.println("  MaxUsedMemory: " + MaxUsedMemory + " MB");
        Scenario.scenario.clear();
        // 注意该条语句十分重要
        Runtime.getRuntime().gc();// 回收预测分析的内存，注意该条语句十分重要
        // 注意该条语句十分重要
    }
}
