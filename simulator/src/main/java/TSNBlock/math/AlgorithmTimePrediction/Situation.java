// package TSNBlock.math.AlgorithmTimePrediction;
//
// import TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingWithQueue.Request;
// import TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingWithQueue.ScheduledRequest;
//
// import TSNBlock.node.node.End;
// import TSNBlock.node.routing.AbstractRoutingTable;
// import TSNBlock.node.structure.Block;
//
// import java.util.*;
//
// import static TSNBlock.math.AlgorithmTimePrediction.QueueingLengthPrediction.OLDMESSAGESCHEDULED;
// import static TSNBlock.node.node.ElectEnd.BlockConsensus;
// import static TSNBlock.node.node.Node.NODE_MAP;
// import static TSNBlock.node.routing.AbstractRoutingTable.*;
// import static TSNBlock.node.routing.AbstractRoutingTable.getDistance;
// import static TSNBlock.settings.SimulationConfiguration.*;
// import static TSNBlock.settings.SimulationConfiguration.NUM_OF_NODES;
// import static TSNBlock.simulator.Main.*;
//
// public class Situation {
//     // TODO 因为合并所以临时取消final
//     public double SituationProbability;
//     // public final double SituationProbability;
//
//     // public final int Time;
//     public boolean consensusFlag = false;// 标识是否完成共识
//     // 初始化情况函数会重置静态变量
//     public static double AbandonSituationProbability = 0.0;
//     public static TreeMap<Integer, Double> ConsensusTimeDistribution = new TreeMap<>();
//
//     // 消息对应消息抵达的时间
//     public final PriorityQueue<SendingMessage> MessageProbability = new PriorityQueue<>();
//     // public final Map<RelayingMessage, Transmission> MessageProbability = new HashMap<RelayingMessage, Transmission>();
//
//     public final Map<Integer, Queue<RelayingMessage>> NetDevsRecvQueue;// 接收队列 输入队列 inputQueue
//     public final Map<Integer, BipartiteQueue> CQFQueue;// CQF整流队列
//     public final Map<Integer, Map<Integer, List<RelayingMessage>>> ArrivedMessages = new HashMap<Integer, Map<Integer, List<RelayingMessage>>>();
//     public static class SendingMessage implements Comparable<SendingMessage>{
//         public int time; // 传输时延
//         public RelayingMessage relayingMessage; // 上一个发送节点，可以是终端
//         public Transmission trans; // 上一个发送节点，可以是终端
//
//         public SendingMessage(Transmission trans, RelayingMessage relayingMessage) {
//             this.trans = trans;
//             this.relayingMessage = relayingMessage;
//             this.time = trans.time;
//         }
//
//         @Override
//         public int compareTo(SendingMessage o) {
//             return Integer.compare(this.time, o.time);
//         }
//         @Override
//         public String toString() {
//             return "{" +
//                     this.relayingMessage.from.getNodeID() +
//                     "to" + this.relayingMessage.to.getNodeID()+
//                     ":" + this.relayingMessage.phase +
//                     "@" + this.time +
//                     '}';
//         }
//     }
//     // 遍历前，手动排序 MessageProbability
//     public void sortMessages() {
//         // 将PriorityQueue转换为List，并手动排序
//         List<SendingMessage> sortedList = new ArrayList<>(MessageProbability);
//         Collections.sort(sortedList);  // 根据SendingMessage中的compareTo方法排序
//         // 如果需要，可以将排序后的结果放回PriorityQueue中
//         MessageProbability.clear();
//         MessageProbability.addAll(sortedList);  // 将排序后的列表重新加入PriorityQueue
//
//         // System.out.println("MessageProbability: " + MessageProbability.toString());
//
//
//     }
//     public static class Transmission {
//         public int time; // 传输时延
//         public int lastId; // 上一个发送节点，可以是终端
//         public Transmission(int time, int lastId) {
//             this.time = time;
//             this.lastId = lastId;
//         }
//         public String toString() {
//             return "{at"+ this.time +
//                     ":" + this.lastId +
//                     '}';
//         }
//     }
//
//     // 奇偶队列  二分队列叫法不是很准
//     public static class BipartiteQueue {
//         public Queue<RelayingMessage> OddQueue; // 奇队列
//         public Queue<RelayingMessage> EvenQueue; // 偶队列
//         public BipartiteQueue(Queue<RelayingMessage>  OddQueue, Queue<RelayingMessage>  EvenQueue) {
//             this.OddQueue = OddQueue;
//             this.EvenQueue = EvenQueue;
//         }
//         // 判断奇偶队列是否都为空
//         public boolean isEmpty() {
//             return (OddQueue.isEmpty() && EvenQueue.isEmpty());
//         }
//         @Override
//         public String toString() {
//             // 使用StringBuilder构建输出字符串，避免字符串拼接的性能问题
//             StringBuilder sb = new StringBuilder();
//
//             sb.append("BipartiteQueue {")
//                     .append("\nOddQueue: ").append(queueToString(OddQueue))
//                     .append("\nEvenQueue: ").append(queueToString(EvenQueue))
//                     .append("\n}");
//
//             return sb.toString();
//         }
//
//         // 辅助方法：将Queue中的元素转为字符串格式
//         private String queueToString(Queue<RelayingMessage> queue) {
//             if (queue == null || queue.isEmpty()) {
//                 return "empty";
//             }
//
//             StringBuilder sb = new StringBuilder();
//             sb.append("[");
//
//             for (RelayingMessage message : queue) {
//                 sb.append(message.toString()).append(", ");
//             }
//
//             // 删除最后一个多余的逗号和空格
//             sb.delete(sb.length() - 2, sb.length());
//
//             sb.append("]");
//             return sb.toString();
//         }
//     }
//
//
//
//     public static class RelayingMessage extends Request { //RelayingMessage
//         // public int lastNodeId;
//         public RelayingMessage(End from, End to, int phase, int dataSize, int startTime, Integer completeTime, int delay, ScheduledRequest scheduledRequest) {
//             super(from, to, phase, dataSize, startTime, completeTime, delay, scheduledRequest);
//             // this.lastNodeId = lastNodeId;
//         }
//         @Override
//         public boolean equals(Object o) {
//             // 如果是同一个对象，直接返回 true
//             if (this == o) return true;
//             // 如果是不同类型的对象，返回 false
//             if (o == null || getClass() != o.getClass()) return false;
//             RelayingMessage that = (RelayingMessage) o;
//             // 比较字段
//             return from.getNodeID() == that.from.getNodeID() && to.getNodeID() == that.to.getNodeID() && phase == that.phase;
//         }
//
//         @Override
//         public int hashCode() {
//             // 使用字段的哈希码组合生成哈希值
//             return Objects.hash(from.getNodeID(), to.getNodeID(), phase);
//         }
//         @Override
//         public String toString() {
//             return "{" +
//                     this.from.getNodeID() +
//                     "to" + this.to.getNodeID()+
//                     ":" + this.phase +
//                     '}';
//         }
//     }
//     // 初始化情况函数会重置静态变量
//     public Situation(PriorityQueue<SendingMessage> MessageProbability, Double SituationProbability, Set<Integer> NetDevSet) {
//         AbandonSituationProbability = 0.0;
//         ConsensusTimeDistribution = new TreeMap<>();
//         this.SituationProbability = SituationProbability;
//         this.MessageProbability.addAll(MessageProbability);
//         this.NetDevsRecvQueue = new HashMap<Integer, Queue<RelayingMessage>>();
//         this.CQFQueue = new HashMap<Integer, BipartiteQueue>();
//         // this.Time = 0;
//         // this.TimeOdd = true;
//         int L = 1;
//         // 使用增强的 for 循环遍历 Set
//         for (int NetDevID : NetDevSet) {
//             this.NetDevsRecvQueue.put(NetDevID, new LinkedList<RelayingMessage>());
//             Queue<RelayingMessage> ODDqueue = new LinkedList<RelayingMessage>();
//             Queue<RelayingMessage> EVENqueue = new LinkedList<RelayingMessage>();
//             BipartiteQueue bipartiteQueue = new BipartiteQueue(ODDqueue, EVENqueue);
//             this.CQFQueue.put(NetDevID, bipartiteQueue);
//         }
//         for(int j = 1; j <= NUM_OF_NODES; j++) {
//             Map<Integer, List<RelayingMessage>> Phase_Message = new HashMap<Integer, List<RelayingMessage>>();
//             for (int i = 1; i <= 3; i++) {
//                 Phase_Message.put(i, new ArrayList<>());
//             }
//             this.ArrivedMessages.put(j, Phase_Message);
//         }
//         this.ArrivedMessages.get(L).put(4,new ArrayList<>());// 特殊用法，记录多少个节点完成了共识
//     }
//     // 下一时间的情况
//     public Situation(PriorityQueue<SendingMessage> MessageProbability, Double SituationProbability, Map<Integer, Queue<RelayingMessage>> NetDevsRecvQueue, Map<Integer, Map<Integer, List<RelayingMessage>>> ArrivedMessages, Map<Integer, BipartiteQueue> CQFQueue, boolean consensusFlag) {
//         this.SituationProbability = SituationProbability;
//         // this.TimeOdd = TimeOdd;
//
//         // 浅拷贝
//         this.MessageProbability.addAll(MessageProbability);
//         this.NetDevsRecvQueue = NetDevsRecvQueue;
//         this.CQFQueue = CQFQueue;
//
//         // this.Time = time + SlotDuration;
//         this.ArrivedMessages.putAll(ArrivedMessages);
//         this.consensusFlag = consensusFlag;
//     }
//     // 情况分裂
//     public Situation CloneIntoNewSituation(double probability, Map<Integer, Queue<RelayingMessage>> NetDevsQueueAfterDeQueue, Queue<RelayingMessage> DeQueueMessageQueue, int NetDevId, Map<Integer, BipartiteQueue> CQFQueue) {
//         if(this.SituationProbability * probability < (ConfidenceLevel)) {
//             AbandonSituationProbability +=this.SituationProbability * probability;
//             return null;// 低于置信水平 忽略
//         }else {
//             // 根据条件分裂出情况
//             Map<Integer, Map<Integer, List<RelayingMessage>>> NewArrivedMessages = new HashMap<Integer, Map<Integer, List<RelayingMessage>>>();
//             int L = 1;
//             for(int j = 1; j <= NUM_OF_NODES; j++) {
//                 Map<Integer, List<RelayingMessage>> Phase_Message = new HashMap<Integer, List<RelayingMessage>>();
//                 for (int i = 1; i <= 3; i++) {
//                     Phase_Message.put(i, new ArrayList<>());
//                     Phase_Message.get(i).addAll(this.ArrivedMessages.get(j).get(i));
//
//                 }
//                 NewArrivedMessages.put(j, Phase_Message);
//             }
//             NewArrivedMessages.get(L).put(4,new ArrayList<>());
//             NewArrivedMessages.get(L).get(4).addAll(this.ArrivedMessages.get(L).get(4));
//
//             Situation NewSituation = new Situation(this.MessageProbability , this.SituationProbability * probability, NetDevsQueueAfterDeQueue, NewArrivedMessages, CQFQueue, this.consensusFlag);
//             // 计算该情况下消息抵达时间
//             // for (RelayingMessage Message : DeQueueMessageQueue) {
//             //     NewSituation.MessageProbability.put(Message, new Transmission(this.Time  + SlotDuration +  getDistance(NODE_MAP.get(NetDevId),NODE_MAP.get(getIdOfNext(NetDevId, Message.to.getNodeID()))), NetDevId));
//             // }
//
//             return NewSituation;
//         }
//     }
//     // 记录消息抵达，抵达后可能进入下一阶段
//     public boolean ArrivedMessage(RelayingMessage Message) {
//         int L = 1;// leader节点的节点ID
//         this.ArrivedMessages.get(Message.to.getNodeID()).get(Message.phase).add(Message);
//         int SendShift = MAKEVOTEPROCESSDURATION;// 终端传输延迟
//         // pp抵达
//         if (Message.phase == 1) {
//             List<End> endList = new ArrayList<>(Message.to.getPeers());
//             Collections.sort(endList);
//             for (End neighbor : endList) {
//                 ScheduledRequest NewSCHEDULEDREQUEST = new ScheduledRequest((Message.to), neighbor, 2, -1);
//                 // 下一跳耗时
//                 int nextHopDelay = AbstractRoutingTable.getDistance(Message.to, NODE_MAP.get(getIdOfNext(Message.to.getNodeID(), neighbor.getNodeID())));
//                 int ScheduleTime = OLDMESSAGESCHEDULED.get(2).get(Message.to.getNodeID()).get(neighbor.getNodeID()).get(Message.to.getNodeID());
//                 if(ScheduleTime < Scenario.scenarioTime){//
//                     DEBUGGER_TEXT_FILE.println("Warn ReStarting at " + Scenario.scenarioTime + " Diff: " + (Scenario.scenarioTime - ScheduleTime));
//                     ScheduleTime = Scenario.scenarioTime;
//                 }
//                 int startTime =  ScheduleTime + SendShift;
//
//                 Transmission transmission = new Transmission(startTime+ nextHopDelay, Message.to.getNodeID());
//                 this.MessageProbability.add(new SendingMessage(transmission, new RelayingMessage((Message.to), neighbor, 2, DATA_SIZE_P, startTime, -1, AbstractRoutingTable.getDistance(Message.to, neighbor),
//                         NewSCHEDULEDREQUEST)));
//                 SendShift+=MAKEVOTEPROCESSDURATION;
//             }
//         }
//         // p抵达
//         else if (Message.phase == 2) {
//             if (Message.to.getNodeID() != L) {
//                 if (this.ArrivedMessages.get(Message.to.getNodeID()).get(Message.phase).size() == (((int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) * 2) - 1)) {// 2f - 1
//                     List<End> endList = new ArrayList<>(Message.to.getPeers());
//                     Collections.sort(endList);
//                     for (End neighbor : endList) {
//                         ScheduledRequest NewSCHEDULEDREQUEST = new ScheduledRequest((Message.to), neighbor, 3, -1);
//                         int ScheduleTime = OLDMESSAGESCHEDULED.get(3).get(Message.to.getNodeID()).get(neighbor.getNodeID()).get(Message.to.getNodeID());
//                         if(ScheduleTime < Scenario.scenarioTime){//
//                             DEBUGGER_TEXT_FILE.println("Warn ReStarting at " + Scenario.scenarioTime + " Diff: " + (Scenario.scenarioTime - ScheduleTime));
//                             ScheduleTime = Scenario.scenarioTime;
//                         }
//                         int startTime =  ScheduleTime + SendShift;
//                         // 下一跳耗时
//                         int nextHopDelay = AbstractRoutingTable.getDistance(Message.to, NODE_MAP.get(getIdOfNext(Message.to.getNodeID(), neighbor.getNodeID())));
//                         Transmission transmission = new Transmission(startTime + nextHopDelay, Message.to.getNodeID());
//                         this.MessageProbability.add(new SendingMessage(transmission, new RelayingMessage((Message.to), neighbor, 3, DATA_SIZE_C, startTime, -1, AbstractRoutingTable.getDistance(Message.to, neighbor),
//                                 NewSCHEDULEDREQUEST)));
//                         SendShift+=MAKEVOTEPROCESSDURATION;
//                     }
//                 }
//             } else {
//                 if (this.ArrivedMessages.get(Message.to.getNodeID()).get(Message.phase).size() == ((int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) * 2)) {// 2f
//                     List<End> endList = new ArrayList<>(Message.to.getPeers());
//                     Collections.sort(endList);
//                     for (End neighbor : endList) {
//                         ScheduledRequest NewSCHEDULEDREQUEST = new ScheduledRequest((Message.to), neighbor, 3, -1);
//                         int ScheduleTime = OLDMESSAGESCHEDULED.get(3).get(Message.to.getNodeID()).get(neighbor.getNodeID()).get(Message.to.getNodeID());
//                         if(ScheduleTime < Scenario.scenarioTime){//
//                             DEBUGGER_TEXT_FILE.println("Warn ReStarting at " + Scenario.scenarioTime + " Diff: " + (Scenario.scenarioTime - ScheduleTime));
//                             ScheduleTime = Scenario.scenarioTime;
//                         }
//                         int startTime =  ScheduleTime + SendShift;
//                         // 下一跳耗时
//                         int nextHopDelay = AbstractRoutingTable.getDistance(Message.to, NODE_MAP.get(getIdOfNext(Message.to.getNodeID(), neighbor.getNodeID())));
//                         Transmission transmission = new Transmission(startTime + nextHopDelay, Message.to.getNodeID());
//                         this.MessageProbability.add(new SendingMessage(transmission, new RelayingMessage((Message.to), neighbor, 3, DATA_SIZE_C, startTime, -1, AbstractRoutingTable.getDistance(Message.to, neighbor),
//                                 NewSCHEDULEDREQUEST)));
//                         SendShift+=MAKEVOTEPROCESSDURATION;
//                     }
//                 }
//             }
//         }
//         // c抵达
//         else if (Message.phase == 3 && this.ArrivedMessages.get(Message.to.getNodeID()).get(Message.phase).size() == ((int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) * 2)) {//2f
//             this.ArrivedMessages.get(L).get(4).add(Message);// 特别用法
//
//             if (this.ArrivedMessages.get(L).get(4).size() == ((int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) + 1)) {// f + 1
//                 int PreTime = Scenario.scenarioTime;
//                 // int PreTime = this.Time + SlotDuration;
//                 this.consensusFlag = true;
//                 System.out.println("consensus Time Predicted:" + (PreTime + SlotDuration));
//                 synchronized(Scenario.class) {
//                     if (!ConsensusTimeDistribution.containsKey(PreTime + SlotDuration)) {
//                         BLOCK_CONSENSUS_TEXT_FILE.println("ArrivedMessages" + this.ArrivedMessages.toString());
//                         BLOCK_CONSENSUS_TEXT_FILE.flush();
//                     }
//                     if (ConsensusTimeDistribution.containsKey(PreTime + SlotDuration)) {
//                         ConsensusTimeDistribution.put(PreTime + SlotDuration, ConsensusTimeDistribution.get(PreTime + SlotDuration) + this.SituationProbability);
//                     } else {
//                         ConsensusTimeDistribution.put(PreTime + SlotDuration, this.SituationProbability);
//                     }
//                 }
//             }
//             // System.out.println("L4 Size:" + this.ArrivedMessages.get(L).get(4).size());
//             if (this.ArrivedMessages.get(L).get(4).size() == NUM_OF_NODES) {// n
//                 // System.out.println("True:L4 Size:" + this.ArrivedMessages.get(L).get(4).size());
//                 return true;
//             }
//         }
//         return false;
//     }
//     public static void printConsensusTimeDistribution(){
//         ConsensusTimeDistribution.forEach((key, value) ->
//                 System.out.printf("x = %d, P(x) = %.5f\n", key, value));
//     }
//     // CD Cross Loss
//     public static double LossConsensusTimeDistribution(){
//         double LossConsensus = 0.0;
//         for (Map.Entry<Integer, Double> entry : ConsensusTimeDistribution.entrySet()) {
//             int PreTime = entry.getKey();// 预测共识时间
//             double Pro = entry.getValue();// 概率分布
//             BLOCK_CONSENSUS_TEXT_FILE.printf("x = %d, P(x) = %.5f%n", PreTime, Pro);
//             BLOCK_CONSENSUS_TEXT_FILE.flush();
//             for (Map.Entry<Block, Long> BlockEntry : BlockConsensus.entrySet()) {
//                 long SimulationConsens = BlockEntry.getValue();// 仿真的共识时间
//                 // System.out.printf("SimulationConsens:" + SimulationConsens);
//                 LossConsensus += DifferenceSquare(PreTime, SimulationConsens) * Pro;
//             }
//         }
//         return Math.sqrt(LossConsensus);
//     }
//     // ConsensusTime* Average
//     public static double calculateConsensusTimeAverage() {
//         long totalConsensusTime = BlockConsensus.values().stream().mapToLong(Long::longValue).sum();
//         // 计算平均值
//         return (double) totalConsensusTime / BlockConsensus.values().size();
//     }
//     // ConsensusTime* Max
//     public static int calculateConsensusTimeMax() {
//         return (int) BlockConsensus.values().stream().mapToLong(Long::longValue).max().orElse(0);
//     }
//
//
//     public static int GetCDFromConsensusTimeDistribution(){
//         int CD = 0;
//         double sumPro = 0.0;
//         for (Map.Entry<Integer, Double> entry : ConsensusTimeDistribution.entrySet()) {
//             int PreTime = entry.getKey();
//             double Pro = entry.getValue();
//             if(PreTime > CD){
//                 CD = PreTime;
//             }
//             sumPro += Pro;
//             if(sumPro > CONFIDENCE_CD){
//                 break;
//             }
//         }
//         return (int) (CD*CD_FACTOR);
//     }
//
// }
//
