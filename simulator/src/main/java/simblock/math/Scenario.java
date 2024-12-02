package simblock.math;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static simblock.math.PoissonProbability.poissonProbability;
import static simblock.math.QueueingLengthPrediction.QUEUEMESSAGESCHEDULED;
import static simblock.math.Situation.RelayingMessage;

import static simblock.node.node.Node.NODE_MAP;
import static simblock.node.routing.AbstractRoutingTable.getDistance;
import static simblock.node.routing.AbstractRoutingTable.getIdOfNext;
import static simblock.settings.SimulationConfiguration.*;

public class Scenario {
    public static int scenarioTime = 0;

    public static final Map<Integer, Set<Situation>> scenario = new HashMap<Integer, Set<Situation>>();

    public Scenario(Situation startSituation) {
        scenario.put(0, new HashSet<>());
        scenario.get(0).add(startSituation);
    }
    // 计算当前情况覆盖总事件率
    public static double SumSituation() {
        double sumProbability = 0.0;

        // 遍历 Map 中的每个键值对
        for (Map.Entry<Integer, Set<Situation>> entry : scenario.entrySet()) {
            Integer key = entry.getKey();           // 获取键
            Set<Situation> situations = entry.getValue();  // 获取值，即 Set<Situation>

            // 遍历 Set<Situation> 中的每个 Situation
            for (Situation situation : situations) {
                sumProbability += situation.SituationProbability;  // 累加 Situation 的概率
            }
        }
        return sumProbability;
    }


    // 计算下一个时刻的情况
    // 先入队，再出队。但是由于队长记录，不会计算刚入队请求的服务过程。
    public static Set<Situation> NetSlotSituation(Situation situation, Set<Situation>  FinishSituations){
        // 网络设备的队长 先寄存
        // NetDevId - QueueLength
        Map<Integer, Integer> NetDevQueueLength = new HashMap<Integer, Integer>();
        for (Integer NetDev : situation.NetDevsQueue.keySet()) {
            NetDevQueueLength.put(NetDev, situation.NetDevsQueue.get(NetDev).size());
        }

        // 入队
        ////
        EnQueue(situation, FinishSituations);
        if((situation.Time/CYCLE%2 == 0)==situation.TimeOdd){
            situation.TimeOdd = !situation.TimeOdd;
            // System.out.println("Time: "+situation.Time);
            for (int NetDevID : situation.CQFQueue.keySet()) {
                int outputQueue = 0;
                for (RelayingMessage Message : situation.CQFQueue.get(NetDevID)) {
                    situation.MessageProbability.put(Message, new Situation.Transmission(((situation.Time  + SlotDuration) - ((situation.Time  + SlotDuration)%CYCLE)) + outputQueue +  getDistance(NODE_MAP.get(NetDevID),NODE_MAP.get(getIdOfNext(NetDevID, Message.to.getNodeID()))), NetDevID));
                    outputQueue++;
                }
                situation.CQFQueue.get(NetDevID).clear();
            }
        }
        // 出队
        Set<Situation> situationsAfterServe = DeQueue(situation, NetDevQueueLength);
        if (!situationsAfterServe.isEmpty()){
            if (situationsAfterServe.iterator().next().consensusFlag) {
                // 使用 Iterator 安全删除符合条件的元素
                Iterator<Situation> iterator = situationsAfterServe.iterator();
                while (iterator.hasNext()) {
                    Situation situationAfterServe = iterator.next();
                    if (situationAfterServe.MessageProbability.isEmpty() && situationAfterServe.ArrivedMessages.get(L).get(4).size() == NUM_OF_NODES) {
                        iterator.remove();  // 使用 Iterator 的 remove 方法来删除元素
                    }
                }
            }
        }
        return situationsAfterServe;
    }

