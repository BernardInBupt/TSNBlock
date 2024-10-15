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
import static simblock.math.Scenario.scenario;
import static simblock.math.Situation.AbandonSituationProbability;
import static simblock.node.SMR3Scheduling.startTime;
import static simblock.node.node.Node.NODE_MAP;
import static simblock.node.routing.AbstractRoutingTable.*;
import static simblock.node.routing.AbstractRoutingTable.distanceGraph_Node;
import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Simulator.SIMULATED_NET_DEVS;

public class QueueingLengthPrediction {
    public static long MaxUsedMemory = 0;
    public static void main() {
        Map<Situation.RelayingMessage, Situation.Transmission> PPMessageProbability = new HashMap<Situation.RelayingMessage, Situation.Transmission>();
        int L = 1;
        for(int j = 2; j <= NUM_OF_NODES; j++) {
            SMR3Scheduling.ScheduledRequest NewSCHEDULEDREQUEST = new SMR3Scheduling.ScheduledRequest((End) NODE_MAP.get(L), (End) NODE_MAP.get(j), 1, -1);
            // 下一跳耗时
            int nextHopDelay = distanceGraph_Node(NODE_MAP.get(L), NODE_MAP.get(getIdOfNext(L, j)));
            Situation.Transmission transmission = new Situation.Transmission(startTime + nextHopDelay, L);
            PPMessageProbability.put(new Situation.RelayingMessage((End) NODE_MAP.get(L), (End) NODE_MAP.get(j), 1, DATA_SIZE_PP, startTime + 0, -1, distanceGraph_Node(NODE_MAP.get(L), NODE_MAP.get(j)),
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
            Set<Situation> Situations = new HashSet<Situation>(Scenario.scenario);
            for (Situation situation : Situations){
                Scenario.NetSlotSituation(situation, FinishSituations);
            }
            Situation SampleSituation = null;
            if(!Scenario.scenario.isEmpty()){
                SampleSituation = Scenario.scenario.iterator().next();
            }
            else{
                break;
            }

            MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
            // 获取堆内存的使用情况
            MemoryUsage heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
            System.out.println("Total Propability:" + Scenario.SumSituation() + " Time:" + SampleSituation.Time + "Total Abandon:" + AbandonSituationProbability+ "Total :" + (AbandonSituationProbability+ Scenario.SumSituation()));
            System.out.println("Heap Memory Usage:");
            System.out.println("  Init: " + heapMemoryUsage.getInit() / 1024 / 1024 + " MB");
            System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
            System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
            System.out.println("  Max: " + heapMemoryUsage.getMax() / 1024 / 1024 + " MB");
            if(heapMemoryUsage.getUsed() / 1024 / 1024 > MaxUsedMemory){
                MaxUsedMemory = heapMemoryUsage.getUsed() / 1024 / 1024;
            }
            // 获取非堆内存的使用情况
            MemoryUsage nonHeapMemoryUsage = memoryMXBean.getNonHeapMemoryUsage();
            System.out.println("Non-Heap Memory Usage:");
            System.out.println("  Init: " + nonHeapMemoryUsage.getInit() / 1024 / 1024 + " MB");
            System.out.println("  Used: " + nonHeapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
            System.out.println("  Committed: " + nonHeapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
            System.out.println("  Max: " + nonHeapMemoryUsage.getMax() / 1024 / 1024 + " MB");
            System.out.println("  ConfidenceLevel: " + ConfidenceLevel);
            // 超过24G裁剪情况
            if(heapMemoryUsage.getUsed() / 1024 / 1024 > 24000){ConfidenceLevel = ConfidenceLevel *10;}

        }
        Situation.printConsensusTimeDistribution();
        System.out.println("  MaxUsedMemory: " + MaxUsedMemory + " MB");
        Scenario.scenario.clear();
    }
}
