// package TSNBlock.math.ScheduleAlgorithms;
//
// import TSNBlock.math.HeuristicAlgorithms.messageFlow;
// import TSNBlock.node.node.End;
// import TSNBlock.node.node.NetDev;
// import TSNBlock.node.routing.AbstractRoutingTable;
// import TSNBlock.node.routing.NetDevCoreTable;
//
// import java.io.*;
// import java.util.*;
//
// import static TSNBlock.math.HeuristicAlgorithms.solution.currentSolution_ForSchedule;
// import static TSNBlock.math.AlgorithmTimePrediction.QueueingLengthPrediction.QUEUEMESSAGESCHEDULED;
// import static TSNBlock.node.node.End.messageScheduled;
// import static TSNBlock.node.node.Node.NODE_MAP;
// import static TSNBlock.node.routing.AbstractRoutingTable.*;
// import static TSNBlock.settings.SimulationConfiguration.*;
// import static TSNBlock.simulator.Main.*;
// import static TSNBlock.simulator.Simulator.*;
//
// //https://blog.csdn.net/weixin_51326478/article/details/134130795 java常见的8种数据结构
// public class SMR3SchedulingWithQueue {
//     private static final int MaxDelay = INF;   //
//     private static final int PROCESSCYCLE = NETDEVPROCESSDURATION;
//     private static final int RESERVED_BANDWIDTH = BANDWIDTH;//125*1024*1024;
//     public static final int startTime = 0;// 起始时间戳
//     public static int PreDictTime = 0;
//     private static int MAXQUEUESHIFT = 0 ;
//     private static int RequestNum = 0 ;
//     private static int QUEUESHIFTLIMIT = 200;
//     public static boolean FirstFlag = true;
//
//     private static Map<Integer, Set<Integer>> EndTransmissionStatus = new HashMap<Integer, Set<Integer>>();// 终端网卡发送使用情况ID-timeFeet
//     private static Map<Integer, Map<Integer, Map<Integer, Integer>>> NetDevProcessCapacity = new HashMap<Integer, Map<Integer, Map<Integer, Integer>>>();// 网络设备队列长度的时间分布ID-Port-Cycle-Length
//     private static Map<Integer, Set<Integer>> NetDevProcessStatus = new HashMap<Integer, Set<Integer>>();// 网络设备处理器空闲情况ID-Cycles
//     private static final Map<Integer,Integer> VoteCountP = new HashMap<>();//
//     private static final Map<Integer,Integer> VoteCountC = new HashMap<>();//
//     private static final Map<Integer,List<Integer>> VoteC = new HashMap<>();//
//     private static final Map<Integer,List<Integer>> VoteP = new HashMap<>();//
//     private static final PriorityQueue<ScheduledRequest> ScheduledRequestQueue = new PriorityQueue<>();
//     private static final Set<Request> OverTimeRequests = new HashSet<>();// 记录time shift过长的节点
//
//     public static int InputQueueDelay = 500;// QUEUESHIFTLIMIT 2000 + QueLen 500
//     public static final int  OutputQueueDelay = 5;//
//     public static int BlockPreTime = 0;// 调度是预测的共识时间
//     public static class Request implements Comparable<Request> { //Request
//         public int dataSize;
//         public int startTime;
//         public int completeTime;
//         public int delay;
//         public End from;
//         public End to;
//         public int phase;
//         public int priority = INF;
//         public ScheduledRequest scheduledRequest;
//         public Request(End from, End to, int phase,int dataSize, int startTime, Integer completeTime, int delay, ScheduledRequest scheduledRequest) {
//             this.from = from;
//             this.to = to;
//             this.phase = phase;
//             this.dataSize = dataSize;
//             this.startTime = startTime;
//             this.completeTime = completeTime;
//             this.delay = delay;
//             this.scheduledRequest = scheduledRequest;
//         }
//         public Request(End from, End to, int phase,int dataSize, int startTime, Integer completeTime, int delay, ScheduledRequest scheduledRequest, int priority) {
//             this.from = from;
//             this.to = to;
//             this.phase = phase;
//             this.dataSize = dataSize;
//             this.startTime = startTime;
//             this.completeTime = completeTime;
//             this.delay = delay;
//             this.scheduledRequest = scheduledRequest;
//             this.priority = priority;
//         }
//         // 值作为接收者 值语义
//         public int GetRequestLength(){
//             return (int) (this.completeTime -this.startTime);
//         }
//
//         public String toString() {
//             return "Request{" +
//                     "dataSize=" + dataSize +
//                     ", startTime='" + startTime + '\''  +
//                     ", completeTime='" + completeTime + '\'' +
//                     '}';
//         }
//         /**
//          * Compares the two Block Height.
//          */
//         @Override
//         public int compareTo(Request o) {
//             if(this.priority == INF && o.priority == INF)return (this.startTime - o.startTime);
//             else return (this.priority - o.priority);
//         }
//     }
//
//     public static class ScheduledRequest implements Comparable<ScheduledRequest> { //Request
//         public End from;
//         public End to;
//         public int phase;
//         private int schduledTime;
//         public Map<Integer, Integer> NetDevScheduleCycle;// NetDev Cycle
//         public ScheduledRequest(End from, End to, int phase, Integer schduledTime) {
//             this.from = from;
//             this.to = to;
//             this.phase = phase;
//             this.schduledTime = schduledTime;
//             this.NetDevScheduleCycle = new HashMap<Integer, Integer>();
//         }
//         public String toString() {
//             return "Request{" +
//                     "from=" + from +
//                     ", to='" + to + '\''  +
//                     ", phase='" + phase + '\''  +
//                     ", schduledTime='" + schduledTime + '\'' +
//                     '}';
//         }
//         /**
//          * Compares the two Block Height.
//          */
//         @Override
//         public int compareTo(ScheduledRequest o) {
//             return this.schduledTime - o.schduledTime;
//         }
//     }
//     public static void initialMap(){
//         // 初始化Map
//         for(NetDev dev:SIMULATED_NET_DEVS){
//             if(QUEUENETDEVMODE == "PRIVATE"){
//                 Map<Integer, Map<Integer, Integer>> tempNetDevProcessCapacity = new TreeMap<>();
//                 for(int index = 0; index < ((NetDevCoreTable)dev.getRoutingTable()).nodeMacPortMap.keySet().size(); index++){
//                     tempNetDevProcessCapacity.put(index, new TreeMap<>());
//                 }
//                 NetDevProcessCapacity.put(dev.getNodeID(), tempNetDevProcessCapacity);
//                 NetDevProcessStatus.put(dev.getNodeID(), new HashSet<>());
//             }else if (QUEUENETDEVMODE == "SINGLE"){// 多口改为"0"
//                 Map<Integer, Map<Integer, Integer>> tempNetDevProcessCapacity = new TreeMap<>();
//                 tempNetDevProcessCapacity.put(0, new TreeMap<>());
//
//                 NetDevProcessCapacity.put(dev.getNodeID(), tempNetDevProcessCapacity);
//                 NetDevProcessStatus.put(dev.getNodeID(), new HashSet<>());
//             }
//         }
//         for(End end:SIMULATED_ENDS){
//             VoteCountP.put(end.getNodeID() ,0);
//             VoteCountC.put(end.getNodeID() ,0);
//             VoteP.put(end.getNodeID() ,new ArrayList<>());
//             VoteC.put(end.getNodeID() ,new ArrayList<>());
//         }
//     }
//     public static void clearMap(){
//         // 清空Map
//         NetDevProcessCapacity.clear();
//         NetDevProcessStatus.clear();
//         VoteCountP.clear();
//         VoteCountC.clear();
//         VoteP.clear();
//         VoteC.clear();
//         ScheduledRequestQueue.clear();
//         OverTimeRequests.clear();
//     }
//     public static void main(int MAXTIME, boolean scheduleFlag) {
//         clearMap();
//         initialMap();
//         RequestNum = 0;
//         MAXQUEUESHIFT = 0 ;
//         if(scheduleFlag){
//             InputQueueDelay = 100;//
//             // OutputQueueDelay = 0;//
//             // CYCLE = 1*TIMECONSTANT;// 10ms
//             // if(NUM_OF_NODES>=10){
//             //     QUEUESHIFTLIMIT = 1000;
//             //     InputQueueDelay = 0;//
//             //     OutputQueueDelay = 300;//
//             //     CYCLE = 5*TIMECONSTANT;
//             //     if(NUM_OF_NODES>=28){
//             //         InputQueueDelay = 0;//
//             //         OutputQueueDelay = 800;//
//             //         CYCLE = 10*TIMECONSTANT;
//             //         if(NUM_OF_NODES>=50){
//             //             QUEUESHIFTLIMIT = 200;
//             //             InputQueueDelay = 1000;// 之前 1500
//             //             OutputQueueDelay = 1500;//
//             //             CYCLE = 11*TIMECONSTANT;
//             //             if(NUM_OF_NODES>=70){
//             //                 InputQueueDelay = 3000;//
//             //                 OutputQueueDelay = 1500;//
//             //                 CYCLE = 12*TIMECONSTANT;
//             //             }
//             //         }
//             //     }
//             // }
//             DeterminePBFTRequest(MAXTIME);
//         }else{
//             // TODO
//             // ERROR
//             // if(BlockPreTime == -1){
//             //     QUEUESHIFTLIMIT = 1000;
//             //     InputQueueDelay = 0;//
//             //     OutputQueueDelay = 300;//
//             //     if(NUM_OF_NODES>=28){
//             //         InputQueueDelay = 0;//
//             //         OutputQueueDelay = 800;//
//             //         if(NUM_OF_NODES>=50){
//             //             QUEUESHIFTLIMIT = 200;
//             //             InputQueueDelay = 1000;// 之前 1500
//             //             OutputQueueDelay = 1500;//
//             //             if(NUM_OF_NODES>=70){
//             //                 InputQueueDelay = 3000;//
//             //                 OutputQueueDelay = 1500;//
//             //             }
//             //         }
//             //     }
//             // }
//             DeterminePBFTRequestWithoutSchedule(MAXTIME);
//         }
//         System.out.println("OverTimeRequests.Size:" + OverTimeRequests.size());
//     }
//
//
//     // TODO 优化N方的遍历方法
//     public static void DeterminePBFTRequest(int MAXTIME) {
//         if(QUEUEPREDICTMODE) {
//             DEBUGGER_TEXT_FILE.println("Solution:" + currentSolution_ForSchedule.MessageList);
//             DEBUGGER_TEXT_FILE.flush();
//         }
//
//         boolean CycleFlag;
//         do {
//             CycleFlag = DeterminePBFTPhase(MAXTIME);
//
//             if (!CycleFlag) {
//                 CYCLE += 100;
//                 System.out.println("CYCLE Too Small: " + CYCLE);
//                 MAXQUEUESHIFT = 0;
//                 RequestNum = 0;
//                 clearMap();
//                 initialMap();
//             }
//         } while (!CycleFlag);
//         // for (ScheduledRequest r: ScheduledRequestQueue) {
//         //     System.out.println(r);
//         // }
//         // while(!ScheduledRequestQueue.isEmpty()) {
//         //     System.out.println(ScheduledRequestQueue.remove());
//         // }
//         printNetDevProcessCapacity();
//         // 给调度指令赋值
//         for (ScheduledRequest Sr: ScheduledRequestQueue) {
//             // System.out.println("phase "+r.phase+"from "+r.from.getNodeID()+"to "+r.to.getNodeID());
//             messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(Sr.from.getNodeID(), Sr.schduledTime);
//             if(Sr.phase == 2){
//                 if(Sr.schduledTime < messageScheduled.get(1).get(1).get(Sr.from.getNodeID()).get(Sr.from.getNodeID())){
//                     System.out.println("Scheduling " + Sr.schduledTime + " to " + messageScheduled.get(1).get(1).get(Sr.from.getNodeID()).get(Sr.from.getNodeID()));
//                 }
//             }
//             for (Map.Entry<Integer, Integer> NetDevEntry : Sr.NetDevScheduleCycle.entrySet()) {
//                 messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(NetDevEntry.getKey(), NetDevEntry.getValue()*PROCESSCYCLE);
//             }
//         }
//         // while(!ScheduledRequestQueue.isEmpty()) {
//         //     System.out.println(ScheduledRequestQueue.remove());
//         // }
//         System.out.println("RequestNum:" + RequestNum);
//         System.out.println("MAXQUEUESHIFT:" + MAXQUEUESHIFT);
//         // System.out.println("DeterminePBFTRequest Finished");
//     }
//     public static void DeterminePBFTRequestEachPhase(int MAXTIME) {
//         if(QUEUEPREDICTMODE) {
//             DEBUGGER_TEXT_FILE.println("Solution:" + currentSolution_ForSchedule.MessageList);
//             DEBUGGER_TEXT_FILE.flush();
//         }
//         int L = 0;
//         PriorityQueue<Request> ppRequestQueue = new PriorityQueue<>();
//         PriorityQueue<Request> pRequestQueue = new PriorityQueue<>();
//         PriorityQueue<Request> cRequestQueue = new PriorityQueue<>();
//         for(int j = 1; j < NUM_OF_NODES; j++) {
//             int priority = INF;
//             if(QUEUEPREDICTMODE){
//                 priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(L+1, j+1, 1));
//             }
//             ppRequestQueue.add(new Request(((End) NODE_MAP.get(L+1)),((End) NODE_MAP.get(j+1)),1,DATA_SIZE_PP,startTime + 0, -1, distanceGraph[L][j],
//                     new ScheduledRequest(((End) NODE_MAP.get(L+1)),((End) NODE_MAP.get(j+1)),1,-1), priority));
//         }
//         boolean CycleFlag;
//         do {
//             CycleFlag = !DeterminePhase(ppRequestQueue, pRequestQueue, MAXTIME, 1) ||
//                     !DeterminePhase(pRequestQueue, cRequestQueue, MAXTIME, 2) ||
//                     !DeterminePhase(cRequestQueue, null, MAXTIME, 3);
//
//             if (!CycleFlag) {
//                 CYCLE += 100;
//                 System.out.println("CYCLE Too Small: " + CYCLE);
//
//                 ppRequestQueue.clear();
//                 pRequestQueue.clear();
//                 cRequestQueue.clear();
//                 MAXQUEUESHIFT = 0;
//                 RequestNum = 0;
//
//                 clearMap();
//                 initialMap();
//
//                 for (int j = 1; j < NUM_OF_NODES; j++) {
//                     int priority = QUEUEPREDICTMODE
//                             ? currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(L + 1, j + 1, 1))
//                             : INF;
//
//                     ppRequestQueue.add(new Request(
//                             (End) NODE_MAP.get(L + 1),
//                             (End) NODE_MAP.get(j + 1),
//                             1,
//                             DATA_SIZE_PP,
//                             startTime,
//                             -1,
//                             distanceGraph[L][j],
//                             new ScheduledRequest((End) NODE_MAP.get(L + 1), (End) NODE_MAP.get(j + 1), 1, -1),
//                             priority
//                     ));
//                 }
//             }
//         } while (!CycleFlag);
//
//
//         // for (ScheduledRequest r: ScheduledRequestQueue) {
//         //     System.out.println(r);
//         // }
//         // while(!ScheduledRequestQueue.isEmpty()) {
//         //     System.out.println(ScheduledRequestQueue.remove());
//         // }
//         printNetDevProcessCapacity();
//         // 给调度指令赋值
//         for (ScheduledRequest Sr: ScheduledRequestQueue) {
//             // System.out.println("phase "+r.phase+"from "+r.from.getNodeID()+"to "+r.to.getNodeID());
//             messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(Sr.from.getNodeID(), Sr.schduledTime);
//             if(Sr.phase == 2){
//                 if(Sr.schduledTime < messageScheduled.get(1).get(1).get(Sr.from.getNodeID()).get(Sr.from.getNodeID())){
//                     System.out.println("Scheduling " + Sr.schduledTime + " to " + messageScheduled.get(1).get(1).get(Sr.from.getNodeID()).get(Sr.from.getNodeID()));
//                 }
//             }
//             for (Map.Entry<Integer, Integer> NetDevEntry : Sr.NetDevScheduleCycle.entrySet()) {
//                 messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(NetDevEntry.getKey(), NetDevEntry.getValue()*PROCESSCYCLE);
//             }
//         }
//         // while(!ScheduledRequestQueue.isEmpty()) {
//         //     System.out.println(ScheduledRequestQueue.remove());
//         // }
//         System.out.println("RequestNum:" + RequestNum);
//         System.out.println("MAXQUEUESHIFT:" + MAXQUEUESHIFT);
//         // System.out.println("DeterminePBFTRequest Finished");
//     }
//
//     // TODO 优化N方的遍历方法 outdated
//     public static void DeterminePBFTRequestWithoutSchedule(int MAXTIME) {
//         int L = 0;
//         PriorityQueue<Request> ppRequestQueue = new PriorityQueue<>();
//         PriorityQueue<Request> pRequestQueue = new PriorityQueue<>();
//         PriorityQueue<Request> cRequestQueue = new PriorityQueue<>();
//         for(int j = 1; j < NUM_OF_NODES; j++) {
//             int priority = INF;
//             if(QUEUEPREDICTMODE){
//                 priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(L, j, 3));
//             }
//             ppRequestQueue.add(new Request(((End) NODE_MAP.get(L+1)),((End) NODE_MAP.get(j+1)),1,DATA_SIZE_PP,startTime + 0, -1, distanceGraph[L][j],
//                     new ScheduledRequest(((End) NODE_MAP.get(L+1)),((End) NODE_MAP.get(j+1)),1,-1),priority));
//         }
//         DeterminePhaseWithoutSchedule(ppRequestQueue, pRequestQueue, MAXTIME, 1);
//         DeterminePhaseWithoutSchedule(pRequestQueue, cRequestQueue, MAXTIME, 2);
//         DeterminePhaseWithoutSchedule(cRequestQueue, null, MAXTIME, 3);
//         for (ScheduledRequest Sr: ScheduledRequestQueue) {
//             // System.out.println("phase "+r.phase+"from "+r.from.getNodeID()+"to "+r.to.getNodeID());
//             messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(Sr.from.getNodeID(), Sr.schduledTime);
//             if(Sr.phase == 2){
//                 if(Sr.schduledTime < messageScheduled.get(1).get(1).get(Sr.from.getNodeID()).get(Sr.from.getNodeID())){
//                     System.out.println("Scheduling " + Sr.schduledTime + " to " + messageScheduled.get(1).get(1).get(Sr.from.getNodeID()).get(Sr.from.getNodeID()));
//                 }
//             }
//             for (Map.Entry<Integer, Integer> NetDevEntry : Sr.NetDevScheduleCycle.entrySet()) {
//                 messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(NetDevEntry.getKey(), NetDevEntry.getValue()*PROCESSCYCLE);
//             }
//         }
//         System.out.println("RequestNum:" + RequestNum);
//         System.out.println("MAXQUEUESHIFT:" + MAXQUEUESHIFT);
//         // System.out.println("DeterminePBFTRequest Finished");
//     }
//     public static boolean DeterminePBFTPhase(int MAXTIME){
//         PriorityQueue<Request> PhaseQueue = new PriorityQueue<>();
//         // PriorityQueue<Request> NextPhaseQueue = new PriorityQueue<>();
//         for(int j = 1; j < NUM_OF_NODES; j++) {
//             int priority = INF;
//             if(QUEUEPREDICTMODE){
//                 priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(L+1, j+1, 1));
//             }
//             PhaseQueue.add(new Request(((End) NODE_MAP.get(L)),((End) NODE_MAP.get(j+1)),1,DATA_SIZE_PP,startTime + 0, -1, distanceGraph[L][j],
//                     new ScheduledRequest(((End) NODE_MAP.get(L)),((End) NODE_MAP.get(j+1)),1,-1), priority));
//         }
//         if(QUEUENETDEVMODE == "SINGLE") {
//             int ConsensusNode_Count = 0; //phase=3时会用
//             int LargeTimes = 0;
//             // PriorityQueue<Request> CopyPhaseQueue = new PriorityQueue<>();
//             // CopyPhaseQueue.addAll(PhaseQueue);
//             Map<Integer, Set<Integer>> occupation = new HashMap<>();//记录队列占用情况 NetDevID-Cycles
//             Map<Integer, Integer> occupationCycles = new HashMap<>();// 网络设备处理器空闲占用周期 NetDevID-Cycles
//             Map<Integer, Set<Integer>> EndProcessResource = new HashMap<>();//记录队列占用情况 EndID-Cycles// 按周期占有,实际上应该按时间段占有TODO
//             for (End end:getSimulatedEnds()){
//                 EndProcessResource.put(end.getNodeID(), new HashSet<>());
//             }
//             int MAXTIMESHIFT = 0 ;
//             Request r;
//             List<Integer> BlockPreTimeList = new ArrayList<>();
//             while(PhaseQueue.isEmpty() == false) {
//                 r = PhaseQueue.remove();
//                 int proceeShift = 0;
//                 while(EndProcessResource.get(r.from.getNodeID()).contains(Time2EndTransmissionCycle(r.startTime) + proceeShift)){
//                     proceeShift++;
//                 }
//                 EndProcessResource.get(r.from.getNodeID()).add(Time2EndTransmissionCycle(r.startTime));
//                 occupationCycles.clear();
//                 occupation.clear();
//                 int time_shift = 0;
//                 int theCycleProcess;// 节点处理的小周期
//                 int prevNextDevID = r.scheduledRequest.from.getNodeID();// 当前检查资源的设备上游设备ID
//                 int nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;;// 当前检查资源的设备ID
//                 int preDDL;
//                 int ToleranceQueueLen = (int)(0.6*PORTQUEUELENGTHLIMIT);
//                 int occupationCycle = -1;// 网络设备处理器空闲占用周期 NetDevID-Port-Cycles
//                 int NetDevNum = 0;// 经过交换机的数量
//                 int firstHopDDL = 0;// 首跳接收后的转发时间，第二跳开始的时间
//                 preDDL = calculateStartTime(r, proceeShift, time_shift, prevNextDevID, nextNextDevID);//下一节点接收的时间
//                 theCycleProcess = getProcessCycle(preDDL);
//                 int preCycleProcess = theCycleProcess;
//                 r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,theCycleProcess);
//                 while (time_shift < MAXTIME){//对一个time_shift遍历所有节点检查是否有空闲资源，没有资源则增加time_shift
//                     if (NODE_MAP.get(nextNextDevID).identify()!="End"){//未安排完成，继续安排
//                         occupationCycle = -1;
//                         if(checkQueueAvailable(nextNextDevID, 0, theCycleProcess, ToleranceQueueLen)){//下一节点有空闲但需要排队的带宽资源，安排
//                             occupation.put(nextNextDevID, new HashSet<>());
//                             // 更新队列长度，记录占用情况
//                             int queueNum = NetDevProcessCapacity.get(nextNextDevID).get(0).getOrDefault(theCycleProcess, 0);
//                             int queueCycleShift = 0;
//                             while(queueNum >= 0 || occupationCycle == -1){// 有排队或没有进入，则队长加一
//                                 if(NetDevProcessCapacity.get(nextNextDevID).get(0).containsKey(theCycleProcess + queueCycleShift)){
//                                     // System.out.println(checkQueueAvailable(nextNextDevID, 0, theCycleProcess, ToleranceQueueLen));
//                                     NetDevProcessCapacity.get(nextNextDevID).get(0).put(theCycleProcess + queueCycleShift,
//                                             NetDevProcessCapacity.get(nextNextDevID).get(0).get(theCycleProcess + queueCycleShift) + 1);
//                                     // 保护正常不能通过判定
//                                     if(NetDevProcessCapacity.get(nextNextDevID).get(0).get(theCycleProcess + queueCycleShift)>ToleranceQueueLen){
//                                         System.out.println("Error Queue is full");// 记录后的队列长度，不应该超过队列容量
//                                         System.out.println(checkQueueAvailable(nextNextDevID, 0, theCycleProcess, ToleranceQueueLen));
//                                     }
//                                 }
//                                 else{
//                                     occupationCycle = theCycleProcess + queueCycleShift;
//                                     NetDevProcessCapacity.get(nextNextDevID).get(0).put(theCycleProcess + queueCycleShift, 1);
//                                     if(NetDevProcessStatus.get(nextNextDevID).contains(occupationCycle)){
//                                         occupationCycle = -1;
//                                     }else{
//                                         NetDevProcessStatus.get(nextNextDevID).add(occupationCycle);
//                                         occupationCycles.put(nextNextDevID, occupationCycle);
//                                     }
//                                     // 保护正常不能通过判定
//                                     if(queueCycleShift > QUEUESHIFTLIMIT){
//                                         System.out.println("Error QUEUESHIFTLIMIT is over");
//                                     }
//                                 }
//                                 occupation.get(nextNextDevID).add(theCycleProcess + queueCycleShift);// 加入队列占用情况 TODO theCycleProcess + queueCycleShift
//                                 if(queueNum >= 0){
//                                     queueNum--;
//                                 }else{
//                                     System.out.println("Warn: NetDevProcessStatus");
//                                 }
//                                 queueCycleShift++;
//                             }
//                             if(occupationCycle == -1){
//                                 System.out.println("Error: occupationCycle not valid");
//                             }else{
//                                 if(!FirstFlag && QUEUEPREDICTMODE){// 首次运行不适用
//                                     InputQueueDelay = QUEUEMESSAGESCHEDULED.get(r.phase).get(r.from.getNodeID()).get(r.to.getNodeID()).get(nextNextDevID).toNumber();
//                                 }
//                                 // TODO InputQueueDelay + occupationCycle*PROCESSCYCLE => occupationCycle*PROCESSCYCLE
//                                 if(NetDevNum == 0){firstHopDDL = getNextCycleTime(r.startTime + + InputQueueDelay);}
//                                 NetDevNum ++;
//                                 // 下一跳
//                                 prevNextDevID = nextNextDevID;
//                                 nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//                                 //  NETDEVOUTPUTDELAY
//                                 // *关键语句*下一个数据的接受时刻
//                                 preDDL = getNextCycleTime(InputQueueDelay + preDDL) + OutputQueueDelay + (r.dataSize / RESERVED_BANDWIDTH) + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH);
//                                 // *关键语句*
//                                 if(ENABLE_HOP_MEASURE)System.out.println("From:" + r.scheduledRequest.from.getNodeID() + "To:" + r.scheduledRequest.to.getNodeID() + "prevNextDevID: "+ prevNextDevID+ "occupationCycle:"+occupationCycle);
//
//                                 r.scheduledRequest.NetDevScheduleCycle.put(prevNextDevID,occupationCycle + (InputQueueDelay + OutputQueueDelay)/PROCESSCYCLE);// 预测的抵达离开时间
//
//                                 // int NextInputQueueDelay = 0;
//                                 // if(!FirstFlag && NODE_MAP.get(nextNextDevID).identify() == "NetDev"){
//                                 //     nextNextDevID = QUEUEMESSAGESCHEDULED.get(r.phase).get(r.from.getNodeID()).get(r.to.getNodeID()).get(nextNextDevID).toNumber();
//                                 // }
//                                 // if(firstHopDDL + NetDevNum*CYCLE < preDDL + NextInputQueueDelay){//如果无法安全在一个周期内传输，则报警
//                                 //     // firstHopDDL第二跳开始时间 + NetDevNum*CYCLE 中间条各一个Cycle
//                                 //     preDDL = firstHopDDL + NetDevNum*CYCLE - NextInputQueueDelay;
//                                 //     LargeTimes ++ ;
//                                 //     if(ENABLE_preDDL_Alert)System.out.println("Error: preDDL too large");
//                                 //     if(NUM_OF_NODES < 10){
//                                 //         if(LargeTimes > 0){//NUM_OF_NODES*NUM_OF_NODES
//                                 //             return false;
//                                 //         }
//                                 //     }
//                                 //     if(NUM_OF_NODES < 40){
//                                 //         if(LargeTimes > 5){//NUM_OF_NODES*NUM_OF_NODES
//                                 //             return false;
//                                 //         }
//                                 //     }
//                                 //     if(LargeTimes > NUM_OF_NODES*NUM_OF_NODES){//NUM_OF_NODES*NUM_OF_NODES
//                                 //         return false;
//                                 //     }
//                                 // }
//                                 preCycleProcess = theCycleProcess;
//                                 theCycleProcess = getProcessCycle(preDDL);
//                             }
//                         }else{//下一节点没有资源，增加偏移，重新安排 回滚占用情况
//                             // 从头开始检查节点资源
//                             firstHopDDL = 0;
//                             NetDevNum = 0;//经过交换机归零
//                             time_shift += PROCESSCYCLE;
//                             prevNextDevID = r.scheduledRequest.from.getNodeID();
//                             nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//                             preDDL = calculateStartTime(r, proceeShift, time_shift, prevNextDevID, nextNextDevID);//发送节点的下一节点接收的时间;
//                             theCycleProcess = getProcessCycle(preDDL);
//                             //TODO 37 35
//                             //TODO 15001 15002
//                             // 撤回队列占用情况
//                             for (Map.Entry<Integer, Set<Integer>> NetDevEntry : occupation.entrySet()) {
//                                 for(int slot:NetDevEntry.getValue()) {
//                                     if ((NetDevProcessCapacity.get(NetDevEntry.getKey()).get(0).get(slot) == 1)) {
//                                         NetDevProcessCapacity.get(NetDevEntry.getKey()).get(0).remove(slot);
//                                     } else {
//                                         NetDevProcessCapacity.get(NetDevEntry.getKey()).get(0).
//                                                 put(slot, NetDevProcessCapacity.get(NetDevEntry.getKey()).get(0).get(slot) - 1);
//                                     }
//                                 }
//                             }
//                             for (Map.Entry<Integer, Integer> CycleEntry : occupationCycles.entrySet()) {
//                                 NetDevProcessStatus.get(CycleEntry.getKey()).remove(CycleEntry.getValue());
//                             }
//                             occupationCycles.clear();
//                             occupation.clear();
//                         }
//                     }
//                     else{//安排完成
//                         // preDDL = (PROCESSVOTETRADEOFF + r.startTime + time_shift + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH));
//                         // theCycleProcess = getProcessCycle(preDDL);
//                         r.scheduledRequest.schduledTime = r.startTime + time_shift;
//                         DEBUGGER_TEXT_FILE.println(" from:"+r.from.getNodeID()+" to:"+r.to.getNodeID()+" phase:"+r.phase+" Time:"+r.scheduledRequest.schduledTime);
//                         DEBUGGER_TEXT_FILE.flush();
//                         // System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.scheduledRequest.schduledTime + " to:" + r.startTime);
//                         r.completeTime = firstHopDDL + (occupationCycles.keySet().size()-1)*CYCLE + OutputQueueDelay + getDistance(prevNextDevID, nextNextDevID);
//                         ScheduledRequestQueue.add(r.scheduledRequest);
//                         // if(r.scheduledRequest.phase == 2){//r.scheduledRequest.schduledTime < r.startTime &&
//                         //     System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.scheduledRequest.schduledTime + " to:" + r.startTime);
//                         // }
//                         // if((firstHopDDL +(occupationCycles.keySet().size())*CYCLE)<r.completeTime){
//                         //     // r.completeTime = getNextCycleTime(getNextCycleTime(PROCESSVOTETRADEOFF + r.startTime + time_shift + InputQueueDelay) +(occupationCycles.keySet().size()-1)*CYCLE);
//                         //     System.out.println("Error r.completeTime too long");//
//                         // }
//                         if(r.phase == 1){
//                             for(End neighbor:r.scheduledRequest.to.getPeers()){
//                                 int priority = INF;
//                                 if(QUEUEPREDICTMODE){
//                                     priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(r.scheduledRequest.to.getNodeID(), neighbor.getNodeID(), 2));
//                                 }
//                                 ScheduledRequest NewSCHEDULEDREQUEST = new ScheduledRequest((r.scheduledRequest.to), neighbor, 2, -1);
//                                 PhaseQueue.add(new Request((r.scheduledRequest.to), neighbor, 2, DATA_SIZE_P, r.completeTime , -1, AbstractRoutingTable.getDistance(r.scheduledRequest.to, neighbor),
//                                         NewSCHEDULEDREQUEST,priority));
//                                 RequestNum++;
//                             }
//                         }else if(r.phase == 2){
//                             VoteCountP.put(r.scheduledRequest.to.getNodeID(), VoteCountP.get(r.scheduledRequest.to.getNodeID())+1 );
//                             VoteP.get(r.scheduledRequest.to.getNodeID()).add(r.completeTime);
//                             if(VoteCountP.get(r.scheduledRequest.to.getNodeID()) == NUM_OF_NODES - 2){// TODO 无法仿真总节点小于等于4的情况，因为没考虑主节点收够
//                                 Collections.sort(VoteP.get(r.scheduledRequest.to.getNodeID()));
//                                 int StartTime = VoteP.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2-1)-1);//VoteP的值是list所以要减一才能获得对应索引的值 收到2f-1个即可
//                                 int L = 1;
//                                 if(r.scheduledRequest.to.getNodeID() == L){
//                                     StartTime = VoteP.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);//主节点收到2f个
//                                 }
//                                 // System.out.println(StartTime);
//                                 // System.out.println(VoteP.get(r.scheduledRequest.to.getNodeID()));
//                                 for(End neighbor:r.scheduledRequest.to.getPeers()){
//                                     int priority = INF;
//                                     if(QUEUEPREDICTMODE){
//                                         priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(r.scheduledRequest.to.getNodeID(), neighbor.getNodeID(), 3));
//                                     }
//                                     PhaseQueue.add(new Request((r.scheduledRequest.to), neighbor, 3,DATA_SIZE_C,StartTime, -1, AbstractRoutingTable.getDistance(r.scheduledRequest.to, neighbor),
//                                             new ScheduledRequest((r.scheduledRequest.to), neighbor, 3, -1), priority));
//                                     RequestNum++;
//                                 }
//                             }
//                         }else if(r.phase == 3){
//                             VoteCountC.put(r.scheduledRequest.to.getNodeID(), VoteCountC.get(r.scheduledRequest.to.getNodeID())+1 );
//                             VoteC.get(r.scheduledRequest.to.getNodeID()).add(r.completeTime);
//
//                             if(VoteCountC.get(r.scheduledRequest.to.getNodeID()) == NUM_OF_NODES - 1){
//                                 Collections.sort(VoteC.get(r.scheduledRequest.to.getNodeID()));
//                                 int PreTime = VoteC.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);// 收到2f个即可
//                                 CONSENSUS_PRE_TEXT_FILE.println("consensus Time Predicted:" + PreTime);
//                                 BlockPreTimeList.add(PreTime);
//                                 if(BlockPreTimeList.size() == NUM_OF_NODES){
//                                     Collections.sort(BlockPreTimeList);
//                                     int BlockPreTime = BlockPreTimeList.get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))+1)-1);// 收到f+1个即可
//                                     CONSENSUS_PRE_TEXT_FILE.println("Block consensus Time Predicted:" + BlockPreTime);
//                                     PreDictTime = BlockPreTime;
//                                     CONSENSUS_PRE_TEXT_FILE.flush();
//                                 }
//
//                             }
//                         }
//                         if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("Phase:"+ r.scheduledRequest.phase +"From:" + r.scheduledRequest.from.getNodeID() + "EndID: "+ nextNextDevID+ "occupationCycle:" + r.completeTime/PROCESSCYCLE);
//                         if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("firstHopDDL:"+ firstHopDDL +"CYCLE:" + (occupationCycles.keySet().size()-1)*CYCLE + "distanceGraph: "+ getDistance(prevNextDevID, nextNextDevID));
//                         if(r.phase == 2){
//                             r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,r.completeTime/PROCESSCYCLE);
//                         }
//                         else{
//                             r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,r.completeTime/PROCESSCYCLE);
//                         }
//                         // System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.completeTime + " nextNextDevID:" + nextNextDevID);
//
//                         break;
//                     }
//                     if(NUM_OF_NODES < 60){
//                         if(time_shift > (2 * CYCLE) && ToleranceQueueLen==(int)(0.6*PORTQUEUELENGTHLIMIT)){
//                             time_shift = 0;
//                             ToleranceQueueLen = (int)(0.8*PORTQUEUELENGTHLIMIT);
//                             // System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceQueueLen);
//                         }
//                         if(time_shift > (3 * CYCLE) && ToleranceQueueLen==(int)(0.8*PORTQUEUELENGTHLIMIT)){
//                             time_shift = 1 * CYCLE;
//                             ToleranceQueueLen = (int)(0.9*PORTQUEUELENGTHLIMIT);
//                             // System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceQueueLen);
//                         }
//                     }
//                     if(time_shift > (1 * CYCLE)){
//                         OverTimeRequests.add(r);
//                     }
//
//                     // if(time_shift > (5.0 * CYCLE) && ToleranceQueueLen==(int)(0.8*PORTQUEUELENGTHLIMIT)){
//                     //     ToleranceQueueLen = PORTQUEUELENGTHLIMIT;
//                     //     System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceQueueLen);
//                     // }
//                     if(time_shift>MAXTIMESHIFT){
//                         MAXTIMESHIFT = time_shift;
//                     }
//                     if(time_shift > MAXTIME){
//                         System.out.println("Error time_shift Out of Limit");
//                     }
//                 }
//             }
//             System.out.println("MAXTIMESHIFT："+MAXTIMESHIFT);
//             return true;
//         }
//         return false;
//     }
//     public static boolean DeterminePhase(PriorityQueue<Request> PhaseQueue, PriorityQueue<Request> NextPhaseQueue, int MAXTIME,int phase){
//         if(QUEUENETDEVMODE == "PRIVATE"){
//             int ConsensusNode_Count = 0; //phase=3时会用
//             int LargeTimes = 0;
//             PriorityQueue<Request> CopyPhaseQueue = new PriorityQueue<>();
//             CopyPhaseQueue.addAll(PhaseQueue);
//             Map<Integer, Map<Integer, Set<Integer>>> occupation = new HashMap<>();//记录队列占用情况 NetDevID-Port-Cycles
//             Map<Integer, Integer> occupationCycles = new HashMap<>();// 网络设备处理器空闲占用周期 NetDevID-Cycles
//
//             int MAXTIMESHIFT = 0 ;
//             Request r;
//             List<Integer> BlockPreTimeList = new ArrayList<>();
//             while(CopyPhaseQueue.isEmpty() == false) {
//                 r = CopyPhaseQueue.remove();
//                 occupationCycles.clear();
//                 occupation.clear();
//                 int time_shift = 0;
//                 int theCycleProcess;// 节点处理的小周期
//                 int nextNextDevID = r.scheduledRequest.from.getNodeID();// 当前检查资源的设备ID
//                 int prevNextDevID = r.scheduledRequest.from.getNodeID();// 当前检查资源的设备上游设备ID
//                 int preDDL = 0;
//                 int ToleranceQueueLen = (int)(0.8*PORTQUEUELENGTHLIMIT);
//                 int occupationCycle = -1;// 网络设备处理器空闲占用周期 NetDevID-Port-Cycles
//                 int NetDevNum = 0;// 经过交换机的数量
//                 int firstHopDDL = 0;// 首跳接收后的转发时间，第二跳开始的时间
//                 nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//                 preDDL = (r.startTime + time_shift + PROCESSVOTETRADEOFF + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH));//下一节点接收的时间
//                 theCycleProcess = getProcessCycle(preDDL);
//                 int preCycleProcess = theCycleProcess;
//                 r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,theCycleProcess);
//                 while (time_shift < MAXTIME){//对一个time_shift遍历所有节点检查是否有空闲资源，没有资源则增加time_shift
//                     if (NODE_MAP.get(nextNextDevID).identify()!="End"){//未安排完成，继续安排
//                         int FromPortNum = ((NetDevCoreTable)NODE_MAP.get(nextNextDevID).getRoutingTable()).nodeMacPortMap.get(prevNextDevID);
//                         occupationCycle = -1;
//                         if(checkQueueAvailable(nextNextDevID, FromPortNum, theCycleProcess, ToleranceQueueLen)){//下一节点有空闲但需要排队的带宽资源，安排
//                             Map<Integer, Set<Integer>> tempOccupationMap = new HashMap<>();
//                             tempOccupationMap.put(FromPortNum, new HashSet<>());
//                             occupation.put(nextNextDevID, tempOccupationMap);
//                             // 更新队列长度，记录占用情况
//                             int queueNum = NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).getOrDefault(theCycleProcess, 0);
//                             int queueCycleShift = 0;
//                             while(queueNum >= 0 || occupationCycle == -1){
//                                 if(NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).containsKey(theCycleProcess + queueCycleShift)){
//                                     // System.out.println(checkQueueAvailable(nextNextDevID, FromPortNum, theCycleProcess, ToleranceQueueLen));
//                                     NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).
//                                             put(theCycleProcess + queueCycleShift, NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).get(theCycleProcess + queueCycleShift) + 1);
//                                     if(NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).get(theCycleProcess + queueCycleShift)>ToleranceQueueLen){
//                                         System.out.println("Error Queue is full");// 记录后的队列长度，不应该超过队列容量
//                                         System.out.println(checkQueueAvailable(nextNextDevID, FromPortNum, theCycleProcess, ToleranceQueueLen));
//                                     }
//                                 }
//                                 else{
//                                     occupationCycle = theCycleProcess + queueCycleShift;
//                                     if(queueCycleShift > QUEUESHIFTLIMIT){
//                                         System.out.println("Error QUEUESHIFTLIMIT is over");
//                                     }
//
//                                     NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).put(theCycleProcess + queueCycleShift, 1);
//                                     if(NetDevProcessStatus.get(nextNextDevID).contains(occupationCycle)){
//                                         occupationCycle = -1;
//                                     }else{
//                                         NetDevProcessStatus.get(nextNextDevID).add(occupationCycle);
//                                         occupationCycles.put(nextNextDevID, occupationCycle);
//                                     }
//                                 }
//                                 occupation.get(nextNextDevID).get(FromPortNum).add(theCycleProcess + queueCycleShift);// 加入队列占用情况 TODO theCycleProcess + queueCycleShift
//                                 if(queueNum >= 0){
//                                     queueNum--;
//                                 }else{
//                                     // System.out.println("Warn: NetDevProcessStatus");
//                                 }
//                                 queueCycleShift++;
//                             }
//                             if(occupationCycle == -1){
//                                 System.out.println("Error: occupationCycle not valid");
//                             }else{
//                                 if(!FirstFlag && QUEUEPREDICTMODE){// 首次运行不适用
//                                     InputQueueDelay = QUEUEMESSAGESCHEDULED.get(r.phase).get(r.from.getNodeID()).get(r.to.getNodeID()).get(nextNextDevID).toNumber();
//                                 }
//                                 if(NetDevNum == 0){firstHopDDL = getNextCycleTime(InputQueueDelay + occupationCycle*PROCESSCYCLE);}
//                                 NetDevNum ++;
//                                 prevNextDevID = nextNextDevID;
//                                 nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//                                 //  NETDEVOUTPUTDELAY
//                                 preDDL = getNextCycleTime(InputQueueDelay + occupationCycle*PROCESSCYCLE) + OutputQueueDelay + (r.dataSize / RESERVED_BANDWIDTH) + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH);
//                                 if(phase == 2){
//                                     // if(ENABLE_HOP_MEASURE)System.out.println("From:" + r.scheduledRequest.from.getNodeID() + "To:" + r.scheduledRequest.to.getNodeID() + "prevNextDevID: "+ prevNextDevID+ "occupationCycle:"+occupationCycle);
//                                     r.scheduledRequest.NetDevScheduleCycle.put(prevNextDevID,occupationCycle + (InputQueueDelay + OutputQueueDelay)/PROCESSCYCLE);
//                                 }
//                                 else{
//                                     r.scheduledRequest.NetDevScheduleCycle.put(prevNextDevID,occupationCycle + (InputQueueDelay + OutputQueueDelay)/PROCESSCYCLE);
//                                 }
//
//                                 if(firstHopDDL + NetDevNum*CYCLE < preDDL + InputQueueDelay){//如果无法安全在一个周期内传输，则报警
//                                     preDDL = firstHopDDL + NetDevNum*CYCLE - InputQueueDelay;
//                                     LargeTimes ++ ;
//                                     if(ENABLE_preDDL_Alert)System.out.println("Error: preDDL too large");
//                                     if(NUM_OF_NODES < 10){
//                                         if(LargeTimes > 0){//NUM_OF_NODES*NUM_OF_NODES
//                                             return false;
//                                         }
//                                     }
//                                     if(NUM_OF_NODES < 40){
//                                         if(LargeTimes > 5){//NUM_OF_NODES*NUM_OF_NODES
//                                             return false;
//                                         }
//                                     }
//                                     if(LargeTimes > NUM_OF_NODES*NUM_OF_NODES){//NUM_OF_NODES*NUM_OF_NODES
//                                         return false;
//                                     }
//                                 }
//                                 preCycleProcess = theCycleProcess;
//                                 theCycleProcess = getProcessCycle(preDDL);
//                             }
//                         }else{//下一节点没有资源，增加偏移，重新安排 回滚占用情况
//                             // 从头开始检查节点资源
//                             firstHopDDL = 0;
//                             NetDevNum = 0;//经过交换机归零
//                             time_shift += PROCESSCYCLE;
//                             prevNextDevID = r.scheduledRequest.from.getNodeID();
//                             nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//                             preDDL = (r.startTime + time_shift + PROCESSVOTETRADEOFF + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH));//发送时间
//                             theCycleProcess = getProcessCycle(preDDL);
//                             //TODO 37 35
//                             //TODO 15001 15002
//                             // 撤回队列占用情况
//                             for (Map.Entry<Integer, Map<Integer, Set<Integer>>> NetDevEntry : occupation.entrySet()) {
//                                 for (Map.Entry<Integer, Set<Integer>> PortEntry : NetDevEntry.getValue().entrySet()) {
//                                     for(int slot:PortEntry.getValue()){
//                                         if((NetDevProcessCapacity.get(NetDevEntry.getKey()).get(PortEntry.getKey()).get(slot)==1)){
//                                             NetDevProcessCapacity.get(NetDevEntry.getKey()).get(PortEntry.getKey()).remove(slot);
//                                         }
//                                         else{
//                                             NetDevProcessCapacity.get(NetDevEntry.getKey()).get(PortEntry.getKey()).
//                                                     put(slot, NetDevProcessCapacity.get(NetDevEntry.getKey()).get(PortEntry.getKey()).get(slot) - 1);
//                                         }
//                                     }
//                                 }
//                             }
//                             for (Map.Entry<Integer, Integer> CycleEntry : occupationCycles.entrySet()) {
//                                 NetDevProcessStatus.get(CycleEntry.getKey()).remove(CycleEntry.getValue());
//                             }
//                             occupationCycles.clear();
//                             occupation.clear();
//                         }
//                     }
//                     else{//安排完成
//                         // preDDL = (PROCESSVOTETRADEOFF + r.startTime + time_shift + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH));
//                         // theCycleProcess = getProcessCycle(preDDL);
//                         r.scheduledRequest.schduledTime = r.startTime + time_shift;
//                         // System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.scheduledRequest.schduledTime + " to:" + r.startTime);
//                         r.completeTime = firstHopDDL + (occupationCycles.keySet().size()-1)*CYCLE + OutputQueueDelay + getDistance(prevNextDevID, nextNextDevID);
//                         ScheduledRequestQueue.add(r.scheduledRequest);
//                         // if(r.scheduledRequest.phase == 2){//r.scheduledRequest.schduledTime < r.startTime &&
//                         //     System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.scheduledRequest.schduledTime + " to:" + r.startTime);
//                         // }
//                         // if((firstHopDDL +(occupationCycles.keySet().size())*CYCLE)<r.completeTime){
//                         //     // r.completeTime = getNextCycleTime(getNextCycleTime(PROCESSVOTETRADEOFF + r.startTime + time_shift + InputQueueDelay) +(occupationCycles.keySet().size()-1)*CYCLE);
//                         //     System.out.println("Error r.completeTime too long");//
//                         // }
//                         if(phase == 1){
//                             for(End neighbor:r.scheduledRequest.to.getPeers()){
//                                 int priority = INF;
//                                 if(QUEUEPREDICTMODE){
//                                     priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(r.scheduledRequest.to.getNodeID(), neighbor.getNodeID(), 2));
//                                 }
//                                 ScheduledRequest NewSCHEDULEDREQUEST = new ScheduledRequest((r.scheduledRequest.to), neighbor, 2, -1);
//                                 NextPhaseQueue.add(new Request((r.scheduledRequest.to), neighbor, 2, DATA_SIZE_P, r.completeTime , -1, AbstractRoutingTable.getDistance(r.scheduledRequest.to, neighbor),
//                                         NewSCHEDULEDREQUEST,priority));
//                                 RequestNum++;
//                             }
//                         }else if(phase == 2){
//                             VoteCountP.put(r.scheduledRequest.to.getNodeID(), VoteCountP.get(r.scheduledRequest.to.getNodeID())+1 );
//                             VoteP.get(r.scheduledRequest.to.getNodeID()).add(r.completeTime);
//                             if(VoteCountP.get(r.scheduledRequest.to.getNodeID()) == NUM_OF_NODES - 2){// TODO 无法仿真总节点小于等于4的情况，因为没考虑主节点收够
//                                 Collections.sort(VoteP.get(r.scheduledRequest.to.getNodeID()));
//                                 int StartTime = VoteP.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2-1)-1);//VoteP的值是list所以要减一才能获得对应索引的值 收到2f-1个即可
//                                 int L = 1;
//                                 if(r.scheduledRequest.to.getNodeID() == L){
//                                     StartTime = VoteP.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);//主节点收到2f个
//                                 }
//                                 // System.out.println(StartTime);
//                                 // System.out.println(VoteP.get(r.scheduledRequest.to.getNodeID()));
//                                 for(End neighbor:r.scheduledRequest.to.getPeers()){
//                                     int priority = INF;
//                                     if(QUEUEPREDICTMODE){
//                                         priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(r.scheduledRequest.to.getNodeID(), neighbor.getNodeID(), 3));
//                                     }
//                                     NextPhaseQueue.add(new Request((r.scheduledRequest.to), neighbor, 3,DATA_SIZE_C,StartTime, -1, AbstractRoutingTable.getDistance(r.scheduledRequest.to, neighbor),
//                                             new ScheduledRequest((r.scheduledRequest.to), neighbor, 3, -1), priority));
//                                     RequestNum++;
//                                 }
//                             }
//                         }else if(phase == 3){
//                             VoteCountC.put(r.scheduledRequest.to.getNodeID(), VoteCountC.get(r.scheduledRequest.to.getNodeID())+1 );
//                             VoteC.get(r.scheduledRequest.to.getNodeID()).add(r.completeTime);
//
//                             if(VoteCountC.get(r.scheduledRequest.to.getNodeID()) == NUM_OF_NODES - 1){
//                                 Collections.sort(VoteC.get(r.scheduledRequest.to.getNodeID()));
//                                 int PreTime = VoteC.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);// 收到2f个即可
//                                 CONSENSUS_PRE_TEXT_FILE.println("consensus Time Predicted:" + PreTime);
//                                 BlockPreTimeList.add(PreTime);
//                                 if(BlockPreTimeList.size() == NUM_OF_NODES){
//                                     Collections.sort(BlockPreTimeList);
//                                     int BlockPreTime = BlockPreTimeList.get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))+1)-1);// 收到f+1个即可
//                                     CONSENSUS_PRE_TEXT_FILE.println("Block consensus Time Predicted:" + BlockPreTime);
//                                     PreDictTime = BlockPreTime;
//                                     CONSENSUS_PRE_TEXT_FILE.flush();
//                                 }
//
//                             }
//                         }
//                         if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("Phase:"+ r.scheduledRequest.phase +"From:" + r.scheduledRequest.from.getNodeID() + "EndID: "+ nextNextDevID+ "occupationCycle:" + r.completeTime/PROCESSCYCLE);
//                         if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("firstHopDDL:"+ firstHopDDL +"CYCLE:" + (occupationCycles.keySet().size()-1)*CYCLE + "distanceGraph: "+ getDistance(prevNextDevID, nextNextDevID));
//                         if(phase == 2){
//                             r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,r.completeTime/PROCESSCYCLE);
//                         }
//                         else{
//                             r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,r.completeTime/PROCESSCYCLE);
//                         }
//                         // System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.completeTime + " nextNextDevID:" + nextNextDevID);
//
//                         break;
//                     }
//                     if(NUM_OF_NODES < 60){
//                         if(time_shift > (1 * CYCLE) && ToleranceQueueLen==(int)(0.8*PORTQUEUELENGTHLIMIT)){
//                             time_shift = 0;
//                             ToleranceQueueLen = (int)(1.0*PORTQUEUELENGTHLIMIT);
//                             // System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceQueueLen);
//                         }
//                     }
//                     if(time_shift > (1 * CYCLE)){
//                         OverTimeRequests.add(r);
//                     }
//
//                     // if(time_shift > (5.0 * CYCLE) && ToleranceQueueLen==(int)(0.8*PORTQUEUELENGTHLIMIT)){
//                     //     ToleranceQueueLen = PORTQUEUELENGTHLIMIT;
//                     //     System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceQueueLen);
//                     // }
//                     if(time_shift>MAXTIMESHIFT){
//                         MAXTIMESHIFT = time_shift;
//                     }
//                     if(time_shift > MAXTIME){
//                         System.out.println("Error time_shift Out of Limit");
//                     }
//                 }
//             }
//             System.out.println("Phase:"+phase+"MAXTIMESHIFT："+MAXTIMESHIFT);
//             return true;
//         }
//         else if(QUEUENETDEVMODE == "SINGLE") {
//             int ConsensusNode_Count = 0; //phase=3时会用
//             int LargeTimes = 0;
//             PriorityQueue<Request> CopyPhaseQueue = new PriorityQueue<>();
//             CopyPhaseQueue.addAll(PhaseQueue);
//             Map<Integer, Set<Integer>> occupation = new HashMap<>();//记录队列占用情况 NetDevID-Cycles
//             Map<Integer, Integer> occupationCycles = new HashMap<>();// 网络设备处理器空闲占用周期 NetDevID-Cycles
//
//             int MAXTIMESHIFT = 0 ;
//             Request r;
//             List<Integer> BlockPreTimeList = new ArrayList<>();
//             while(CopyPhaseQueue.isEmpty() == false) {
//                 r = CopyPhaseQueue.remove();
//
//                 occupationCycles.clear();
//                 occupation.clear();
//                 int time_shift = 0;
//                 int theCycleProcess;// 节点处理的小周期
//                 int nextNextDevID = r.scheduledRequest.from.getNodeID();// 当前检查资源的设备ID
//                 int prevNextDevID = r.scheduledRequest.from.getNodeID();// 当前检查资源的设备上游设备ID
//                 int preDDL = 0;
//                 int ToleranceQueueLen = (int)(0.6*PORTQUEUELENGTHLIMIT);
//                 int occupationCycle = -1;// 网络设备处理器空闲占用周期 NetDevID-Port-Cycles
//                 int NetDevNum = 0;// 经过交换机的数量
//                 int firstHopDDL = 0;// 首跳接收后的转发时间，第二跳开始的时间
//                 nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//                 preDDL = (r.startTime + time_shift + PROCESSVOTETRADEOFF + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH));//下一节点接收的时间
//                 theCycleProcess = getProcessCycle(preDDL);
//                 int preCycleProcess = theCycleProcess;
//                 r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,theCycleProcess);
//                 while (time_shift < MAXTIME){//对一个time_shift遍历所有节点检查是否有空闲资源，没有资源则增加time_shift
//                     if (NODE_MAP.get(nextNextDevID).identify()!="End"){//未安排完成，继续安排
//                         occupationCycle = -1;
//                         if(checkQueueAvailable(nextNextDevID, 0, theCycleProcess, ToleranceQueueLen)){//下一节点有空闲但需要排队的带宽资源，安排
//                             occupation.put(nextNextDevID, new HashSet<>());
//                             // 更新队列长度，记录占用情况
//                             int queueNum = NetDevProcessCapacity.get(nextNextDevID).get(0).getOrDefault(theCycleProcess, 0);
//                             int queueCycleShift = 0;
//                             while(queueNum >= 0 || occupationCycle == -1){
//                                 if(NetDevProcessCapacity.get(nextNextDevID).get(0).containsKey(theCycleProcess + queueCycleShift)){
//                                     // System.out.println(checkQueueAvailable(nextNextDevID, 0, theCycleProcess, ToleranceQueueLen));
//                                     NetDevProcessCapacity.get(nextNextDevID).get(0).
//                                             put(theCycleProcess + queueCycleShift, NetDevProcessCapacity.get(nextNextDevID).get(0).get(theCycleProcess + queueCycleShift) + 1);
//                                     if(NetDevProcessCapacity.get(nextNextDevID).get(0).get(theCycleProcess + queueCycleShift)>ToleranceQueueLen){
//                                         System.out.println("Error Queue is full");// 记录后的队列长度，不应该超过队列容量
//                                         System.out.println(checkQueueAvailable(nextNextDevID, 0, theCycleProcess, ToleranceQueueLen));
//                                     }
//                                 }
//                                 else{
//                                     occupationCycle = theCycleProcess + queueCycleShift;
//                                     if(queueCycleShift > QUEUESHIFTLIMIT){
//                                         System.out.println("Error QUEUESHIFTLIMIT is over");
//                                     }
//
//                                     NetDevProcessCapacity.get(nextNextDevID).get(0).put(theCycleProcess + queueCycleShift, 1);
//                                     if(NetDevProcessStatus.get(nextNextDevID).contains(occupationCycle)){
//                                         occupationCycle = -1;
//                                     }else{
//                                         NetDevProcessStatus.get(nextNextDevID).add(occupationCycle);
//                                         occupationCycles.put(nextNextDevID, occupationCycle);
//                                     }
//                                 }
//                                 occupation.get(nextNextDevID).add(theCycleProcess + queueCycleShift);// 加入队列占用情况 TODO theCycleProcess + queueCycleShift
//                                 if(queueNum >= 0){
//                                     queueNum--;
//                                 }else{
//                                     // System.out.println("Warn: NetDevProcessStatus");
//                                 }
//                                 queueCycleShift++;
//                             }
//                             if(occupationCycle == -1){
//                                 System.out.println("Error: occupationCycle not valid");
//                             }else{
//                                 if(!FirstFlag && QUEUEPREDICTMODE){// 首次运行不适用
//                                     InputQueueDelay = QUEUEMESSAGESCHEDULED.get(r.phase).get(r.from.getNodeID()).get(r.to.getNodeID()).get(nextNextDevID).toNumber();
//                                 }
//                                 // TODO InputQueueDelay + occupationCycle*PROCESSCYCLE => occupationCycle*PROCESSCYCLE
//                                 if(NetDevNum == 0){firstHopDDL = getNextCycleTime(r.startTime + + InputQueueDelay);}
//                                 NetDevNum ++;
//                                 // 下一跳
//                                 prevNextDevID = nextNextDevID;
//                                 nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//                                 //  NETDEVOUTPUTDELAY
//                                 preDDL = getNextCycleTime(InputQueueDelay + occupationCycle*PROCESSCYCLE) + OutputQueueDelay + (r.dataSize / RESERVED_BANDWIDTH) + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH);
//                                 if(ENABLE_HOP_MEASURE)System.out.println("From:" + r.scheduledRequest.from.getNodeID() + "To:" + r.scheduledRequest.to.getNodeID() + "prevNextDevID: "+ prevNextDevID+ "occupationCycle:"+occupationCycle);
//
//                                 r.scheduledRequest.NetDevScheduleCycle.put(prevNextDevID,occupationCycle + (InputQueueDelay + OutputQueueDelay)/PROCESSCYCLE);
//
//                                 // int NextInputQueueDelay = 0;
//                                 // if(!FirstFlag && NODE_MAP.get(nextNextDevID).identify() == "NetDev"){
//                                 //     nextNextDevID = QUEUEMESSAGESCHEDULED.get(r.phase).get(r.from.getNodeID()).get(r.to.getNodeID()).get(nextNextDevID).toNumber();
//                                 // }
//                                 // if(firstHopDDL + NetDevNum*CYCLE < preDDL + NextInputQueueDelay){//如果无法安全在一个周期内传输，则报警
//                                 //     // firstHopDDL第二跳开始时间 + NetDevNum*CYCLE 中间条各一个Cycle
//                                 //     preDDL = firstHopDDL + NetDevNum*CYCLE - NextInputQueueDelay;
//                                 //     LargeTimes ++ ;
//                                 //     if(ENABLE_preDDL_Alert)System.out.println("Error: preDDL too large");
//                                 //     if(NUM_OF_NODES < 10){
//                                 //         if(LargeTimes > 0){//NUM_OF_NODES*NUM_OF_NODES
//                                 //             return false;
//                                 //         }
//                                 //     }
//                                 //     if(NUM_OF_NODES < 40){
//                                 //         if(LargeTimes > 5){//NUM_OF_NODES*NUM_OF_NODES
//                                 //             return false;
//                                 //         }
//                                 //     }
//                                 //     if(LargeTimes > NUM_OF_NODES*NUM_OF_NODES){//NUM_OF_NODES*NUM_OF_NODES
//                                 //         return false;
//                                 //     }
//                                 // }
//                                 preCycleProcess = theCycleProcess;
//                                 theCycleProcess = getProcessCycle(preDDL);
//                             }
//                         }else{//下一节点没有资源，增加偏移，重新安排 回滚占用情况
//                             // 从头开始检查节点资源
//                             firstHopDDL = 0;
//                             NetDevNum = 0;//经过交换机归零
//                             time_shift += PROCESSCYCLE;
//                             prevNextDevID = r.scheduledRequest.from.getNodeID();
//                             nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//                             preDDL = (r.startTime + time_shift + PROCESSVOTETRADEOFF + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH));//发送时间
//                             theCycleProcess = getProcessCycle(preDDL);
//                             //TODO 37 35
//                             //TODO 15001 15002
//                             // 撤回队列占用情况
//                             for (Map.Entry<Integer, Set<Integer>> NetDevEntry : occupation.entrySet()) {
//                                 for(int slot:NetDevEntry.getValue()) {
//                                     if ((NetDevProcessCapacity.get(NetDevEntry.getKey()).get(0).get(slot) == 1)) {
//                                         NetDevProcessCapacity.get(NetDevEntry.getKey()).get(0).remove(slot);
//                                     } else {
//                                         NetDevProcessCapacity.get(NetDevEntry.getKey()).get(0).
//                                                 put(slot, NetDevProcessCapacity.get(NetDevEntry.getKey()).get(0).get(slot) - 1);
//                                     }
//                                 }
//                             }
//                             for (Map.Entry<Integer, Integer> CycleEntry : occupationCycles.entrySet()) {
//                                 NetDevProcessStatus.get(CycleEntry.getKey()).remove(CycleEntry.getValue());
//                             }
//                             occupationCycles.clear();
//                             occupation.clear();
//                         }
//                     }
//                     else{//安排完成
//                         // preDDL = (PROCESSVOTETRADEOFF + r.startTime + time_shift + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH));
//                         // theCycleProcess = getProcessCycle(preDDL);
//                         r.scheduledRequest.schduledTime = r.startTime + time_shift;
//                         DEBUGGER_TEXT_FILE.println(" from:"+r.from.getNodeID()+" to:"+r.to.getNodeID()+" phase:"+r.phase+" Time:"+r.scheduledRequest.schduledTime);
//                         DEBUGGER_TEXT_FILE.flush();
//                         // System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.scheduledRequest.schduledTime + " to:" + r.startTime);
//                         r.completeTime = firstHopDDL + (occupationCycles.keySet().size()-1)*CYCLE + OutputQueueDelay + getDistance(prevNextDevID, nextNextDevID);
//                         ScheduledRequestQueue.add(r.scheduledRequest);
//                         // if(r.scheduledRequest.phase == 2){//r.scheduledRequest.schduledTime < r.startTime &&
//                         //     System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.scheduledRequest.schduledTime + " to:" + r.startTime);
//                         // }
//                         // if((firstHopDDL +(occupationCycles.keySet().size())*CYCLE)<r.completeTime){
//                         //     // r.completeTime = getNextCycleTime(getNextCycleTime(PROCESSVOTETRADEOFF + r.startTime + time_shift + InputQueueDelay) +(occupationCycles.keySet().size()-1)*CYCLE);
//                         //     System.out.println("Error r.completeTime too long");//
//                         // }
//                         if(phase == 1){
//                             for(End neighbor:r.scheduledRequest.to.getPeers()){
//                                 int priority = INF;
//                                 if(QUEUEPREDICTMODE){
//                                     priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(r.scheduledRequest.to.getNodeID(), neighbor.getNodeID(), 2));
//                                 }
//                                 ScheduledRequest NewSCHEDULEDREQUEST = new ScheduledRequest((r.scheduledRequest.to), neighbor, 2, -1);
//                                 NextPhaseQueue.add(new Request((r.scheduledRequest.to), neighbor, 2, DATA_SIZE_P, r.completeTime , -1, AbstractRoutingTable.getDistance(r.scheduledRequest.to, neighbor),
//                                         NewSCHEDULEDREQUEST,priority));
//                                 RequestNum++;
//                             }
//                         }else if(phase == 2){
//                             VoteCountP.put(r.scheduledRequest.to.getNodeID(), VoteCountP.get(r.scheduledRequest.to.getNodeID())+1 );
//                             VoteP.get(r.scheduledRequest.to.getNodeID()).add(r.completeTime);
//                             if(VoteCountP.get(r.scheduledRequest.to.getNodeID()) == NUM_OF_NODES - 2){// TODO 无法仿真总节点小于等于4的情况，因为没考虑主节点收够
//                                 Collections.sort(VoteP.get(r.scheduledRequest.to.getNodeID()));
//                                 int StartTime = VoteP.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2-1)-1);//VoteP的值是list所以要减一才能获得对应索引的值 收到2f-1个即可
//                                 int L = 1;
//                                 if(r.scheduledRequest.to.getNodeID() == L){
//                                     StartTime = VoteP.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);//主节点收到2f个
//                                 }
//                                 // System.out.println(StartTime);
//                                 // System.out.println(VoteP.get(r.scheduledRequest.to.getNodeID()));
//                                 for(End neighbor:r.scheduledRequest.to.getPeers()){
//                                     int priority = INF;
//                                     if(QUEUEPREDICTMODE){
//                                         priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(r.scheduledRequest.to.getNodeID(), neighbor.getNodeID(), 3));
//                                     }
//                                     NextPhaseQueue.add(new Request((r.scheduledRequest.to), neighbor, 3,DATA_SIZE_C,StartTime, -1, AbstractRoutingTable.getDistance(r.scheduledRequest.to, neighbor),
//                                                 new ScheduledRequest((r.scheduledRequest.to), neighbor, 3, -1), priority));
//                                     RequestNum++;
//                                 }
//                             }
//                         }else if(phase == 3){
//                             VoteCountC.put(r.scheduledRequest.to.getNodeID(), VoteCountC.get(r.scheduledRequest.to.getNodeID())+1 );
//                             VoteC.get(r.scheduledRequest.to.getNodeID()).add(r.completeTime);
//
//                             if(VoteCountC.get(r.scheduledRequest.to.getNodeID()) == NUM_OF_NODES - 1){
//                                 Collections.sort(VoteC.get(r.scheduledRequest.to.getNodeID()));
//                                 int PreTime = VoteC.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);// 收到2f个即可
//                                 CONSENSUS_PRE_TEXT_FILE.println("consensus Time Predicted:" + PreTime);
//                                 BlockPreTimeList.add(PreTime);
//                                 if(BlockPreTimeList.size() == NUM_OF_NODES){
//                                     Collections.sort(BlockPreTimeList);
//                                     int BlockPreTime = BlockPreTimeList.get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))+1)-1);// 收到f+1个即可
//                                     CONSENSUS_PRE_TEXT_FILE.println("Block consensus Time Predicted:" + BlockPreTime);
//                                     PreDictTime = BlockPreTime;
//                                     CONSENSUS_PRE_TEXT_FILE.flush();
//                                 }
//
//                             }
//                         }
//                         if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("Phase:"+ r.scheduledRequest.phase +"From:" + r.scheduledRequest.from.getNodeID() + "EndID: "+ nextNextDevID+ "occupationCycle:" + r.completeTime/PROCESSCYCLE);
//                         if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("firstHopDDL:"+ firstHopDDL +"CYCLE:" + (occupationCycles.keySet().size()-1)*CYCLE + "distanceGraph: "+ getDistance(prevNextDevID, nextNextDevID));
//                         if(phase == 2){
//                             r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,r.completeTime/PROCESSCYCLE);
//                         }
//                         else{
//                             r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,r.completeTime/PROCESSCYCLE);
//                         }
//                         // System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.completeTime + " nextNextDevID:" + nextNextDevID);
//
//                         break;
//                     }
//                     if(NUM_OF_NODES < 60){
//                         if(time_shift > (2 * CYCLE) && ToleranceQueueLen==(int)(0.6*PORTQUEUELENGTHLIMIT)){
//                             time_shift = 0;
//                             ToleranceQueueLen = (int)(0.8*PORTQUEUELENGTHLIMIT);
//                             // System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceQueueLen);
//                         }
//                         if(time_shift > (3 * CYCLE) && ToleranceQueueLen==(int)(0.8*PORTQUEUELENGTHLIMIT)){
//                             time_shift = 1 * CYCLE;
//                             ToleranceQueueLen = (int)(0.9*PORTQUEUELENGTHLIMIT);
//                             // System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceQueueLen);
//                         }
//                     }
//                     if(time_shift > (1 * CYCLE)){
//                         OverTimeRequests.add(r);
//                     }
//
//                     // if(time_shift > (5.0 * CYCLE) && ToleranceQueueLen==(int)(0.8*PORTQUEUELENGTHLIMIT)){
//                     //     ToleranceQueueLen = PORTQUEUELENGTHLIMIT;
//                     //     System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceQueueLen);
//                     // }
//                     if(time_shift>MAXTIMESHIFT){
//                         MAXTIMESHIFT = time_shift;
//                     }
//                     if(time_shift > MAXTIME){
//                         System.out.println("Error time_shift Out of Limit");
//                     }
//                 }
//             }
//             System.out.println("Phase:"+phase+"MAXTIMESHIFT："+MAXTIMESHIFT);
//             return true;
//         }
//         return false;
//     }
//     public static boolean DeterminePhaseWithoutSchedule(PriorityQueue<Request> PhaseQueue, PriorityQueue<Request> NextPhaseQueue, int MAXTIME,int phase){
//         PriorityQueue<Request> CopyPhaseQueue = new PriorityQueue<>();
//         CopyPhaseQueue.addAll(PhaseQueue);
//         Request r;
//         List<Integer> BlockPreTimeList = new ArrayList<>();
//         Map<Integer, Integer> occupationCycles = new HashMap<>();// 网络设备处理器空闲占用周期 NetDevID-Cycles
//
//         while(CopyPhaseQueue.isEmpty() == false) {
//             r = CopyPhaseQueue.remove();
//             occupationCycles.clear();
//             int theCycleProcess;// 节点处理的小周期
//             int nextNextDevID = r.scheduledRequest.from.getNodeID();// 当前检查资源的设备ID
//             int prevNextDevID = r.scheduledRequest.from.getNodeID();// 当前检查资源的设备上游设备ID
//             int preDDL = 0;
//             int NetDevNum = 0;// 经过交换机的数量
//             int firstHopDDL = 0;// 首跳接收后的转发时间，第二跳开始的时间
//             nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//             preDDL = (r.startTime + PROCESSVOTETRADEOFF + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH));//下一节点接收的时间
//             theCycleProcess = getProcessCycle(preDDL);
//             while (NODE_MAP.get(nextNextDevID).identify()!="End"){//未安排完成，继续安排
//                 if(NetDevNum == 0){firstHopDDL = getNextCycleTime(theCycleProcess*PROCESSCYCLE);}
//                 NetDevNum ++;
//                 r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,theCycleProcess);
//                 prevNextDevID = nextNextDevID;
//                 nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
//                 // //TODO InputQueueDelay 局部变量化
//                 // InputQueueDelay = QUEUEMESSAGESCHEDULED.get(r.phase).get(r.from.getNodeID()).get(r.to.getNodeID()).get(nextNextDevID).toNumber();
//                 //  NETDEVOUTPUTDELAY
//                 preDDL = getNextCycleTime(InputQueueDelay) + (r.dataSize / RESERVED_BANDWIDTH)+ OutputQueueDelay + getDistance(prevNextDevID, nextNextDevID) + (r.dataSize / RESERVED_BANDWIDTH);
//                 theCycleProcess = getProcessCycle(preDDL);
//                 occupationCycles.put(nextNextDevID, preDDL);
//
//             }
//             //安排完成
//             r.scheduledRequest.schduledTime = r.startTime;
//             r.completeTime = firstHopDDL + (occupationCycles.keySet().size()-1)*CYCLE+ OutputQueueDelay + getDistance(prevNextDevID, nextNextDevID);
//             ScheduledRequestQueue.add(r.scheduledRequest);
//             r.scheduledRequest.NetDevScheduleCycle.put(nextNextDevID,r.completeTime/PROCESSCYCLE);
//             System.out.println("From:"+ r.scheduledRequest.from.getNodeID() + "To:"+ r.scheduledRequest.to.getNodeID() + "Scheduling:" + r.scheduledRequest.schduledTime + " startTime:" + r.startTime);
//             if(phase == 1){
//                 for(End neighbor:r.scheduledRequest.to.getPeers()){
//                     ScheduledRequest NewSCHEDULEDREQUEST = new ScheduledRequest((r.scheduledRequest.to), neighbor, 2, -1);
//                     NextPhaseQueue.add(new Request((r.scheduledRequest.to), neighbor, 2,DATA_SIZE_P, r.completeTime , -1, AbstractRoutingTable.getDistance(r.scheduledRequest.to, neighbor),
//                             NewSCHEDULEDREQUEST));
//                     RequestNum++;
//                 }
//             }else if(phase == 2){// TODO 不是顺序三分之二
//                 VoteCountP.put(r.scheduledRequest.to.getNodeID(), VoteCountP.get(r.scheduledRequest.to.getNodeID())+1 );
//                 VoteP.get(r.scheduledRequest.to.getNodeID()).add(r.completeTime);
//                 if((r.scheduledRequest.to.getNodeID() == 1 && VoteCountP.get(r.scheduledRequest.to.getNodeID()) == NUM_OF_NODES - 1)||
//                         (r.scheduledRequest.to.getNodeID() != 1 && VoteCountP.get(r.scheduledRequest.to.getNodeID()) == NUM_OF_NODES - 2)){
//                     Collections.sort(VoteP.get(r.scheduledRequest.to.getNodeID()));
//                     int StartTime;
//                     if(r.scheduledRequest.to.getNodeID() == L){
//                         StartTime = VoteP.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);//2f
//                     }else{
//                         StartTime = VoteP.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2-1)-1);//2f-1
//                     }
//                     if(ENABLE_SCHEDULED_PHASE)DEBUGGER_TEXT_FILE.println("TO:"+r.scheduledRequest.to.getNodeID()+"phase2 end Time Predicted:" + StartTime);
//                     // System.out.println(StartTime);
//                     // System.out.println(VoteP.get(r.scheduledRequest.to.getNodeID()));
//                     for(End neighbor:r.scheduledRequest.to.getPeers()){
//                         NextPhaseQueue.add(new Request((r.scheduledRequest.to), neighbor, 3,DATA_SIZE_C,StartTime, -1, AbstractRoutingTable.getDistance(r.scheduledRequest.to, neighbor),
//                                 new ScheduledRequest((r.scheduledRequest.to), neighbor, 3, -1)));
//                         RequestNum++;
//                     }
//                 }
//             }else if(phase == 3){
//                 // TODO 2/3
//                 VoteCountC.put(r.scheduledRequest.to.getNodeID(), VoteCountC.get(r.scheduledRequest.to.getNodeID())+1 );
//                 VoteC.get(r.scheduledRequest.to.getNodeID()).add(r.completeTime);
//
//                 if(VoteCountC.get(r.scheduledRequest.to.getNodeID()) == NUM_OF_NODES - 1){
//                     Collections.sort(VoteC.get(r.scheduledRequest.to.getNodeID()));
//                     int PreTime = VoteC.get(r.scheduledRequest.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);//2f
//                     CONSENSUS_PRE_TEXT_FILE.println("consensus Time Predicted:" + PreTime);
//                     if(ENABLE_SCHEDULED_PHASE)DEBUGGER_TEXT_FILE.println("TO:"+r.scheduledRequest.to.getNodeID()+"phase3 end Predicted:" + PreTime);
//                     BlockPreTimeList.add(PreTime);
//                     if(BlockPreTimeList.size() == NUM_OF_NODES){
//                         Collections.sort(BlockPreTimeList);
//                         BlockPreTime = BlockPreTimeList.get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))+1)-1);//f+1
//                         CONSENSUS_PRE_TEXT_FILE.println("Block consensus Time Predicted:" + BlockPreTime);
//                         CONSENSUS_PRE_TEXT_FILE.flush();
//                     }
//
//                 }
//             }
//             DEBUGGER_TEXT_FILE.flush();
//         }
//         return true;
//     }
//     public static int getNextCycleTime(int time){
//         return getCycle(time)*CYCLE;
//         // return time;
//     }
//     public static int Time2EndTransmissionCycle(int time){
//         return time/MAKEVOTEPROCESSDURATION + 1;// 0-Cycle is Cycle One
//     }
//     public static int EndTransmissionCycle2Time(int Cycle) {
//         return Cycle * MAKEVOTEPROCESSDURATION;
//     }
//     public static int getCycle(int Time){
//         return Time/CYCLE + 1;// 0-Cycle is Cycle One
//
//     }
//     public static int getProcessCycle(int Time){
//         return Time/PROCESSCYCLE + 1;// 0-Cycle is Cycle One
//
//     }
//     public static int calculateStartTime(Request r, int proceeShift, int time_shift, int prevNextDevID, int nextNextDevID){
//         return  (r.startTime + PROCESSVOTETRADEOFF + EndTransmissionCycle2Time(proceeShift) + time_shift
//                 + getDistance(prevNextDevID, nextNextDevID)
//                 + (r.dataSize / RESERVED_BANDWIDTH));//下一节点接收的时间
//     }
//     public static void printNetDevProcessCapacity(){
//         // 通过迭代器按升序输出键值对
//         try {
//             PrintWriter NETDEVPROCESSCAPACITY_TEXT_FILE = new PrintWriter(
//                     new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./netdevprocesscapacity%d.json",SimulationEpoch))))));
//             for(NetDev dev:SIMULATED_NET_DEVS){
//                 for (Map.Entry<Integer, Map<Integer, Integer>> PortEntry : NetDevProcessCapacity.get(dev.getNodeID()).entrySet()) {
//                     for (Map.Entry<Integer, Integer> CycleEntry : PortEntry.getValue().entrySet()) {
//                         NETDEVPROCESSCAPACITY_TEXT_FILE.println(dev.getNodeID() + ": " + PortEntry.getKey() + ": " + CycleEntry.getKey() + ": " + CycleEntry.getValue());
//                     }
//                 }
//             }
//             NETDEVPROCESSCAPACITY_TEXT_FILE.flush();
//             NETDEVPROCESSCAPACITY_TEXT_FILE.close();
//         } catch (IOException e) {
//             throw new RuntimeException(e);
//         }
//
//     }
//     public static boolean checkQueueAvailable(int nextNextDevID, int FromPortNum, int theCycleProcess, int ToleranceQueueLen){
//         int queueNum = NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).getOrDefault(theCycleProcess, 0);
//         int queueCycleShift = 0;
//         boolean processStatus = false;
//         while(queueNum >= 0 || processStatus == false){
//             if(NetDevProcessStatus.get(nextNextDevID).contains(theCycleProcess + queueCycleShift)){
//                 if(NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).containsKey(theCycleProcess + queueCycleShift)){
//                     if(!(NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).get(theCycleProcess + queueCycleShift) < ToleranceQueueLen)){
//                         return false;
//                     }
//                 }
//             }
//             else{
//                 processStatus = true;
//             }
//             queueNum--;
//             queueCycleShift++;
//             if(queueCycleShift > QUEUESHIFTLIMIT){
//                 return false;
//             }
//             if(queueCycleShift > MAXQUEUESHIFT){
//                 MAXQUEUESHIFT = queueCycleShift;
//             }
//         }
//         return true;
//     }
//     public static int[] findMin(int[][] Dij1, int[][] Dij2, int[][] Dij3){
//         int[] result = {0,0,0};
//
//         int selI = 0;
//         int selJ = 0;
//         int Round = 0;
//         int MinDelay = MaxDelay;
//         int NODE = distanceGraph[0].length;
//
//         for(int i = 0; i < NODE; i++) {
//             for(int j = 0; j < NODE; j++) {
//                 if (Dij1[i][j] < MaxDelay && (Dij1[i][j]<MinDelay)){//当前值合法，且当前值更小
//                     MinDelay = Dij1[i][j];
//                     selI = i;
//                     selJ = j;
//                     Round = 1;
//                 }
//             }
//         }
//
//         for(int i = 0; i < NODE; i++) {
//             for(int j = 0; j < NODE; j++) {
//                 if (Dij2[i][j] < MaxDelay && (Dij2[i][j]<MinDelay)){
//                     MinDelay = Dij2[i][j];
//                     selI = i;
//                     selJ = j;
//                     Round = 2;
//                 }
//             }
//         }
//
//         for(int i = 0; i < NODE; i++) {
//             for(int j = 0; j < NODE; j++) {
//                 if (Dij3[i][j] < MaxDelay && (Dij3[i][j]<MinDelay)){
//                     MinDelay = Dij3[i][j];
//                     selI = i;
//                     selJ = j;
//                     Round = 3;
//                 }
//             }
//         }
//         result[0]=selI;
//         result[1]=selJ;
//         result[2]=Round;
//
//         return result;
//
//     }
//     public static int find23(int[][] distanceGraph, int selJ){
//         int NODE = distanceGraph[0].length;
//         int[][] tempDij = transpose(distanceGraph);
//         int[] sortNumbers = tempDij[selJ];
//
//         Arrays.sort(sortNumbers);
//         //fmt.Println(sortNumbers)
//
//         return sortNumbers[(int) Math.floor((double)NODE/3*2)]; //Indeed (NODE/3*2)+1
//
//     }
//     // creating a function to find transpose
//     public static int[][] transpose(int[][] originalArray){
//         int NODE = distanceGraph[0].length;
//         int[][] transposedArray = new int[NODE][NODE];
//
//         // 遍历原数组并赋值给转置数组
//         for (int i = 0; i < NODE; i++) {
//             for (int j = 0; j < NODE; j++) {
//                 transposedArray[j][i] = originalArray[i][j];
//             }
//         }
//         return transposedArray;
//     }
//
// }
// // public static long checkOneAndScheduled(Request currRequest){
// //     // currRegion.Value.endTime - (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay) > currRequest.startTime
// //     int scheduledCycle = getCycle((currRequest.startTime + (currRequest.dataSize / RESERVED_BANDWIDTH + PROPGATIONJITTER + currRequest.delay)));
// //     if(NetDevCapacity.get(1).containsKey(scheduledCycle)){
// //         if(NetDevCapacity.get(1).get(scheduledCycle)<LIMIT){
// //             NetDevCapacity.get(1).put(scheduledCycle, NetDevCapacity.get(1).get(scheduledCycle)+1);
// //             return scheduledCycle*CYCLE;
// //         }else{
// //             System.out.println("NetDevCapacity.get(1).get(scheduledCycle)>LIMIT");
// //             return -1;
// //         }
// //     }
// //     else {
// //         NetDevCapacity.get(1).put(scheduledCycle,1);
// //         return scheduledCycle*CYCLE;
// //     }
// // }