    private static Set<Situation> DeQueue(Situation OriginSituation, Map<Integer, Integer> NetDevQueueLength) {
        Set<Situation> NewSituations = new HashSet<Situation>();
        NewSituations.add(OriginSituation);// 按照每个交换机依次分裂
        scenario.get(scenarioTime).remove(OriginSituation);
        // 生成所有队列状态
        int OriginTime = OriginSituation.Time;
        for (Integer NetDevId : NetDevQueueLength.keySet()) {
            // 复制以保护一下
            Set<Situation> TempSituations = new HashSet<Situation>(NewSituations);
            // 每个交换机服务情况开分裂情况，分裂后旧情况就作废了
            NewSituations.clear();// 分裂后等待新情况
            // 计算在这个交换机会分裂多少情况
            for (Situation situation : TempSituations) {
                // 加速读写
                //// 没做克隆保护
                Map<Integer, Queue<RelayingMessage>> NetDevsQueue = situation.NetDevsQueue;
                Map<Integer, Queue<RelayingMessage>> CQFQueue = situation.CQFQueue;
                // Set<Situation> ReturnSituations = new HashSet<Situation>();
                // ReturnSituations.addAll(findDeQueueStates(NetDevQueueLength, NetDevsQueue, NetDevId, situation, OriginTime));
                // if (!ReturnSituations.isEmpty()) {
                //     NewSituations.addAll(ReturnSituations);
                // }
                NewSituations.addAll(findDeQueueStates(NetDevQueueLength, NetDevsQueue, NetDevId, situation, OriginTime, CQFQueue));// 新情况可能会再分裂
            }
            // 直到所有情况都分裂完成
        }
        //
        return NewSituations;
    }

