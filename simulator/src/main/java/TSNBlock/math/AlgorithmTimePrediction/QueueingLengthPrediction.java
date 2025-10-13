// package TSNBlock.math.AlgorithmTimePrediction;
//
//
// // import TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingWithQueue;
// import TSNBlock.node.node.End;
// import TSNBlock.node.node.NetDev;
// import TSNBlock.node.routing.AbstractRoutingTable;
//
// import java.lang.management.ManagementFactory;
// import java.lang.management.MemoryMXBean;
// import java.lang.management.MemoryUsage;
// import java.util.*;
// import java.util.concurrent.*;
//
// import static simblock.math.AlgorithmTimePrediction.Scenario.mergeSituations;
// import static java.lang.Math.ceil;
// import static TSNBlock.math.AlgorithmTimePrediction.Scenario.*;
// import static TSNBlock.math.AlgorithmTimePrediction.Situation.AbandonSituationProbability;
// import static TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingWithQueue.startTime;
// import static TSNBlock.node.node.Node.NODE_MAP;
// import static TSNBlock.node.routing.AbstractRoutingTable.*;
// import static TSNBlock.node.routing.AbstractRoutingTable.getDistance;
// import static TSNBlock.settings.SimulationConfiguration.*;
// import static TSNBlock.simulator.Simulator.SIMULATED_ENDS;
// import static TSNBlock.simulator.Simulator.SIMULATED_NET_DEVS;
//
// public class QueueingLengthPrediction {
//     public static ExecutorService executor = Executors.newFixedThreadPool(20); // 创建线程池 您的 CPU 是 i7-12700，它有 12 个核心（8 性能核 + 4 效率核），并支持 20 个线程（由于开启了超线程技术）。
//     public static long MaxUsedMemory = 0;
//     public static Map<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>> OLDMESSAGESCHEDULED = new HashMap<>();
//     public static Map<Integer,Map<Integer, Map<Integer, Map<Integer, QueueTime>>>> QUEUEMESSAGESCHEDULED = new HashMap<>();// 预测排队时间，不断覆写
//     public QueueingLengthPrediction() {
//
//     }
//     public static void QUEUEMESSAGESCHEDULED_Reset() {
//         QUEUEMESSAGESCHEDULED.clear();
//         Map<Integer, Map<Integer, Map<Integer, QueueTime>>> hafromMap;
//         hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
//         QUEUEMESSAGESCHEDULED.put(1,hafromMap);
//         hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
//         QUEUEMESSAGESCHEDULED.put(2,hafromMap);
//         hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
//         QUEUEMESSAGESCHEDULED.put(3,hafromMap);
//         Map<Integer, Map<Integer, QueueTime>> ptimeMap;
//         ptimeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
//         for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
//             Map<Integer, QueueTime> patimeMap = new HashMap<Integer, QueueTime>();
//             ptimeMap.put(neighbor.getNodeID(), patimeMap);
//         }
//         QUEUEMESSAGESCHEDULED.get(1).put(NODE_MAP.get(1).getNodeID(),ptimeMap);
//         for (End from: NODE_MAP.get(1).getRoutingTable().getPeers()) {
//             Map<Integer, Map<Integer, QueueTime>> timeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
//             for (End to: SIMULATED_ENDS) {
//                 Map<Integer, QueueTime> atimeMap = new HashMap<Integer, QueueTime>();
//                 timeMap.put(to.getNodeID(), atimeMap);
//             }
//             QUEUEMESSAGESCHEDULED.get(2).put(from.getNodeID(),timeMap);
//         }
//         for (End from: SIMULATED_ENDS) {
//             Map<Integer, Map<Integer, QueueTime>> timeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
//             for (End to: SIMULATED_ENDS) {
//                 Map<Integer, QueueTime> atimeMap = new HashMap<Integer, QueueTime>();
//                 timeMap.put(to.getNodeID(), atimeMap);
//             }
//             QUEUEMESSAGESCHEDULED.get(3).put(from.getNodeID(),timeMap);
//         }}
//
//     public static class QueueTime {
//         public ConfidenceTime StartQueueTime; // 传输时延
//         public ConfidenceTime EndQueueTime; // 上一个发送节点，可以是终端
//         public QueueTime() {
//             this.StartQueueTime = new ConfidenceTime();
//             this.EndQueueTime = new ConfidenceTime();
//         }
//         public int toNumber() {
//             if(StartQueueTime.LastTime == -1 || StartQueueTime.FinalTime == -1){
//                 System.out.println("StartQueueTime Error" );
//                 return 0;
//             }
//             if(EndQueueTime.LastTime == -1 || EndQueueTime.FinalTime == -1){
//                 System.out.println("EndQueueTime Error" );
//                 return 0;
//             }
//
//             if(StartQueueTime.FinalTime > EndQueueTime.FinalTime){
//                 System.out.println("StartQueueTime>EndQueueTime Error" );
//                 return 0;
//             }
//
//             if(EndQueueTime.Probability < (1-QueuingConfidenceLevel)){
//                 System.out.println("End Probability Queue Error");
//                 return 0;
//             }
//             return (int) (EndQueueTime.FinalTime - StartQueueTime.FinalTime);
//         }
//         public static class ConfidenceTime {
//             public double Probability; // 记录的置信时间
//             public long LastTime; // 上一次时间记录
//             public long FinalTime; // 上一次时间记录
//             public ConfidenceTime() {
//                 this.Probability = 0;
//                 this.LastTime = -1;
//                 this.FinalTime = -1;
//             }
//         }
//     }
//     public static void main(Map<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>>OLDmessageScheduled) {
//         OLDMESSAGESCHEDULED = OLDmessageScheduled;
//         for (Integer rootKey : OLDmessageScheduled.keySet()) {
//             // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, Integer>>> Phase
//             Map<Integer, Map<Integer, Map<Integer, Integer>>> level1Map = OLDmessageScheduled.get(rootKey);
//
//             // 遍历第一层 Map From
//             for (Integer level1Key : level1Map.keySet()) {
//                 // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
//                 Map<Integer, Map<Integer, Integer>> level2Map = level1Map.get(level1Key);
//
//                 // 遍历第二层 Map To
//                 for (Integer level2Key : level2Map.keySet()) {
//                     // 获取第三层 Map 的值，即 Map<Integer, Integer>
//                     Map<Integer, Integer> level3Map = level2Map.get(level2Key);
//
//                     // 遍历第三层 Map Node
//                     for (Integer level3Key : level3Map.keySet()) {
//                         // 获取最内层的 Integer 值
//                         QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).put(level3Key,new QueueTime());
//                     }
//                 }
//             }
//         }
//         anti_CheckQUEUEMESSAGESCHEDULED();
//         PriorityQueue<Situation.SendingMessage> PPMessageProbability = new PriorityQueue<>();
//         int L = 1;
//         int SendShift = 1;
//
//         for(int j = 2; j <= NUM_OF_NODES; j++) {
//             SMR3SchedulingWithQueue.ScheduledRequest NewSCHEDULEDREQUEST = new SMR3SchedulingWithQueue.ScheduledRequest((End) NODE_MAP.get(L), (End) NODE_MAP.get(j), 1, -1);
//             // 下一跳耗时
//             int nextHopDelay = AbstractRoutingTable.getDistance(NODE_MAP.get(L), NODE_MAP.get(getIdOfNext(L, j)));
//             Situation.Transmission transmission = new Situation.Transmission(startTime + OLDMESSAGESCHEDULED.get(1).get(L).get(j).get(L) + SendShift + nextHopDelay, L);
//             Situation.RelayingMessage relayingMessage = new Situation.RelayingMessage((End) NODE_MAP.get(L), (End) NODE_MAP.get(j), 1, DATA_SIZE_PP,
//                     startTime + OLDmessageScheduled.get(1).get(L).get(j).get(L), -1, AbstractRoutingTable.getDistance(NODE_MAP.get(L), NODE_MAP.get(j)),
//                     NewSCHEDULEDREQUEST);
//             PPMessageProbability.add(new Situation.SendingMessage(transmission, relayingMessage));
//             SendShift++;
//         }
//         Set<Integer> NetDevSet  = new HashSet<Integer>();
//         for(NetDev netdev : SIMULATED_NET_DEVS){
//             NetDevSet.add(netdev.getNodeID());
//         }
//         Situation StartSituation = new Situation(PPMessageProbability,1.0, NetDevSet);
//         Scenario Scenario = new Scenario(StartSituation);
//         Set<Situation>  FinishSituations = new HashSet<Situation>(); //
//         // // 获取 Java 运行时的 Runtime 对象
//         // Runtime runtime = Runtime.getRuntime();
//
//         // 依次结算情况的分裂情况，但是会记录情况结算的触发时刻，完成一个间隔的结算会进行下一个间隔结算，直到完成结算
//         while(!Scenario.scenario.isEmpty()&&(!Scenario.scenario.containsKey(scenarioTime)||Scenario.SumSituation()>0.1)){
//             Set<Situation> NewScenario = new HashSet<Situation>();
//             //* 将NewScenario 移动到 Scenario.scenario 减少内存开销
//             if(Scenario.scenario.containsKey(scenarioTime)){
//                 for(int time = scenarioTime-SlotDuration;time > 0; time-=SlotDuration){
//                     if(Scenario.scenario.containsKey(time)) {
//                         System.out.println("Error ScenarioTimeTrigger"+Scenario.scenario.get(time));
//                     }
//                 }
//                 Set<Situation> currScenario = Scenario.scenario.get(scenarioTime);// 浅拷贝
//                 //* TIMECOST 0
//                 long ScenarioStart = System.currentTimeMillis();
//
//                 Set<Integer> MHash = new HashSet<>();
//                 Set<Integer> QueueHash = new HashSet<>();
//                 Set<Integer> CQFHash = new HashSet<>();
//                 // while (!currScenario.isEmpty()) {
//                 //     Situation situation = currScenario.iterator().next();
//                 //     NewScenario.addAll(NetSlotSituation(situation, FinishSituations, QueueHash));// scenario.get(scenarioTime).remove(OriginSituation);
//                 //     // executor.submit(() -> NewScenario.addAll(NetSlotSituation(situation, FinishSituations, QueueHash)));// 这里面有remove(situation)
//                 // }
//                 // 多线程处理
//
//                 List<Future<Set<Situation>>> futures = new ArrayList<>();
//                 while (!currScenario.isEmpty()) {
//                     Situation situation = currScenario.iterator().next();
//                     currScenario.remove(situation); // 移除已处理的元素
//
//                     // 提交任务到线程池
//                     futures.add(executor.submit(() -> NetSlotSituation(situation, FinishSituations, MHash, QueueHash, CQFHash)));
//                 }
//
//                 // 等待所有任务完成，并将结果合并到 NewScenario
//                 for (Future<Set<Situation>> future : futures) {
//                     try {
//                         NewScenario.addAll(future.get());
//                     } catch (InterruptedException | ExecutionException e) {
//                         e.printStackTrace();
//                     }
//                 }
//                 // 打印 MHash 集合的元素
//                 System.out.println("MHash Elements:" + MHash.size());
//                 // for (Integer element : MHash) {
//                 //     System.out.println(element);
//                 // }
//
//                 // 打印 QueueHash 集合的元素
//                 System.out.println("QueueHash Elements:" + QueueHash.size());
//                 // for (Integer element : QueueHash) {
//                 //     System.out.println(element);
//                 // }
//
//                 // 打印 CQFHash 集合的元素
//                 System.out.println("CQFHash Elements:" + CQFHash.size());
//                 // for (Integer element : CQFHash) {
//                 //     System.out.println(element);
//                 // }
//                 System.out.println("Total Propability:" + Scenario.SumSituation(NewScenario));
//                 long ScenarioEnd = System.currentTimeMillis();
//                 // System.out.println("TimeCost:"+(ScenarioEnd-ScenarioStart));
//
//                 if(ScenarioEnd - ScenarioStart > 500 || true){//每轮不超过10s
//                 // if(NewScenario.size() < 200){
//                     mergeSituations(NewScenario);// 这里JAVA参数是指针
//                 }
//                 if(MergeFlag){
//                     MergeFlag = false;
//                     mergeSituations(NewScenario);// 这里JAVA参数是指针
//                 }
//                 if((ceil((double)(scenarioTime+SlotDuration)/CYCLE)%2) == 0 && TimeOdd == true){//偶周期，偶进奇出
//                     TimeOdd = false;//最近不为奇周期
//                 }else if((ceil((double)(scenarioTime+SlotDuration)/CYCLE)%2) == 1 && TimeOdd == false){//奇周期，奇进偶出
//                     TimeOdd = true;//最近为奇周期
//                 }
//                 // 这里应该为空
//                 // 放入情况时用触发时间来放
//                 if(currScenario.isEmpty()){
//                     while(!NewScenario.isEmpty()){
//                         Situation ASituation = NewScenario.iterator().next();
//                         int InsertTime = getTriggerTime(ASituation);
//                         // 返回无效值则跳过
//                         // 否则安全插入情况
//                         if (InsertTime != Integer.MAX_VALUE){
//                             if(Scenario.scenario.containsKey(InsertTime)){
//                                 Scenario.scenario.get(InsertTime).add(ASituation);
//                             }
//                             else{
//                                 Scenario.scenario.put(InsertTime, new HashSet<>());
//                                 Scenario.scenario.get(InsertTime).add(ASituation);
//                             }
//                         }else{
//                             System.out.println("Error InsertTime:"+InsertTime);
//                         }
//                         NewScenario.remove(ASituation);
//                     }
//                 }
//                 else {
//                     System.out.println("ERROR");
//                 }
//
//                 //* 将NewScenario 移动到 Scenario.scenario 减少内存开销
//
//                 if(Scenario.scenario.isEmpty()){
//                     break;
//                 }
//                 if(ENABLE_PREDICTION_CONFIDENCE){
//                     System.out.println("Total Propability:" + Scenario.SumSituation() + " Time:" + scenarioTime + "Total Abandon:" + AbandonSituationProbability+ "TimeCost :" + (ScenarioEnd - ScenarioStart));
//                 }
//                 if(ENABLE_PREDICTION_MEMORYUSED){
//                     MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
//                     // 获取堆内存的使用情况
//                     MemoryUsage heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
//                     System.out.println("Heap Memory Usage:");
//                     System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
//                     System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
//                     if(heapMemoryUsage.getUsed() / 1024 / 1024 > MaxUsedMemory){
//                         MaxUsedMemory = heapMemoryUsage.getUsed() / 1024 / 1024;
//                     }
//                     System.out.println("  ConfidenceLevel: " + ConfidenceLevel);
//                     // 超过24G裁剪情况
//                     if(heapMemoryUsage.getUsed() / 1024 / 1024 > 24000){// && currScenario.size()> 1000000){//1901200 && Scenario.scenario.size()> 1500000
//                         // System.out.println("  Scenario.scenario.size: " + currScenario.size());
//                         ConfidenceLevel = ConfidenceLevel *10;
//                         heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
//                         System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
//                         System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
//                         Runtime.getRuntime().gc();
//                         heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
//                         System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
//                         System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
//                     }
//                 }
//                 Scenario.scenario.remove(scenarioTime);//*进入下一个间隔的结算
//             }
//
//             scenarioTime += SlotDuration;//*进入下一个间隔的结算
//         }
//         CheckQUEUEMESSAGESCHEDULED();
//
//
//         Situation.printConsensusTimeDistribution();
//         System.out.println("  MaxUsedMemory: " + MaxUsedMemory + " MB");
//         Scenario.scenario.clear();
//         // 注意该条语句十分重要
//         Runtime.getRuntime().gc();// 回收预测分析的内存，注意该条语句十分重要
//         // 注意该条语句十分重要
//     }
//
//     // 计算情况的触发时间 如果完成共识则返回Int最大值作为无效返回
//     //*冒险函数 触发时间可能不准确
//     public static int getTriggerTime(Situation situation){
//         int triggerTime = scenarioTime + SlotDuration;
//         // 队列有消息则下一间隔触发服务
//         for (Queue<Situation.RelayingMessage> queue : situation.NetDevsRecvQueue.values()) {
//             if(!queue.isEmpty()){
//                 return triggerTime;
//             }
//         }
//         // 否则以最近发生的消息传输为触发时间
//         // System.out.println("MessageList:"+situation.MessageProbability.toString());
//         int Message_MIN = Integer.MAX_VALUE;
//         if((ceil((double)(scenarioTime+SlotDuration)/CYCLE)%2) == 0){//当前是偶周期，当前是偶进奇出，下一周期是偶出
//             for (int NetDevID : situation.CQFQueue.keySet()) {
//                 if(!situation.CQFQueue.get(NetDevID).EvenQueue.isEmpty()) {
//                     Message_MIN =(int) (Math.ceil((double) (scenarioTime+SlotDuration) / CYCLE) * CYCLE);// 下一个周期开始就触发输出
//                     // System.out.println("Cycle Message_MIN:" + Message_MIN);
//                     break;
//                 }
//             }
//         }else{//奇周期
//             for (int NetDevID : situation.CQFQueue.keySet()) {
//                 if(!situation.CQFQueue.get(NetDevID).OddQueue.isEmpty()) {
//                     Message_MIN =(int) (Math.ceil((double) (scenarioTime+SlotDuration) / CYCLE) * CYCLE);// 下一个周期开始就触发输出
//                     // System.out.println("Cycle Message_MIN:" + Message_MIN);
//                     break;
//                 }
//             }
//         }
//         if(!situation.MessageProbability.isEmpty()){
//             for (Situation.SendingMessage sendingMessage : situation.MessageProbability) {
//                 if(sendingMessage.time < Message_MIN){
//                     // System.out.println("Trans Message_MIN:" + Message_MIN);
//                     Message_MIN = sendingMessage.time;
//                 }
//             }
//         }
//         // System.out.println("Message_MIN:" + Message_MIN);
//         triggerTime = (int) (Math.ceil((double) Message_MIN / SlotDuration) * SlotDuration);
//         if(triggerTime < scenarioTime + SlotDuration || triggerTime == Integer.MAX_VALUE){//TODO  触发时间不能小于scenarioTime + SlotDuration
//         // if(triggerTime < scenarioTime || triggerTime == Integer.MAX_VALUE){
//             // TODO 首轮和次轮的环境不一样
//             System.out.println("Error triggerTime:" + triggerTime + "scenarioTime:" + scenarioTime);
//             // 检查是否有一个对象的 time 字段为 "Cycle" 是否等于当前时间
//             boolean hasCycleTime = situation.MessageProbability.stream().anyMatch(msg -> msg.time == scenarioTime);  // 判断 time 是否为 "Cycle"
//             if (hasCycleTime) {
//                 System.out.println("Found a message with time = Cycle");
//             } else {
//                 System.out.println("No message with time = Cycle");
//             }
//         }
//         // System.out.println("triggerTime:"+triggerTime);
//         return triggerTime;
//     }
//     public static void CheckQUEUEMESSAGESCHEDULED() {
//
//         for (Integer rootKey : OLDMESSAGESCHEDULED.keySet()) {
//             // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, Integer>>> Phase
//             Map<Integer, Map<Integer, Map<Integer, Integer>>> level1Map = OLDMESSAGESCHEDULED.get(rootKey);
//
//             // 遍历第一层 Map From
//             for (Integer level1Key : level1Map.keySet()) {
//                 // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
//                 Map<Integer, Map<Integer, Integer>> level2Map = level1Map.get(level1Key);
//
//                 // 遍历第二层 Map To
//                 for (Integer level2Key : level2Map.keySet()) {
//                     // 获取第三层 Map 的值，即 Map<Integer, Integer>
//                     Map<Integer, Integer> level3Map = level2Map.get(level2Key);
//
//                     // 遍历第三层 Map Node
//                     for (Integer level3Key : level3Map.keySet()) {
//                         // 获取最内层的 Integer 值
//                         if(NODE_MAP.get(level3Key).identify() == "NetDev"){
//                             if(QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber()==0){
//                                 QueueTime aqueuetime = QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).get(level3Key);
//                                 System.out.println("Phase:" + rootKey + "from:" + level1Key+" to:"+level2Key+" at:"+level3Key + "start:" + aqueuetime.StartQueueTime.FinalTime + " end:" + aqueuetime.EndQueueTime.FinalTime);
//                             }
//                         }
//                     }
//                 }
//             }
//         }
//     }
//     public static void anti_CheckQUEUEMESSAGESCHEDULED() {
//
//         for (Integer rootKey : OLDMESSAGESCHEDULED.keySet()) {
//             // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, Integer>>> Phase
//             Map<Integer, Map<Integer, Map<Integer, Integer>>> level1Map = OLDMESSAGESCHEDULED.get(rootKey);
//
//             // 遍历第一层 Map From
//             for (Integer level1Key : level1Map.keySet()) {
//                 // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
//                 Map<Integer, Map<Integer, Integer>> level2Map = level1Map.get(level1Key);
//
//                 // 遍历第二层 Map To
//                 for (Integer level2Key : level2Map.keySet()) {
//                     // 获取第三层 Map 的值，即 Map<Integer, Integer>
//                     Map<Integer, Integer> level3Map = level2Map.get(level2Key);
//
//                     // 遍历第三层 Map Node
//                     for (Integer level3Key : level3Map.keySet()) {
//                         // 获取最内层的 Integer 值
//                         if(NODE_MAP.get(level3Key).identify() == "NetDev"){
//                             if(QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).get(level3Key).StartQueueTime.FinalTime!=-1){
//                                 QueueTime aqueuetime = QUEUEMESSAGESCHEDULED.get(rootKey).get(level1Key).get(level2Key).get(level3Key);
//                                 System.out.println("Phase:" + rootKey+ "from:" + level1Key+" to:"+level2Key+" at:"+level3Key + "start:" + aqueuetime.StartQueueTime.FinalTime + " end:" + aqueuetime.EndQueueTime.FinalTime);
//                             }
//                         }
//                     }
//                 }
//             }
//         }
//     }
// }
