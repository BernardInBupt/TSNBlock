// package TSNBlock.math.AlgorithmTimePrediction;
//
// import java.util.*;
//
// import static java.lang.Math.ceil;
// import static TSNBlock.math.PoissonProbability.poissonProbability;
// import static TSNBlock.math.AlgorithmTimePrediction.QueueingLengthPrediction.QUEUEMESSAGESCHEDULED;
// import static TSNBlock.math.AlgorithmTimePrediction.Situation.RelayingMessage;
// import static TSNBlock.math.AlgorithmTimePrediction.Situation.BipartiteQueue;
//
//
// import static TSNBlock.node.node.Node.NODE_MAP;
// import static TSNBlock.node.routing.AbstractRoutingTable.getDistance;
// import static TSNBlock.node.routing.AbstractRoutingTable.getIdOfNext;
// import static TSNBlock.settings.SimulationConfiguration.*;
//
// public class Scenario {
//     public static int scenarioTime = 0;
//     public static boolean TimeOdd = true;
//     public static boolean MergeFlag = false;
//
//     public static final Map<Integer, Set<Situation>> scenario = new HashMap<Integer, Set<Situation>>();
//
//     public Scenario(Situation startSituation) {
//         scenarioTime = 0;
//         TimeOdd = true;
//         MergeFlag = false;
//         scenario.put(0, new HashSet<>());
//         scenario.get(0).add(startSituation);
//     }
//     // 计算当前情况覆盖总事件率
//     public static double SumSituation() {
//         double sumProbability = 0.0;
//
//         // 遍历 Map 中的每个键值对
//         for (Map.Entry<Integer, Set<Situation>> entry : scenario.entrySet()) {
//             Integer key = entry.getKey();           // 获取键
//             Set<Situation> situations = entry.getValue();  // 获取值，即 Set<Situation>
//
//             // 遍历 Set<Situation> 中的每个 Situation
//             for (Situation situation : situations) {
//                 sumProbability += situation.SituationProbability;  // 累加 Situation 的概率
//             }
//         }
//         return sumProbability;
//     }
//     public static double SumSituation(Set<Situation> NewSituations) {
//         double sumProbability = 0.0;
//
//         // 遍历 Map 中的每个键值对
//         for (Map.Entry<Integer, Set<Situation>> entry : scenario.entrySet()) {
//             Integer key = entry.getKey();           // 获取键
//             Set<Situation> situations = entry.getValue();  // 获取值，即 Set<Situation>
//
//             // 遍历 Set<Situation> 中的每个 Situation
//             for (Situation situation : situations) {
//                 sumProbability += situation.SituationProbability;  // 累加 Situation 的概率
//             }
//         }
//         for(Situation situation : NewSituations) {
//             sumProbability += situation.SituationProbability;
//         }
//         return sumProbability;
//     }
//
//
//     // 计算下一个时刻的情况
//     // 先入队，再出队。但是由于队长记录，不会计算刚入队请求的服务过程。
//     public static Set<Situation> NetSlotSituation(Situation situation, Set<Situation>  FinishSituations, Set<Integer> MHash, Set<Integer> QueueHash, Set<Integer> CQFHash){
//         // 网络设备的队长 先寄存
//         // NetDevId - QueueLength
//         Map<Integer, Integer> NetDevQueueLength = new HashMap<Integer, Integer>();
//         for (Integer NetDev : situation.NetDevsRecvQueue.keySet()) {
//             NetDevQueueLength.put(NetDev, situation.NetDevsRecvQueue.get(NetDev).size());
//         }
//         synchronized(Scenario.class) {
//             if (!QueueHash.contains(NetDevQueueLength.values().hashCode())) {
//                 QueueHash.add(NetDevQueueLength.values().hashCode());
//                 // System.out.println("NetDevQueueLength: " + NetDevQueueLength.values());
//             }
//             if (!MHash.contains(Arrays.hashCode(situation.MessageProbability.toArray()))){
//                 MHash.add(Arrays.hashCode(situation.MessageProbability.toArray()));
//             }
//             if (!CQFHash.contains(situation.CQFQueue.hashCode())) {
//                 CQFHash.add(situation.CQFQueue.hashCode());
//             }
//         }
//
//         // 入队
//         ////
//         EnQueue(situation, FinishSituations);
//         // 传输时间 CQF出队的
//         int transDuration = 1;
//         if((ceil((double)(scenarioTime+SlotDuration)/CYCLE)%2) == 0 && TimeOdd == true){//偶周期，偶进奇出
//             if(MergeFlag == false){
//                 System.out.println("Cycle: " + CYCLE);
//                 for (int NetDevID : situation.CQFQueue.keySet()) {
//                     System.out.println("CQFQueue: " + situation.CQFQueue.get(NetDevID).OddQueue);
//                 }
//                 for (int NetDevID : situation.NetDevsRecvQueue.keySet()) {
//                     System.out.println("InputQueue: " + situation.NetDevsRecvQueue.get(NetDevID));
//                 }
//             }
//             MergeFlag = true;
//             for (int NetDevID : situation.CQFQueue.keySet()) {
//                 int outputQueue = 0;
//                 for (RelayingMessage Message : situation.CQFQueue.get(NetDevID).OddQueue) {
//                     situation.MessageProbability.add(new Situation.SendingMessage(new Situation.Transmission(((scenarioTime  + SlotDuration) - ((scenarioTime  + SlotDuration)%CYCLE)) + outputQueue * transDuration +  getDistance(NODE_MAP.get(NetDevID),NODE_MAP.get(getIdOfNext(NetDevID, Message.to.getNodeID()))), NetDevID),Message));
//                     outputQueue++;
//                 }
//                 situation.CQFQueue.get(NetDevID).OddQueue.clear();
//             }
//         }else if((ceil((double)(scenarioTime+SlotDuration)/CYCLE)%2) == 1 && TimeOdd == false){//奇周期，奇进偶出
//             if(MergeFlag == false){
//                 System.out.println("Cycle: " + CYCLE);
//                 for (int NetDevID : situation.CQFQueue.keySet()) {
//                     System.out.println("CQFQueue: " + situation.CQFQueue.get(NetDevID).EvenQueue);
//                 }
//                 for (int NetDevID : situation.NetDevsRecvQueue.keySet()) {
//                     System.out.println("InputQueue: " + situation.NetDevsRecvQueue.get(NetDevID));
//                 }
//             }
//             MergeFlag = true;
//             for (int NetDevID : situation.CQFQueue.keySet()) {
//                 int outputQueue = 0;
//                 for (RelayingMessage Message : situation.CQFQueue.get(NetDevID).EvenQueue) {
//                     situation.MessageProbability.add(new Situation.SendingMessage(new Situation.Transmission(((scenarioTime  + SlotDuration) - ((scenarioTime  + SlotDuration)%CYCLE)) + outputQueue * transDuration+  getDistance(NODE_MAP.get(NetDevID),NODE_MAP.get(getIdOfNext(NetDevID, Message.to.getNodeID()))), NetDevID),Message));
//                     outputQueue++;
//                 }
//                 situation.CQFQueue.get(NetDevID).EvenQueue.clear();
//             }
//         }
//         // 出队
//         Set<Situation> situationsAfterServe = DeQueue(situation, NetDevQueueLength);
//         if (!situationsAfterServe.isEmpty()){
//             // 去除完成的情况
//             if (situationsAfterServe.iterator().next().consensusFlag) {
//                 // 使用 Iterator 安全删除符合条件的元素
//                 Iterator<Situation> iterator = situationsAfterServe.iterator();
//                 while (iterator.hasNext()) {
//                     Situation situationAfterServe = iterator.next();
//                     if (situationAfterServe.MessageProbability.isEmpty() && areAllQueuesEmpty(situationAfterServe.NetDevsRecvQueue) && areAllCQFQueuesEmpty(situationAfterServe.CQFQueue) && situationAfterServe.ArrivedMessages.get(L).get(4).size() == NUM_OF_NODES) {
//                         iterator.remove();  // 使用 Iterator 的 remove 方法来删除元素
//                     }
//                 }
//             }
//         }
//         return situationsAfterServe;
//     }
//     public static boolean areAllCQFQueuesEmpty(Map<Integer, BipartiteQueue> CQFQueue) {
//         // 遍历 Map 中的每个 BipartiteQueue
//         for (BipartiteQueue queue : CQFQueue.values()) {
//             // 如果队列不为空，则返回 false
//             if (!queue.isEmpty()) {
//                 return false;
//             }
//         }
//         // 如果所有队列都为空，则返回 true
//         return true;
//     }
//
//     public static boolean areAllQueuesEmpty(Map<Integer, Queue<RelayingMessage>> NetDevsRecvQueue) {
//         // 遍历 Map 中的每个队列
//         for (Queue<RelayingMessage> queue : NetDevsRecvQueue.values()) {
//             // 如果队列不为空，则返回 false
//             if (!queue.isEmpty()) {
//                 return false;
//             }
//         }
//         // 如果所有队列都为空，则返回 true
//         return true;
//     }
//
//     private static Set<Situation> DeQueue(Situation OriginSituation, Map<Integer, Integer> NetDevQueueLength) {
//         Set<Situation> NewSituations = new HashSet<Situation>();
//         NewSituations.add(OriginSituation);// 按照每个交换机依次分裂
//         // scenario.get(scenarioTime).remove(OriginSituation);
//         // 生成所有队列状态0
//         for (Integer NetDevId : NetDevQueueLength.keySet()) {
//             // 复制以保护一下
//             Set<Situation> TempSituations = new HashSet<Situation>(NewSituations);
//             // 每个交换机服务情况开分裂情况，分裂后旧情况就作废了
//             NewSituations.clear();// 分裂后等待新情况
//             // 计算在这个交换机会分裂多少情况
//             for (Situation situation : TempSituations) {
//                 // 加速读写
//                 //// 没做克隆保护
//                 Map<Integer, Queue<RelayingMessage>> NetDevsQueue = situation.NetDevsRecvQueue;
//                 Map<Integer, Situation.BipartiteQueue> CQFQueue = situation.CQFQueue;
//                 NewSituations.addAll(findDeQueueStates(NetDevQueueLength, NetDevsQueue, NetDevId, situation, CQFQueue));// 新情况可能会再分裂
//
//             }
//             // 直到所有情况都分裂完成
//         }
//         //
//         return NewSituations;
//     }
//
//     public static Set<Situation> findDeQueueStates(Map<Integer, Integer> NetDevQueueLength, Map<Integer, Queue<RelayingMessage>> NetDevsQueue, int NetDevId, Situation situation, Map<Integer, Situation.BipartiteQueue> CQFQueue) {
//         Set<Situation> NewSituations = new HashSet<Situation>();
//         int currentQueueLength = NetDevQueueLength.get(NetDevId);
//         // System.out.println("NetDevId: " + NetDevId);
//         for (int k = 0; k <= currentQueueLength; k++) {
//             // 恰好完成k个服务的概率
//             double SituationProbability = poissonProbability(Lambda,k,SlotDuration);
//             if(k == currentQueueLength){
//                 //// 完成所有的服务的概率是1减去其他情况
//                 double ClearQueueProbability = 1.0;//清除队列的概率
//                 for (int a = 0; a < currentQueueLength; a++) {
//                     double aPoissonProbability = poissonProbability(Lambda,a,SlotDuration);
//                     if(aPoissonProbability>0 && aPoissonProbability<= 1.0){
//                         ClearQueueProbability -= poissonProbability(Lambda,a,SlotDuration);
//                     }
//                 }
//                 SituationProbability = ClearQueueProbability;
//             }
//             // System.out.println("SituationProbability: " + SituationProbability + " k: " + k);
//             // 生成出队后情况，完成分裂
//             if(SituationProbability < ConfidenceLevel || SituationProbability > 1){
//                 continue;
//             }
//             // 申请出队后队列的内存
//             Map<Integer, Queue<RelayingMessage>> newNetDevsQueue = new HashMap<Integer, Queue<RelayingMessage>>();
//             Map<Integer, Situation.BipartiteQueue> newCQFQueue = new HashMap<Integer, Situation.BipartiteQueue>();
//             // 复制多个交换机的队列
//             for (Map.Entry<Integer, Queue<RelayingMessage>> entry : NetDevsQueue.entrySet()) {
//                 Integer key = entry.getKey();
//                 Queue<RelayingMessage> originalQueue = entry.getValue();
//
//                 // 深拷贝队列中的每个元素
//                 Queue<RelayingMessage> copiedQueue = new LinkedList<>(originalQueue);
//
//                 newNetDevsQueue.put(key, copiedQueue);
//             }
//             // 复制多个交换机的CQF队列
//             for (Map.Entry<Integer, Situation.BipartiteQueue> entry : CQFQueue.entrySet()) {
//                 Integer key = entry.getKey();
//                 Queue<RelayingMessage> originalOddQueue = entry.getValue().OddQueue;
//                 Queue<RelayingMessage> originalEvenQueue = entry.getValue().EvenQueue;
//
//                 // 深拷贝队列中的每个元素
//                 Queue<RelayingMessage> copiedOddQueue = new LinkedList<>(originalOddQueue);
//                 Queue<RelayingMessage> copiedEvenQueue = new LinkedList<>(originalEvenQueue);
//
//                 newCQFQueue.put(key, new Situation.BipartiteQueue(copiedOddQueue, copiedEvenQueue));
//
//             }
//             //// 出队的消息队列
//             Queue<RelayingMessage> DeQueueMessageQueue = new LinkedList<RelayingMessage>();
//             for (int i = 0; i <= k; i++) {
//                 if(i != 0){
//                     // System.out.println("Size" + newNetDevsQueue.get(NetDevId).size());
//                     RelayingMessage Message = newNetDevsQueue.get(NetDevId).remove();
//                     if((ceil((double)(scenarioTime+1)/CYCLE)%2) == 0){//偶周期，偶进奇出
//                         // if(newCQFQueue.get(NetDevId).EvenQueue.contains(Message)){
//                         //     System.out.println("EvenQueue Error Duplicate:" + Message.toString());
//                         // }
//                         newCQFQueue.get(NetDevId).EvenQueue.add(Message);
//                     }else{//奇周期，奇进偶出
//                         // if(newCQFQueue.get(NetDevId).OddQueue.contains(Message)){
//                         //     System.out.println("OddQueue Error Duplicate:" + Message.toString());
//                         // }
//                         newCQFQueue.get(NetDevId).OddQueue.add(Message);
//                     }
//                     synchronized(Scenario.class){
//                         double endQueuePro = QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime.Probability;
//                         // System.out.println("EndQueuePro: " + endQueuePro + " Phase: " + Message.phase+ "From: " + Message.from.getNodeID() + " To: " + Message.to.getNodeID());
//                         if(endQueuePro < 1.0){
//                             endQueuePro = endQueuePro + situation.SituationProbability * SituationProbability;// 不断积累达到概率，直到超过阈值
//                             // System.out.println("AddedEndQueuePro: " + endQueuePro + " Phase: " + Message.phase+ "From: " + Message.from.getNodeID() + " To: " + Message.to.getNodeID()+
//                             // "situation.SituationProbability:"+situation.SituationProbability+"SituationProbability:"+SituationProbability + "plus:" +situation.SituationProbability * SituationProbability);
//
//                             QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime.LastTime = scenarioTime;
//                             QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime.Probability = endQueuePro;// 不断积累达到概率，直到超过阈值
//
//                             if((endQueuePro > (1.0 - QueuingConfidenceLevel))){
//                                 if(QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime.FinalTime ==-1){
//                                     QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime.FinalTime = scenarioTime;
//                                 }
//                             }else{
//                                 // 超时还确定不了什么时候能按照概率发完，千万不要出现这种情况，如果出现就减少QueuingConfidenceLevel，不能高于0.5
//                                 // 此外还可以
//                                 if(QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).StartQueueTime.FinalTime > 1){
//                                     if((scenarioTime - SlotDuration - QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).StartQueueTime.LastTime > 100*NETDEVPROCESSDURATION)&&
//                                             (QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime.FinalTime ==-1)){
//                                         QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime.FinalTime =
//                                                 QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime.LastTime;
//                                         System.out.println("Error QueuingConfidenceLevel is too small");
//                                         System.out.println("EndLastTime:" +QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime.LastTime+
//                                                 " ScenarioTime:" + scenarioTime);
//
//                                     }
//
//                                 }
//                             }
//                         }else{
//                             System.out.println("Error End Probability > 1");
//                         }
//                     }
//                 }
//             }
//
//             Situation newSituation = situation.CloneIntoNewSituation(SituationProbability, newNetDevsQueue, DeQueueMessageQueue, NetDevId , newCQFQueue);
//             // 如果不为空加入情况中
//             if(newSituation != null){
//                 if(ENABLE_PREDICTION_CQFQUEUE){System.out.println("After Served The CQFQueue is :"+newSituation.CQFQueue.toString());}
//                 NewSituations.add(newSituation);
//             }
//         }
//         return NewSituations;
//     }
//     // 完成完整共识返回真值，即加上达成共识值后之后的通讯
//     private static void EnQueue(Situation situation, Set<Situation>  FinishSituation) {
//         // 缓存前先排序
//         situation.sortMessages();
//         // 缓存需要删除的消息
//         List<Situation.SendingMessage> toRemove = new ArrayList<>();
//         for (Iterator<Situation.SendingMessage> iterator = situation.MessageProbability.iterator(); iterator.hasNext(); ) {
//             Situation.SendingMessage sendingMessage = iterator.next();
//             if (sendingMessage.time <= scenarioTime) { // 消息抵达 开始结算
//                 toRemove.add(sendingMessage); // 添加到删除缓存
//                 // System.out.println("Remove SM:" + sendingMessage.toString());
//             }
//             else{
//                 // System.out.println("NoRemove SM:" + sendingMessage.toString());
//                 continue;
//             }
//         }
//         // System.out.println("toRemove:" + toRemove.toString());
//
//         for (Situation.SendingMessage sendingMessage : toRemove) {
//             RelayingMessage Message = sendingMessage.relayingMessage;
//             // 接收到信息的节点
//             int IdOfNext = getIdOfNext(sendingMessage.trans.lastId, Message.to.getNodeID());
//
//             // 消息抵达后如果完成共识则返回真
//             if (Message.to.getNodeID() == IdOfNext) { // 抵达终点
//                 if (situation.ArrivedMessage(Message)) { // 完成共识
//                     FinishSituation.add(situation);
//                     situation.MessageProbability.remove(sendingMessage); // 添加到删除缓存
//                 } else {
//                     situation.MessageProbability.remove(sendingMessage); // 添加到删除缓存
//                 }
//             } else {
//                 // 进入队列
//                 synchronized(Scenario.class) {
//                     double startQueuePro = QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(IdOfNext).StartQueueTime.Probability;
//                     if (startQueuePro < 1.0) {
//                         startQueuePro = startQueuePro + situation.SituationProbability;
//                         QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(IdOfNext).StartQueueTime.LastTime = scenarioTime;
//                         QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(IdOfNext).StartQueueTime.Probability = startQueuePro;
//                         if ((startQueuePro > QueuingConfidenceLevel) && (QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(IdOfNext).StartQueueTime.FinalTime == -1)) {
//                             QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(IdOfNext).StartQueueTime.FinalTime = scenarioTime;
//                         }
//                     } else {
//                         System.out.println("Error Start Probability > 1");
//                     }
//                 }
//                 // System.out.println("situation:" + situation + " scenarioTime:" + scenarioTime);
//
//                 if (situation.NetDevsRecvQueue.get(IdOfNext).contains(Message)) {
//                     System.out.println("Error? Message:" + Message.toString());
//                 }
//                 situation.NetDevsRecvQueue.get(IdOfNext).add(Message);
//                 // 执行删除缓存的所有元素
//                 // System.out.println("situation.MessageProbability:" + situation.MessageProbability.toString());
//                 // System.out.println("removed sendingMessage:" + sendingMessage.toString());
//                 situation.MessageProbability.remove(sendingMessage); // 添加到删除缓存
//                 // System.out.println("after situation.MessageProbability:" + situation.MessageProbability.toString());
//             }
//         }
//         // System.out.println("after situation.MessageProbability:" + situation.MessageProbability.toString());
//     }
//
//     // 合并同类型的Situation对象，返回一个新的合并后的集合
//     public static void mergeSituations(Set<Situation> scenario) {
//         System.out.println("Merging Situations...Size:" + scenario.size());
//         Set<Situation> situations = scenario;
//         Map<Integer, Situation> mergedSituationsMap = new HashMap<>();
//
//         // 遍历所有情况，生成唯一的Key进行合并
//         for (Situation situation : situations) {
//             int key = generateKey(situation);
//             // System.out.println("Key:" + key);
//
//             // 如果该Key已经存在，合并Situation
//             if (mergedSituationsMap.containsKey(key)) {
//                 Situation existingSituation = mergedSituationsMap.get(key);
//                 // mergeSituations(existingSituation, situation);
//                 existingSituation.SituationProbability += situation.SituationProbability;
//             } else {
//                 // 如果该Key不存在，直接放入Map
//                 mergedSituationsMap.put(key, situation);
//             }
//         }
//         // Set<Situation> situations = scenario;
//         // Map<Integer, Situation> mergedSituationsMap = new ConcurrentHashMap<>();
//         // List<Future<Void>> futures = new ArrayList<>();
//         // // 遍历所有情况，生成唯一的Key进行合并
//         // for (Situation situation : situations) {
//         //     futures.add((Future<Void>) executor.submit(() -> {
//         //         int key = generateKey(situation);
//         //         // System.out.println("Key:" + key);
//         //
//         //         // 如果该Key已经存在，合并Situation
//         //         if (mergedSituationsMap.containsKey(key)) {
//         //             Situation existingSituation = mergedSituationsMap.get(key);
//         //             // mergeSituations(existingSituation, situation);
//         //             existingSituation.SituationProbability += situation.SituationProbability;
//         //         } else {
//         //             // 如果该Key不存在，直接放入Map
//         //             mergedSituationsMap.put(key, situation);
//         //         }
//         //     }));
//         // }
//         //
//         // // 等待所有任务完成
//         // for (Future<Void> future : futures) {
//         //     try {
//         //         future.get();
//         //     } catch (InterruptedException | ExecutionException e) {
//         //         e.printStackTrace();
//         //     }
//         // }
//         scenario.clear();
//         scenario.addAll(mergedSituationsMap.values());
//         Runtime.getRuntime().gc();// 回收预测分析的内存，注意该条语句十分重要
//         System.out.println("After Merged Situations...Size:" + scenario.size());
//         if(scenario.size()>40000){
//             int CompressedNum = 40000;
//             // if(scenario.size()>20000){
//             //     CompressedNum = (int) (scenario.size() * 0.5);
//             // }
//             List<Double> ProbabilityList = new ArrayList<Double>();
//             for (Situation situation : scenario) {
//                 ProbabilityList.add(situation.SituationProbability);
//             }
//             Collections.sort(ProbabilityList, Collections.reverseOrder());
//             double CompressedProbability = ProbabilityList.get(CompressedNum);
//             // 遍历并移除概率小于 0.1 的元素
//             Iterator<Situation> iterator = scenario.iterator();
//
//             while (iterator.hasNext()) {
//                 Situation situation = iterator.next();
//                 if (situation.SituationProbability < CompressedProbability) { // 假设 getProbability() 方法获取概率
//                     iterator.remove(); // 使用迭代器安全地移除元素
//                 }
//             }
//             Runtime.getRuntime().gc();// 回收预测分析的内存，注意该条语句十分重要
//             System.out.println("Compressed Size:" + scenario.size());
//
//
//         }
//         // if (scenarioTime >= 6 * CYCLE) {
//         //     // 使用 Iterator 安全删除符合条件的元素
//         //     System.out.println("Before Finish:" + scenario.iterator().next().MessageProbability.toString());
//         // }
//         // if(scenario.size()>50){
//         //     for (Situation situation : scenario) {
//         //         System.out.println("MessageProbability:" + situation.MessageProbability.toString());
//         //         System.out.println("MessageProbability Key:" + generateMessageKey(situation.MessageProbability));
//         //         System.out.println("NetDevsRecvQueue:" + situation.NetDevsRecvQueue.toString());
//         //         System.out.println("NetDevsRecvQueue Key:" + generateQueueKey(situation.NetDevsRecvQueue));
//         //         System.out.println("CQFQueue:" + situation.CQFQueue.toString());
//         //         System.out.println("CQFQueue Key:" + generateCQFQueueKey(situation.CQFQueue));
//         //     }
//         //     System.out.println("End");
//         // }
//     }
//
//     // 为每个Situation对象生成唯一的Key（用于识别相同的对象）
//     private static int generateKey(Situation situation) {
//         StringBuilder keyBuilder = new StringBuilder();
//         // 为了识别相同的MessageProbability
//         keyBuilder.append(generateMessageKey(situation.MessageProbability));
//
//         // 为了识别相同的NetDevsRecvQueue
//         keyBuilder.append(generateQueueKey(situation.NetDevsRecvQueue));
//
//
//         // 为了识别相同的CQFQueue
//         keyBuilder.append(generateCQFQueueKey(situation.CQFQueue));
//         if(ENABLE_PREDICTION_MESSAGESHOW){
//             System.out.println("MessageProbability:" + situation.MessageProbability.toString());
//             System.out.println("MessageProbability Key:" + generateMessageKey(situation.MessageProbability));
//             System.out.println("NetDevsRecvQueue:" + situation.NetDevsRecvQueue.toString());
//             System.out.println("NetDevsRecvQueue Key:" + generateQueueKey(situation.NetDevsRecvQueue));
//             System.out.println("CQFQueue:" + situation.CQFQueue.toString());
//             System.out.println("CQFQueue Key:" + generateCQFQueueKey(situation.CQFQueue));
//         }
//         return keyBuilder.toString().hashCode();
//         // int hashCode = 0;
//         // hashCode += situation.MessageProbability.hashCode();
//         // System.out.println("MessageProbability:" + situation.MessageProbability.toString());
//         // System.out.println("MessageProbability Key:" + situation.MessageProbability.hashCode());
//         // hashCode += situation.NetDevsRecvQueue.hashCode();
//         // System.out.println("NetDevsRecvQueue:" + situation.NetDevsRecvQueue.toString());
//         // System.out.println("NetDevsRecvQueue Key:" + situation.NetDevsRecvQueue.hashCode());
//         // hashCode += situation.CQFQueue.hashCode();
//         // System.out.println("CQFQueue:" + situation.CQFQueue.toString());
//         // System.out.println("CQFQueue Key:" + situation.CQFQueue.hashCode());
//         // return hashCode;
//     }
//
//     // 生成MessageProbability的Key
//     private static int generateMessageKey(PriorityQueue<Situation.SendingMessage> MessageProbability) {
//         StringBuilder keyBuilder = new StringBuilder();
//
//         // 生成MessageProbability中的每个键值对的标识符
//         for (Situation.SendingMessage sendingMessage : MessageProbability) {
//             keyBuilder.append(sendingMessage.toString());
//         }
//
//         return keyBuilder.toString().hashCode();
//     }
//
//     // 生成队列的Key
//     private static int generateQueueKey(Map<Integer, ? extends Queue<RelayingMessage>> queueMap) {
//         StringBuilder keyBuilder = new StringBuilder();
//         // 这个遍历的键是有序的
//         for (Map.Entry<Integer, ? extends Queue<RelayingMessage>> entry : queueMap.entrySet()) {
//             // 使用每个队列的Hash值来生成唯一标识
//             keyBuilder.append(entry.getKey())
//                     .append(entry.getValue().hashCode());
//             // System.out.println("Key:" + entry.getKey());
//             // System.out.println("Value:" + entry.getValue() + "Hash:" + entry.getValue().hashCode());
//         }
//         // System.out.println("Queue:" + keyBuilder.toString());
//         return keyBuilder.toString().hashCode();
//     }
//     // 为CQFQueue生成唯一的Key
//     private static int generateCQFQueueKey(Map<Integer, Situation.BipartiteQueue> CQFQueue) {
//         StringBuilder keyBuilder = new StringBuilder();
//         // 这个遍历的键是有序的
//         for (Map.Entry<Integer, Situation.BipartiteQueue> entry : CQFQueue.entrySet()) {
//             keyBuilder.append(entry.getKey())
//                     .append(generateQueueContentKey(entry.getValue().OddQueue)) // 合并OddQueue
//                     .append(generateQueueContentKey(entry.getValue().EvenQueue)); // 合并EvenQueue
//             // System.out.println("Key:" + entry.getKey());
//         }
//
//         return keyBuilder.toString().hashCode();
//     }
//
//     // 生成队列内容的Key（确保队列顺序一致）
//     private static String generateQueueContentKey(Queue<RelayingMessage> queue) {
//         StringBuilder queueContentKey = new StringBuilder();
//
//         // 遍历队列元素，生成一个字符串标识队列的内容
//         for (RelayingMessage message : queue) {
//             queueContentKey.append(message.toString());  // 使用消息的toString()来确保元素的唯一性
//         }
//
//         return queueContentKey.toString();
//     }
//
//
// }