    public static Set<Situation> findDeQueueStates(Map<Integer, Integer> NetDevQueueLength, Map<Integer, Queue<RelayingMessage>> NetDevsQueue, int NetDevId ,Situation situation, int OriginTime,Map<Integer, Queue<RelayingMessage>> CQFQueue) {
        Set<Situation> NewSituations = new HashSet<Situation>();
        int currentQueueLength = NetDevQueueLength.get(NetDevId);
        for (int k = 0; k <= currentQueueLength; k++) {
            // 恰好完成k个服务的概率
            double SituationProbability = poissonProbability(Lambda,k,SlotDuration);
            if(k == currentQueueLength){
                //// 完成所有的服务的概率是1减去其他情况
                double ClearQueueProbability = 1.0;
                for (int a = 0; a < currentQueueLength; a++) {
                    double aPoissonProbability = poissonProbability(Lambda,a,SlotDuration);
                    if(aPoissonProbability>0 && aPoissonProbability<= 1.0){
                        ClearQueueProbability -= poissonProbability(Lambda,a,SlotDuration);
                    }
                }
                SituationProbability = ClearQueueProbability;
            }
            // 生成出队后情况，完成分裂
            if(SituationProbability < ConfidenceLevel || SituationProbability > 1){
                continue;
            }
            // 申请出队后队列的内存
            Map<Integer, Queue<RelayingMessage>> newNetDevsQueue = new HashMap<Integer, Queue<RelayingMessage>>();
            Map<Integer, Queue<RelayingMessage>> newCQFQueue = new HashMap<Integer, Queue<RelayingMessage>>();

            for (Map.Entry<Integer, Queue<RelayingMessage>> entry : NetDevsQueue.entrySet()) {
                Integer key = entry.getKey();
                Queue<RelayingMessage> originalQueue = entry.getValue();

                // 深拷贝队列中的每个元素
                Queue<RelayingMessage> copiedQueue = new LinkedList<>(originalQueue);

                newNetDevsQueue.put(key, copiedQueue);
            }
            for (Map.Entry<Integer, Queue<RelayingMessage>> entry : CQFQueue.entrySet()) {
                Integer key = entry.getKey();
                Queue<RelayingMessage> originalQueue = entry.getValue();

                // 深拷贝队列中的每个元素
                Queue<RelayingMessage> copiedQueue = new LinkedList<>(originalQueue);

                newCQFQueue.put(key, copiedQueue);
            }
            //// 出队的消息队列
            Queue<RelayingMessage> DeQueueMessageQueue = new LinkedList<RelayingMessage>();
            for (int i = 0; i <= k; i++) {
                if(i != 0){
                    // System.out.println("Size" + newNetDevsQueue.get(NetDevId).size());
                    RelayingMessage Message = newNetDevsQueue.get(NetDevId).remove();
                    newCQFQueue.get(NetDevId).add(Message);
                    double endQueueTime = QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime;
                    if(endQueueTime < 1.0){
                        endQueueTime = endQueueTime + situation.SituationProbability;// 不断积累达到概率，直到超过阈值
                        if(endQueueTime > (1.0 - QueuingConfidenceLevel)){
                            QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime = situation.Time + SlotDuration;
                        }
                        else{
                            QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime = endQueueTime;
                        }
                        // if((situation.Time - QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).StartQueueTime > 100)){
                        //     // TODO 丢弃情况太多
                        //     if(endQueueTime>0.5){
                        //         System.out.println(endQueueTime);
                        //     }
                        // }
                        // 超时还确定不了什么时候能按照概率发完，千万不要出现这种情况，如果出现就减少QueuingConfidenceLevel，不能高于0.5
                        // 此外还可以
                        // 1000数值太大
                        if(QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).StartQueueTime > 1){
                            if((situation.Time - QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).StartQueueTime > 300)){
                                if(QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).StartQueueTime!=0){
                                    QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).EndQueueTime = situation.Time + SlotDuration;
                                    System.out.println("Error QueuingConfidenceLevel is too small");
                                }
                                // System.out.println(QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(NetDevId).StartQueueTime);
                            }
                        }
                    }
                }
            }
            // for (int i = 0; i <= k; i++) {
            //     if(i != 0){
            //         // System.out.println("Size" + newNetDevsQueue.get(NetDevId).size());
            //         DeQueueMessageQueue.add(newNetDevsQueue.get(NetDevId).remove());
            //     }
            // }

            Situation newSituation = situation.CloneIntoNewSituation(SituationProbability, newNetDevsQueue, DeQueueMessageQueue, NetDevId ,OriginTime, newCQFQueue);
            // 如果不为空加入情况中
            if(newSituation != null){
                // TODO 为什么不是NewSituations.add(newSituation)?是不是担心null返回
                NewSituations.add(situation.CloneIntoNewSituation(SituationProbability, newNetDevsQueue, DeQueueMessageQueue, NetDevId ,OriginTime, newCQFQueue));
            }
        }
        return NewSituations;
    }
    // 完成完整共识返回真值，即加上达成共识值后之后的通讯
    private static boolean EnQueue(Situation situation, Set<Situation>  FinishSituation) {
        Set<RelayingMessage> Messages = new HashSet<RelayingMessage>(situation.MessageProbability.keySet());
        for(RelayingMessage Message : Messages){
            if(situation.MessageProbability.get(Message).time <= situation.Time + SlotDuration){// 消息抵达 开始结算
                // 接收到信息的节点
                int IdOfNext = getIdOfNext(situation.MessageProbability.get(Message).lastId, Message.to.getNodeID());
                // System.out.println("IdOfNext:" + IdOfNext);
                // System.out.println("Message.to.getNodeID():" + Message.to.getNodeID());
                // if(Message.to.getNodeID() == 11){
                //     System.out.println("Message.to.getNodeID():" + Message.to.getNodeID());
                // }
                // 消息抵达后如果完成共识则返回真
                if(Message.to.getNodeID() == IdOfNext){// 抵达终点
                    if(situation.ArrivedMessage(Message)){// 完成共识
                        FinishSituation.add(situation);
                        situation.MessageProbability.remove(Message);
                        return true;
                    }
                    else {
                        situation.MessageProbability.remove(Message);
                    }
                }
                // 进入队列
                else{
                    // 冒险语句 大于置信写入入队值，小于置信则写入出队值
                    double startQueueTime = QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(IdOfNext).StartQueueTime;
                    if(startQueueTime < 1.0){
                        startQueueTime = startQueueTime + situation.SituationProbability;
                        if(startQueueTime > QueuingConfidenceLevel){
                            QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(IdOfNext).StartQueueTime = situation.Time + SlotDuration;
                        }
                        else{
                            QUEUEMESSAGESCHEDULED.get(Message.phase).get(Message.from.getNodeID()).get(Message.to.getNodeID()).get(IdOfNext).StartQueueTime = startQueueTime;
                        }
                    }
                    // System.out.println("Queue:" + situation.NetDevsQueue.get(IdOfNext).size());
                    situation.NetDevsQueue.get(IdOfNext).add(Message);
                    situation.MessageProbability.remove(Message);
                }
            }
        }
        return false;
    }
    // 根据 MessageProbability、NetDevsQueue 和 ArrivedMessages 分组并合并 SituationProbability 已搁置
    // public static void mergeSituations() {
    //     Set<Situation> situations = Scenario.scenario;
    //     // 分组条件
    //     Function<Situation, String> groupingFunction = s -> {
    //         return s.MessageProbability.toString() + "|" +
    //                 s.NetDevsQueue.toString() + "|" +
    //                 s.ArrivedMessages.toString();
    //     };
    //
    //     // 测试分组函数
    //     String result = groupingFunction.apply(situations.iterator().next());
    //     // System.out.println("Function result: " + result);
    //
    //     // 按分组条件分组
    //     Map<String, List<Situation>> groupedSituations = situations.stream()
    //             .collect(Collectors.groupingBy(groupingFunction));
    //
    //     // 合并每组的 Situation
    //     Set<Situation> mergedSituations = new HashSet<>();
    //
    //     for (Map.Entry<String, List<Situation>> entry : groupedSituations.entrySet()) {
    //         String key = entry.getKey();
    //         List<Situation> group = entry.getValue();
    //
    //         // 初始化合并后的数据结构
    //         Map<RelayingMessage, Situation.Transmission> mergedMessageProbability = new HashMap<>();
    //         Map<Integer, Queue<RelayingMessage>> mergedNetDevsQueue = new HashMap<>();
    //         Map<Integer, Map<Integer, List<RelayingMessage>>> mergedArrivedMessages = new HashMap<>();
    //         double totalProbability = 0.0;
    //
    //         for (Situation situation : group) {
    //             // 累加 SituationProbability
    //             totalProbability += situation.SituationProbability;
    //
    //             // 合并 MessageProbability
    //             mergedMessageProbability.putAll(situation.MessageProbability);
    //
    //             // 合并 NetDevsQueue
    //             for (Map.Entry<Integer, Queue<RelayingMessage>> queueEntry : situation.NetDevsQueue.entrySet()) {
    //                 mergedNetDevsQueue.merge(queueEntry.getKey(),
    //                         new LinkedList<>(queueEntry.getValue()), // 深拷贝 Queue
    //                         (oldQueue, newQueue) -> {
    //                             oldQueue.addAll(newQueue);
    //                             return oldQueue;
    //                         });
    //             }
    //
    //             // 合并 ArrivedMessages
    //             for (Map.Entry<Integer, Map<Integer, List<RelayingMessage>>> arrivedEntry : situation.ArrivedMessages.entrySet()) {
    //                 mergedArrivedMessages.merge(arrivedEntry.getKey(),
    //                         new HashMap<>(arrivedEntry.getValue()), // 深拷贝 Map
    //                         (oldMap, newMap) -> {
    //                             for (Map.Entry<Integer, List<RelayingMessage>> innerEntry : newMap.entrySet()) {
    //                                 oldMap.merge(innerEntry.getKey(),
    //                                         new ArrayList<>(innerEntry.getValue()), // 深拷贝 Set
    //                                         (oldSet, newSet) -> {
    //                                             oldSet.addAll(newSet);
    //                                             return oldSet;
    //                                         });
    //                             }
    //                             return oldMap;
    //                         });
    //             }
    //         }
    //         // 创建合并后的 Situation 对象
    //         Situation mergedSituation = new Situation(group.iterator().next().Time, mergedMessageProbability, totalProbability, mergedNetDevsQueue, mergedArrivedMessages);
    //
    //         // 添加到结果列表中
    //         mergedSituations.add(mergedSituation);
    //     }
    //     Scenario.scenario.clear();
    //     Scenario.scenario.addAll(mergedSituations);
    // }


}
