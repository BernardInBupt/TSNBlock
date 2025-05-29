package simblock.math.ScheduleAlgorithms;

import simblock.math.HeuristicAlgorithms.messageFlow;
import simblock.node.node.End;
import simblock.node.node.NetDev;
import simblock.node.routing.NetDevCoreTable;

import java.io.*;
import java.util.*;

import static simblock.math.AlgorithmTimePrediction.QueueingLengthPrediction.QUEUEMESSAGESCHEDULED;
import static simblock.math.HeuristicAlgorithms.solution.currentSolution_ForSchedule;
import static simblock.math.ScheduleAlgorithms.SMR3SchedulingWithQueue.DeterminePBFTRequestWithoutSchedule;
import static simblock.node.node.End.messageScheduled;
import static simblock.node.node.Node.NODE_MAP;
import static simblock.node.routing.AbstractRoutingTable.*;
import static simblock.node.task.AbstractMessageTask.getNextRouteNodeID;
import static simblock.settings.SimulationConfiguration.*;
import static simblock.settings.SimulationConfiguration.L;
import static simblock.simulator.Main.*;
import static simblock.simulator.Simulator.*;

// 忽略输入的排队时间存在互信息问题：先安排的晚到数据包可能会抢不到后安排的早到数据包分配的处理资源，导致排队时间异常
// TODO 输出的排队时间，完成输入服务的数据包怎么确定输出队列的排队时间。 - OccupationCycle记忆
// https://blog.csdn.net/weixin_51326478/article/details/134130795 java常见的8种数据结构
public class SMR3SchedulingNoQueue {
    private static final int MaxDelay = INF;   //
    private static final int PROCESSCYCLE = NETDEVPROCESSDURATION;
    private static final int RESERVED_BANDWIDTH = BANDWIDTH;//125*1024*1024;
    public static final int startTime = 0;// 起始时间戳
    public static int PreDictTime = 0;
    private static int MAXQUEUESHIFT = 0 ;
    private static int RequestNum = 0 ;
    private static int QUEUESHIFTLIMIT = 200;
    public static boolean FirstFlag = true;
    public static int LeastScheduleTime = 0;// *折返调度的推进时间* TimeFeet

    private static final Map<Integer, Integer> EndTransmissionStatus = new HashMap<Integer, Integer>();// 终端网卡发送使用情况ID-TimeFeet
    private static final Map<Integer, Integer> EndEaliestTransTime = new HashMap<Integer, Integer>();// 终端最早发送时间ID-Time
    private static int EaliestEndTransTime = 0;
    private static final Map<Integer, Map<Integer, Map<Integer, Integer>>> NetDevDequeueCycle = new HashMap<Integer, Map<Integer, Map<Integer, Integer>>>();// 网络设备进入发送队列的周期ID-PortToNode-ProcessCycle-Len
    private static final Map<Integer, Map<Integer, Integer>> NetDevProcessStatus = new HashMap<Integer, Map<Integer, Integer>>();// 网络设备处理器空闲情况ID-Cycles-NETDEVPROCESSTHREAD
    private static final Map<Integer,Integer> VoteCountP = new HashMap<>();//
    private static final Map<Integer,Integer> VoteCountC = new HashMap<>();//
    private static final Map<Integer,List<Integer>> VoteC = new HashMap<>();//
    private static final Map<Integer,List<Integer>> VoteP = new HashMap<>();//
    private static final Map<Integer,Map<Integer,Integer>> NetDevArrivalMap = new HashMap<>();//记录抵达数，推算队列长度ID-Cycle-Num
    // PhaseQueue => ToScheduleRequests  => SchedulingRequests
    // private static final PriorityQueue<SendingRequest> ToSendRequests = new PriorityQueue<>();// 将从端点发送的发送请求
    private static final Map<Integer, PriorityQueue<Request>> PhaseQueue = new HashMap<>();// 将从端点发送的发送请求 NodeID - Queue
    private static final PriorityQueue<SchedulingRequest> ToScheduleRequests = new PriorityQueue<>();// 还没调度的请求
    private static final PriorityQueue<SchedulingRequest> SchedulingRequests = new PriorityQueue<>();// 正在安排调度的请求


    private static final Queue<Request> ScheduledRequestQueue = new LinkedList<>();
    private static final Set<Request> OverTimeRequests = new HashSet<>();// 记录time shift过长的节点

    // public static int InputQueueDelay = 500;// (弃用)QUEUESHIFTLIMIT 2000 + QueLen 500
    // public static int InputQueuePreDict = -1;// 预测算法的排队时间预测
    // TODO
    public static final int  OutputQueueDelay = 5;//
    public static int BlockPreTime = 0;// 调度是预测的共识时间
    public static class Request implements Comparable<Request>,Cloneable { //Request
        public int dataSize;
        public int startTime;
        public int completeTime;
        public int delay;
        public End from;
        public End to;
        public int phase;
        public int priority = INF;
        public int TotalFragment = 1;
        public Request FragmentSource = this;
        private int scheduledTime = -1;
        public int FragmentNo = 1;// MTU No
        public int time_shift = 0;
        public Map<Integer, Integer> NetDevScheduleCycle = new HashMap<Integer, Integer>();// 预计离开设备的时间NetDev Cycle
        private SchedulingRequest schedulingRequest = null;
        public Request(End from, End to, int phase,int dataSize, int startTime, Integer completeTime, int delay) {
            this.from = from;
            this.to = to;
            this.phase = phase;
            this.dataSize = dataSize;
            this.startTime = startTime;
            this.completeTime = completeTime;
            this.delay = delay;
        }
        public Request(End from, End to, int phase,int dataSize, int startTime, Integer completeTime, int delay, int priority) {
            this.from = from;
            this.to = to;
            this.phase = phase;
            this.dataSize = dataSize;
            this.startTime = startTime;
            this.completeTime = completeTime;
            this.delay = delay;
            this.priority = priority;
        }

        public void SetScheduleTime(int schduledTime){
            this.scheduledTime = schduledTime;
        }
        public void SetSchedulingRequest(SchedulingRequest schedulingRequest){
            this.schedulingRequest = schedulingRequest;
        }

        public String toString() {
            return "Request{" +
                    "dataSize=" + dataSize +
                    ", startTime='" + startTime + '\''  +
                    ", completeTime='" + completeTime + '\'' +
                    '}';
        }
        /**
         * Compares the two Block Height.
         */
        @Override
        public int compareTo(Request o) {// 没有优先级时比起始时间
            if(this.priority == INF && o.priority == INF){
                return (this.startTime - o.startTime);
            }
            else {// 有优先级比优先级
                if(this.priority == o.priority){
                    return (this.startTime - o.startTime);// 分片也要比
                }else{
                    return (this.priority - o.priority);
                }
            }
        }
        @Override
        public Request clone() {
            try {
                Request cloned = (Request) super.clone();
                return cloned;
            } catch (CloneNotSupportedException e) {
                throw new AssertionError();
            }
        }
    }
    public static class SchedulingRequest implements Comparable<SchedulingRequest> { //Request
        public Request request;
        public int FinishedTime = INF;
        public int TimePoint;
        public int thisNodeID;
        public int preNodeID;
        public int NodeTransQueueDelay;
        public int theArrivalTimeNoOutput = -1;
        public int SendEndQueueTime = 0;
        public Map<Integer, Integer> theCycleArrivalMap = new HashMap<>();//NetDev-Cycle
        public int firstHopDDL;
        Map<Integer, Integer> occupationCycles = new HashMap<>();// 涉及网络设备处理器空闲占用周期 NetDevID-Cycles
        public SchedulingRequest(Request r) {
            this.request = r;
            this.TimePoint = r.startTime;
            this.preNodeID = r.from.getNodeID();
            this.thisNodeID = getNextRouteNodeID(r.from.getNodeID(),r.to.getNodeID());
            r.SetSchedulingRequest(this);
        }
        public SchedulingRequest(Request r, int theCycleArrival, int NodeTransQueueDelay) {
            this.request = r;
            this.TimePoint = r.startTime;
            this.preNodeID = r.from.getNodeID();
            this.thisNodeID = getNextRouteNodeID(r.from.getNodeID(),r.to.getNodeID());
            r.SetSchedulingRequest(this);
            this.NodeTransQueueDelay = NodeTransQueueDelay;
            // int TransCycle = this.request.startTime + this.time_shift + this.NodeTransQueueDelay;
            // EndTransmissionStatus.get(this.request.from.getNodeID()).add(Time2EndTransmissionCycle(TransCycle));
            this.theCycleArrivalMap.put(this.thisNodeID, theCycleArrival);
        }
        public void DetermineOutputQueueDelay() {
            int NextNodePortID = ((NetDevCoreTable) NODE_MAP.get(this.preNodeID).getRoutingTable()).nodeMacPortMap.get(thisNodeID);
            int Len = 0;
            int EndCycle = this.occupationCycles.get(this.preNodeID);
            int StartCycle = getProcessCycle(getNextCycleTime(EndCycle*PROCESSCYCLE));
            // 计算输出排列队长
            while(StartCycle <= EndCycle){
                Len += NetDevDequeueCycle.get(this.preNodeID).get(NextNodePortID).get(StartCycle);
                StartCycle += PROCESSCYCLE;
            }
            int theCycleArrival;
            int OutputQueueTime = Len*NetDevMTUTransmissionDelay + QueueProcessGuardTime_S;
            if(NODE_MAP.get(this.thisNodeID).identify() == "NetDev"){
                theCycleArrival = getProcessCycle(this.theArrivalTimeNoOutput + OutputQueueTime);
                this.TimePoint = this.theArrivalTimeNoOutput + OutputQueueTime;
                this.request.NetDevScheduleCycle.put(this.preNodeID, EndCycle + OutputQueueTime/PROCESSCYCLE);// 预测的离开时间
            }else{
                theCycleArrival = getProcessCycle(this.theArrivalTimeNoOutput + OutputQueueTime);
                this.TimePoint = this.theArrivalTimeNoOutput + OutputQueueTime;
                this.request.NetDevScheduleCycle.put(this.preNodeID, EndCycle + OutputQueueTime/PROCESSCYCLE);// 预测的离开时间
            }

            this.theCycleArrivalMap.put(this.thisNodeID, theCycleArrival);
        }
        /**
         *
         */
        @Override
        public int compareTo(SchedulingRequest o) {//
            if(this.TimePoint == o.TimePoint){
                if(this.request.priority == o.request.priority){
                    return (this.request.FragmentNo - o.request.FragmentNo);// 三级序列
                }
                else{
                    return (this.request.priority - o.request.priority);// 二级优先
                }
            }
            else{
                return (this.TimePoint - o.TimePoint);// 一级时间
            }


        }
    }
    // 一旦传输是连续No传输
    public static class SendingRequest implements Comparable<SendingRequest> { //Request
        public Request request;
        public SendingRequest(Request r) {
            this.request = r;
        }
        /**
         *
         */
        @Override
        public int compareTo(SendingRequest o) {//
            return (this.request.priority - o.request.priority);// 二级时间
        }
        // public static SendingRequest findSendingRequestByRequest(Request newRequest) {
        //     // 遍历 PriorityQueue 中的所有 SendingRequest 对象
        //     for (SendingRequest sr : ToSendRequests) {
        //         // 获取当前 SendingRequest 对象的 request 成员
        //         Request currentRequest = sr.request;
        //
        //         // 检查 currentRequest 是否等于传入的 newRequest
        //         // 注意：这里使用 .equals() 而不是 ==，因为要比较对象的内容
        //         if (currentRequest != null && currentRequest.equals(newRequest)) {
        //             return sr; // 找到了匹配的 SendingRequest 对象，立即返回
        //         }
        //         // 也可以处理两个都是null的情况，取决于业务逻辑
        //         // else if (currentRequest == null && newRequest == null) {
        //         //     return sr;
        //         // }
        //     }
        //     return null; // 遍历完所有元素，没有找到匹配的对象，返回 null
        // }
    }
    public static void initialMap(){
        // 初始化Map
        for(NetDev dev:SIMULATED_NET_DEVS){
            if(QUEUENETDEVMODE == "PRIVATE"){
                System.out.println("Error Unsupport Private QUEUENETDEVMODE");
            }else if (QUEUENETDEVMODE == "SINGLE"){// 多口改为"0"
                NetDevProcessStatus.put(dev.getNodeID(), new HashMap<>());
                NetDevDequeueCycle.put(dev.getNodeID(), new HashMap<>());
                NetDevArrivalMap.put(dev.getNodeID(), new TreeMap<>());
                for(int QueueIndex : ((NetDevCoreTable) dev.getRoutingTable()).nodeMacPortMap.values()){
                    NetDevDequeueCycle.get(dev.getNodeID()).put(QueueIndex, new TreeMap<>());
                }
            }
        }
        for(End end:SIMULATED_ENDS){
            EndTransmissionStatus.put(end.getNodeID(), 0);
            EndEaliestTransTime.put(end.getNodeID(), INF);
            PhaseQueue.put(end.getNodeID(), new PriorityQueue<>());
            VoteCountP.put(end.getNodeID() ,0);
            VoteCountC.put(end.getNodeID() ,0);
            VoteP.put(end.getNodeID() ,new ArrayList<>());
            VoteC.put(end.getNodeID() ,new ArrayList<>());
        }
    }
    public static void clearMap(){
        // 清空Map
        NetDevProcessStatus.clear();
        NetDevDequeueCycle.clear();
        EndTransmissionStatus.clear();
        EndEaliestTransTime.clear();
        VoteCountP.clear();
        VoteCountC.clear();
        VoteP.clear();
        VoteC.clear();
        NetDevArrivalMap.clear();
        ScheduledRequestQueue.clear();
        OverTimeRequests.clear();
        PhaseQueue.clear();
        SchedulingRequests.clear();
        EaliestEndTransTime = 0;
        LeastScheduleTime = 0;
        // ToSendRequests.clear();
    }
    public static int ScheduleMain(int MAXTIME, boolean scheduleFlag) {
        clearMap();
        initialMap();
        RequestNum = 0;
        MAXQUEUESHIFT = 0 ;
        if(scheduleFlag){
            DeterminePBFTRequest(MAXTIME);
        }else{
            DeterminePBFTRequestWithoutSchedule(MAXTIME);
        }
        System.out.println("OverTimeRequests.Size:" + OverTimeRequests.size());
        return PreDictTime;
    }



    // TODO 优化N方的遍历方法
    public static void DeterminePBFTRequest(int MAXTIME) {
        if(QUEUEPREDICTMODE) {
            DEBUGGER_TEXT_FILE.println("Solution:" + currentSolution_ForSchedule.MessageList);
            DEBUGGER_TEXT_FILE.flush();
        }

        boolean CycleFlag;
        do {
            // *关键代码* //
            CycleFlag = DeterminePBFTPhase(MAXTIME);

            if (!CycleFlag) {
                CYCLE += 100;
                System.out.println("CYCLE Too Small: " + CYCLE);
                MAXQUEUESHIFT = 0;
                RequestNum = 0;
                clearMap();
                initialMap();
            }
        } while (!CycleFlag);
        printNETDEVPROCESSSTATUS();
        // 给调度指令赋值
        for (Request Sr: ScheduledRequestQueue) {
            if(Sr.FragmentNo==1){
                messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(Sr.from.getNodeID(), Sr.scheduledTime);
                System.out.println("Phase: " + Sr.phase + " From: " + Sr.from.getNodeID() + " To: " + Sr.to.getNodeID() + " scheduleTime: " + Sr.scheduledTime);
                for (Map.Entry<Integer, Integer> NetDevEntry : Sr.NetDevScheduleCycle.entrySet()) {
                    messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(NetDevEntry.getKey(), NetDevEntry.getValue()*PROCESSCYCLE);
                }
            }
        }
        System.out.println("RequestNum:" + RequestNum);
        System.out.println("MAXQUEUESHIFT:" + MAXQUEUESHIFT);
    }
    public static boolean DeterminePBFTPhase(int MAXTIME){
        Map<Request,Set<Integer>> TransmittingRequests = new HashMap<>();
        Map<Integer, Integer> occupationCycles = new HashMap<>();// 涉及网络设备处理器空闲占用周期 NetDevID-Cycles

        for(int j = 1; j < NUM_OF_NODES; j++) {
            int priority = INF;
            if(QUEUEPREDICTMODE){
                priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(L+1, j+1, 1));
            }
            Request NewREQUEST = new Request(((End) NODE_MAP.get(L)),((End) NODE_MAP.get(j+1)),1,DATA_SIZE_PP, startTime, -1, distanceGraph[L][j],
                    priority);
            PhaseQueue.get(L).add(NewREQUEST);
        }
        EndEaliestTransTime.put(L, 0);
        EaliestEndTransTime = 0;
        // 主节点有空闲带宽可以发送
        ChechNextTransRequestWithTrans();
        // 初始化TSR和SR队列
        ReSetToScheduleRequests();
        if(QUEUENETDEVMODE == "SINGLE") {
            int MAXTIMESHIFT = 0 ;// 用于调试，记录最大的偏置
            int ToleranceProcessLen = (int)(ToleranceProcessFactor*NETDEVPROCESSTHREAD);//每个时隙保留多少处理容量
            int finalOutputDelay = 0;// 末跳输出排队时间

            // 记录预测时间
            List<Integer> BlockPreTimeList = new ArrayList<>();

            // 初始化ScheduleRequests SR
            int preDDL = -1;//下一节点接收的时间
            int theCycleArrival = -1;
            // 一般不执行
            if(SchedulingRequests.isEmpty()){
                System.out.println("Error Empty SchedulingRequests A");
                Request r = PhaseQueue.get(L).peek();
                ChechNextTransRequestWithTrans();
            }
            SchedulingRequest sr = SchedulingRequests.peek();
			if (sr != null) {
				preDDL = calculateFirstArriveTime(sr.request, 0, 0 , sr.request.from.getNodeID(), getNextRouteNodeID(sr.request.from.getNodeID(),sr.request.to.getNodeID()));
                theCycleArrival = getProcessCycle(preDDL);
                // t*初始化
                LeastScheduleTime = sr.TimePoint;
                // 一般不执行
                // ChechNextTransRequestWithTrans();
            }
			else {
                System.out.println("Error Empty SchedulingRequests B");
            }
			// 初始化ToScheduleRequests 现在是 tsr+sr <= MTU*PhaseQueue
            // 初始化ToScheduleRequests TSR  tsr + sr = PhaseQueue
            // for(Request ts_r:PhaseQueue){
            //     SchedulingRequest tsr = new SchedulingRequest(ts_r);
            //     ts_r.SetSchedulingRequest(tsr);
            //     ToScheduleRequests.add(tsr);
            // }
            // *调度大循环* //
			do{
                while (true){//对一个time_shift遍历所有节点检查是否有空闲资源，没有资源则增加time_shift
                    // 第二种情况 确认排队时间
                    if(sr.theArrivalTimeNoOutput!=-1){
                        sr.DetermineOutputQueueDelay();
                        sr.theArrivalTimeNoOutput=-1;
                        sr = getRequestByPriority(sr, false);
                        break;
                    }
                    // 第一种情况 确认处理时间
                    int thisNodeID = sr.thisNodeID;
                    if(sr.theCycleArrivalMap.containsKey(thisNodeID)){
                        theCycleArrival = sr.theCycleArrivalMap.get(sr.thisNodeID);
                    }
                    else {
                        System.out.println("THE CYCLE ARRIVAL MAP NOT FOUND");
                    }
                    if (NODE_MAP.get(thisNodeID).identify()!="End"){//未安排完成，继续安排
                        int occupationCycle = -1;
                        if(!NetDevArrivalMap.get(thisNodeID).containsKey(theCycleArrival)){
                            NetDevArrivalMap.get(thisNodeID).put(theCycleArrival, 1);
                        }else{
                            NetDevArrivalMap.get(thisNodeID).compute(theCycleArrival, (k, originNum) -> originNum + 1);
                        }
                        occupationCycle = -1;// 预计占有的处理周期时隙
                        if(checkQueueAvailable(thisNodeID, theCycleArrival)){//(不需要检查排队资源)下一节点有空闲但需要排队的带宽资源，安排
                            int InputQueueDelay = 0;// 预测算法的排队时间预测值
                            int processCycleShift = 0;
                            // if(!FirstFlag&&QUEUEPREDICTMODE){// 首次运行没有预测，不适用与求出排队时间
                            //     InputQueueDelay = QUEUEMESSAGESCHEDULED.get(sr.request.phase).get(sr.request.from.getNodeID()).get(sr.request.to.getNodeID()).get(thisNodeID).toNumber();
                            //     processCycleShift = InputQueueDelay/PROCESSCYCLE;
                            // }
                            while(occupationCycle == -1){// 寻找空闲的处理资源
                                if(NetDevProcessStatus.get(thisNodeID).containsKey(theCycleArrival + processCycleShift)){
                                    if(NetDevProcessStatus.get(thisNodeID).get(theCycleArrival + processCycleShift)>ToleranceProcessLen){
                                        NetDevProcessStatus.get(thisNodeID).compute(theCycleArrival + processCycleShift, (k, originNum) -> originNum - 1);
                                        occupationCycle = theCycleArrival + processCycleShift;
                                    }else{
                                        processCycleShift++;
                                    }
                                }
                                else{
                                    occupationCycle = theCycleArrival + processCycleShift;
                                    // 赋值 最大值减一。无赋值就是最大值。
                                    NetDevProcessStatus.get(thisNodeID).put(theCycleArrival + processCycleShift, NETDEVPROCESSTHREAD-1);
                                    // 时隙偏置有上限 穷尽后，未完成 200μs
                                    if(processCycleShift > QUEUESHIFTLIMIT){
                                        System.out.println("Error QUEUESHIFTLIMIT is over");
                                        break;
                                    }
                                }
                                processCycleShift++;
                            }

                            if(occupationCycle == -1){//穷尽后，未完成该节点安排
                                System.out.println("Error: Unsuported Event");
                                // TODO 撤回队列占用情况
                                // 从头开始检查节点资源
                                sr.request.time_shift += processCycleShift;
                                int prevNextDevID = thisNodeID;// 过去指向现在
                                thisNodeID = getNextRouteNodeID(prevNextDevID,sr.request.to.getNodeID());// 现在更新到下一跳
                                preDDL = calculateFirstArriveTime(sr.request, sr.NodeTransQueueDelay, sr.request.time_shift, prevNextDevID, thisNodeID);//发送节点的下一节点接收的时间;
                                theCycleArrival = getProcessCycle(preDDL);
                                // for (Map.Entry<Integer, Integer> CycleEntry : occupationCycles.entrySet()) {
                                //     NetDevProcessStatus.get(CycleEntry.getKey()).remove(CycleEntry.getValue());
                                // }
                                // sr.occupationCycles.clear();
                            }
                            else{//完成一个节点安排
                                sr.occupationCycles.put(thisNodeID, occupationCycle);
                                if(sr.preNodeID == sr.request.from.getNodeID()){sr.firstHopDDL = getNextCycleTime(occupationCycle*PROCESSCYCLE);}
                                // 下一跳
                                int prevNextDevID = thisNodeID;// 过去指向现在
                                thisNodeID = getNextRouteNodeID(prevNextDevID,sr.request.to.getNodeID());// 现在更新到下一跳
                                sr.preNodeID = prevNextDevID;
                                sr.thisNodeID = thisNodeID;
                                int NextNodePortID = ((NetDevCoreTable) NODE_MAP.get(prevNextDevID).getRoutingTable()).nodeMacPortMap.get(thisNodeID);
                                NetDevDequeueCycle.get(prevNextDevID).get(NextNodePortID);
                                if(!NetDevDequeueCycle.get(prevNextDevID).get(NextNodePortID).containsKey(occupationCycle)){
                                    NetDevDequeueCycle.get(prevNextDevID).get(NextNodePortID).put(occupationCycle, 1);
                                }else{
                                    NetDevDequeueCycle.get(prevNextDevID).get(NextNodePortID).compute(occupationCycle, (k, originNum) -> originNum + 1);
                                }
                                // *关键语句* 下一个数据的接受时刻
                                int TransmissionDelay = EndMTUTransmissionDelay;// 终端传输
                                if(NODE_MAP.get(prevNextDevID).identify()!="NetDev" && NODE_MAP.get(thisNodeID).identify()!="NetDev"){// 网络设备汇聚数据
                                    TransmissionDelay = NetDevMTUTransmissionDelay;// 交换机间传输
                                }
                                // 完成该安排的时刻
                                sr.TimePoint = occupationCycle * PROCESSCYCLE;
                                // 完成该安排确定下个无排队的抵达时间
                                preDDL = getNextCycleTime(sr.TimePoint) + TransmissionDelay + getDistance(prevNextDevID, thisNodeID) + TransmissionDelay;
                                sr.theArrivalTimeNoOutput = preDDL;// 该值会在DetermineOutputQueueDelay()中确认：当
                                if(ENABLE_HOP_MEASURE)System.out.println("From:" + sr.request.from.getNodeID() + "To:" + sr.request.to.getNodeID() + "prevNextDevID: "+ prevNextDevID+ "occupationCycle:"+occupationCycle);
                                // ReAssign(LeastTime) 折返重定向sr
                                sr = getRequestByPriority(sr, false);
                                // *关键语句*
                            }
                        }
                    }
                    else{//安排完成
                        if(sr.request.FragmentNo==1) {
                            sr.request.SetScheduleTime(sr.request.startTime + sr.request.time_shift);
                        }
                        DEBUGGER_TEXT_FILE.println(" from:"+sr.request.from.getNodeID()+" to:"+sr.request.to.getNodeID()+" phase:"+sr.request.phase+" Time:"+sr.request.scheduledTime);
                        DEBUGGER_TEXT_FILE.flush();
                        sr.request.completeTime = sr.firstHopDDL + (sr.occupationCycles.keySet().size()-1)*CYCLE + finalOutputDelay + getDistance(sr.preNodeID, thisNodeID) + EndMTUTransmissionDelay;
                        sr.TimePoint = sr.request.completeTime;

                        // TODO 完全统计完数据包再分配数据包会破坏优先级，收够数据包就产生数据包会导致数据包延迟
                        // 如果采用优先级方案。没有产生的数据包轮空，直到轮空的数据包产生再抢占。(还是不对)
                        // 目前采用是完全统计完数据包再分配数据包
                        if(MTUMode){
                            // 统计数量
                            if(!TransmittingRequests.containsKey(sr.request.FragmentSource)){
                                Set<Integer> FragmentSet = new HashSet<>();
                                FragmentSet.add(sr.request.FragmentNo);
                                TransmittingRequests.put(sr.request.FragmentSource, FragmentSet);
                            }else{
                                TransmittingRequests.get(sr.request.FragmentSource).add(sr.request.FragmentNo);
                            }
                            // 触发完成接收事件
                            if(TransmittingRequests.get(sr.request.FragmentSource).size() == sr.request.TotalFragment){
                                TransmittingRequests.remove(sr.request.FragmentSource);
                                if(sr.request.phase == 1){
                                    for(End neighbor:sr.request.to.getPeers()){
                                        int priority = INF;
                                        if(QUEUEPREDICTMODE){
                                            priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(sr.request.to.getNodeID(), neighbor.getNodeID(), 2));
                                        }
                                        Request NewREQUEST = new Request((sr.request.to), neighbor, 2, DATA_SIZE_P, sr.request.completeTime , -1, distanceGraph_Node(sr.request.to, neighbor),priority);
                                        PhaseQueue.get(sr.request.to.getNodeID()).add(NewREQUEST);
                                        RequestNum++;
                                        ReSetEaliestTransTime(sr.request.to.getNodeID());
                                    }
                                }else if(sr.request.phase == 2){
                                    VoteCountP.put(sr.request.to.getNodeID(), VoteCountP.get(sr.request.to.getNodeID())+1 );
                                    VoteP.get(sr.request.to.getNodeID()).add(sr.request.completeTime);
                                    if(VoteCountP.get(sr.request.to.getNodeID()) == NUM_OF_NODES - 2){
                                        Collections.sort(VoteP.get(sr.request.to.getNodeID()));
                                        int StartTime = VoteP.get(sr.request.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2-1)-1);//VoteP的值是list所以要减一才能获得对应索引的值 收到2f-1个即可
                                        int L = 1;
                                        if(sr.request.to.getNodeID() == L){
                                            StartTime = VoteP.get(sr.request.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);//主节点收到2f个
                                        }
                                        for(End neighbor:sr.request.to.getPeers()){
                                            int priority = INF;
                                            if(QUEUEPREDICTMODE){
                                                priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(sr.request.to.getNodeID(), neighbor.getNodeID(), 3));
                                            }
                                            Request NewREQUEST = new Request((sr.request.to), neighbor, 3, DATA_SIZE_C, sr.request.completeTime , -1, distanceGraph_Node(sr.request.to, neighbor),
                                                    priority);
                                            PhaseQueue.get(sr.request.to.getNodeID()).add(NewREQUEST);
                                            RequestNum++;
                                            ReSetEaliestTransTime(sr.request.to.getNodeID());
                                        }
                                    }
                                }else if(sr.request.phase == 3){
                                    VoteCountC.put(sr.request.to.getNodeID(), VoteCountC.get(sr.request.to.getNodeID())+1 );
                                    VoteC.get(sr.request.to.getNodeID()).add(sr.request.completeTime);

                                    if(VoteCountC.get(sr.request.to.getNodeID()) == NUM_OF_NODES - 1){
                                        Collections.sort(VoteC.get(sr.request.to.getNodeID()));
                                        int PreTime = VoteC.get(sr.request.to.getNodeID()).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1) + QueueProcessGuardTime_S;// 收到2f个即可再加上误差(几微秒误差消不掉)
                                        CONSENSUS_PRE_TEXT_FILE.println("Node:" + sr.request.to.getNodeID() + " consensus Time Predicted:" + PreTime);
                                        BlockPreTimeList.add(PreTime);
                                        if(BlockPreTimeList.size() == NUM_OF_NODES){
                                            Collections.sort(BlockPreTimeList);
                                            int BlockPreTime = BlockPreTimeList.get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))+1)-1);// 收到f+1个即可
                                            CONSENSUS_PRE_TEXT_FILE.println("Block consensus Time Predicted:" + BlockPreTime);
                                            PreDictTime = BlockPreTime;
                                            CONSENSUS_PRE_TEXT_FILE.flush();
                                        }

                                    }
                                }
                            }
                        }else{
                            System.out.println("Error: Unsuported Mode");
                        }
                        if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("Phase:"+ sr.request.phase +"From:" + sr.request.from.getNodeID() + "EndID: "+ thisNodeID+ "occupationCycle:" + sr.request.completeTime/PROCESSCYCLE);
                        if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("firstHopDDL:"+ sr.firstHopDDL +"CYCLE:" + (sr.occupationCycles.keySet().size()-1)*CYCLE + "distanceGraph: "+ getDistance(sr.preNodeID, thisNodeID));
                        if(sr.request.phase == 2){
                            sr.request.NetDevScheduleCycle.put(thisNodeID,sr.request.completeTime/PROCESSCYCLE);
                        }
                        else{
                            sr.request.NetDevScheduleCycle.put(thisNodeID,sr.request.completeTime/PROCESSCYCLE);
                        }

                        SchedulingRequests.remove(sr);
                        ScheduledRequestQueue.add(sr.request);
                        sr = getRequestByPriority(sr,  true);
                        break;
                    }
                    if(NUM_OF_NODES < 60){
                        if(sr.request.time_shift > (2 * CYCLE) && ToleranceProcessLen==(int)(0.2*NETDEVPROCESSTHREAD)){
                            sr.request.time_shift = 0;
                            ToleranceProcessLen = (int)(0.1*NETDEVPROCESSTHREAD);
                            System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceProcessLen);
                        }
                        if(sr.request.time_shift > (3 * CYCLE) && ToleranceProcessLen==(int)(0.1*NETDEVPROCESSTHREAD)){
                            sr.request.time_shift = 1 * CYCLE;
                            ToleranceProcessLen = (int)(0.0*NETDEVPROCESSTHREAD);
                            System.out.println("Warn: time_shift overflow,ToleranceQueueLen:"+ToleranceProcessLen);
                        }
                    }
                    if(sr.request.time_shift > (1 * CYCLE)){
                        OverTimeRequests.add(sr.request);
                    }
                    if(sr.request.time_shift > MAXTIME){
                        System.out.println("Error time_shift Out of Limit");
                    }
                }
            }while(sr != null);
            System.out.println("MAXTIMESHIFT："+MAXTIMESHIFT);
            return true;
        }
        return false;
    }
    public static int getNextCycleTime(int time){
        return getCycle(time)*CYCLE;
        // return time;
    }
    public static int Time2EndTransmissionCycle(int time){
        return time/EndMTUTransmissionDelay + 1;// 0-Cycle is Cycle One
    }
    public static int EndTransmissionCycle2Time(int Cycle) {
        return Cycle * EndMTUTransmissionDelay;
    }
    public static int getCycle(int Time){
        return Time/CYCLE + 1;// 0-Cycle is Cycle One

    }
    public static int getProcessCycle(int Time){
        return Time/PROCESSCYCLE + 1;// 0-Cycle is Cycle One

    }
    // 计算第一跳抵达时间
    public static int calculateFirstArriveTime(Request r, int EndSendQueueTime, int time_shift, int prevDevID, int thisDevID){
        return  (r.startTime + time_shift + EndSendQueueTime + EndMTUTransmissionDelay
                + getDistance(prevDevID, thisDevID)
                + EndMTUTransmissionDelay);//下一节点接收的时间
        // return  (r.startTime + time_shift + PROCESSVOTETRADEOFF + EndSendQueueTime + EndMTUTransmissionDelay
        //         + getDistance(prevDevID, thisDevID)
        //         + EndMTUTransmissionDelay);//下一节点接收的时间
    }
    // 重定向sr
    // RemoveFlag是否还要归队。如果完成分配就不需要归队了。
    public static SchedulingRequest getRequestByPriority(SchedulingRequest sr, boolean RemoveFlag){
        // ReAssign(LeastTime) 折返重定向sr
        // TODO 检查PREsr 考虑删除
        SchedulingRequest PREsr = sr;
        SchedulingRequests.remove(sr);
        // 更新折返时间
        int SR_Time = INF;
        int TSR_Time = INF;
        if (!SchedulingRequests.isEmpty()){
            SR_Time = SchedulingRequests.peek().TimePoint;
        }
        if (!ToScheduleRequests.isEmpty()) {
            TSR_Time = ToScheduleRequests.peek().TimePoint;
        }
        LeastScheduleTime = Math.min(Math.min(SR_Time, TSR_Time), EaliestEndTransTime);
        ChechNextTransRequestWithTrans();
        // sr出队
        ReSetToScheduleRequests();
        if(!RemoveFlag)SchedulingRequests.add(PREsr);// 如果完成分配就不需要继续安排所以出队
        sr = SchedulingRequests.peek();
        if(SchedulingRequests.isEmpty() && ToScheduleRequests.isEmpty()){
            System.out.println("Clear Queue Finished");
        }else {
            if(ENABLE_TimePoint)System.out.println("TimePoint:" + PREsr.TimePoint + " From:" + PREsr.request.from.getNodeID() + " To:" + PREsr.request.to.getNodeID() + " Phase" + PREsr.request.phase);
        }
        return sr;
    }
    public static void ReSetToScheduleRequests(){
        while(!ToScheduleRequests.isEmpty()){
            if(ToScheduleRequests.peek().TimePoint <= LeastScheduleTime){
                SchedulingRequest peek = ToScheduleRequests.remove();
                // 计算发送时因为发送带宽不足导致的排队时间
                // int AvailableTransmissionTime = EndTransmissionStatus.get(peek.request.from.getNodeID());
                // if(AvailableTransmissionTime <= LeastScheduleTime){//带宽充足
                //     peek.SendEndQueueTime = 0;// 终端发送排队
                //     AvailableTransmissionTime = LeastScheduleTime + EndMTUTransmissionDelay;// LeastScheduleTime就像CurrentTime
                // }else {
                //     peek.SendEndQueueTime = AvailableTransmissionTime - peek.request.startTime + peek.request.time_shift;
                //     if(peek.SendEndQueueTime < 0){
                //         System.out.println("SendEndQueueTime Error");//必须是正值 TimePoint应该大于startTime+time_shift
                //     }
                //     AvailableTransmissionTime += EndMTUTransmissionDelay;
                // }
                // EndTransmissionStatus.put(peek.request.from.getNodeID(), AvailableTransmissionTime);// 更新发送可用时间
                int preDDL = calculateFirstArriveTime(peek.request, peek.SendEndQueueTime, peek.request.time_shift, peek.request.from.getNodeID(), getNextRouteNodeID(peek.request.from.getNodeID(), peek.request.to.getNodeID()));//下一节点接收的时间
                int theCycleArrival = getProcessCycle(preDDL);
                peek.theCycleArrivalMap.put(peek.thisNodeID, theCycleArrival);// 节点处理的小周期
                SchedulingRequests.add(peek);
            }else{
                break;
            }
        }
    }

    public static boolean checkQueueAvailable(int thisDevID, int theCycleArrival){
        int ToleranceQueueLen = (int) (PORTQUEUELENGTHLIMIT * 0.8);
        int DownCycleShift = 0;
        int UpCycleShift = 0;
        int SpareGuard = NETDEVPROCESSTHREAD * 10;//如果预留了10个时隙资源就不再检测是否空闲
        int ArrivalNum = NetDevArrivalMap.get(thisDevID).getOrDefault(theCycleArrival - DownCycleShift, 0);
        int SpareQueueSource = NETDEVPROCESSTHREAD - ArrivalNum;
        if(SpareQueueSource > 0){//不一定会排队
            while(SpareQueueSource <= SpareGuard){// 先查旧账，再算新账
                DownCycleShift ++;
                ArrivalNum = NetDevArrivalMap.get(thisDevID).getOrDefault(theCycleArrival - DownCycleShift, 0);
                SpareQueueSource += (NETDEVPROCESSTHREAD - ArrivalNum);
                if(DownCycleShift >= 30){//旧账无法确认是否足够排队资源，向上检查排队队长
                    int QueueLen = NetDevArrivalMap.get(thisDevID).getOrDefault(theCycleArrival - DownCycleShift, 0) - NETDEVPROCESSTHREAD;
                    if(SpareQueueSource<0){// 旧账还得算
                        QueueLen -= SpareQueueSource;// 负数的队长减去多出来的负数余度。相当于当前余度缓解旧账后还有多少队长。
                    }
                    while(UpCycleShift < QUEUESHIFTLIMIT || QueueLen > ToleranceQueueLen){// 在排队极限中是否有机会排上队.容忍时间内，不超过排队队长
                        UpCycleShift++;
                        ArrivalNum = NetDevArrivalMap.get(thisDevID).getOrDefault(theCycleArrival - UpCycleShift, 0);
                        if(QueueLen + ArrivalNum < NETDEVPROCESSTHREAD){//旧账加现有安排，依然有机会处理
                            return true;
                        }else{
                            QueueLen += ArrivalNum - NETDEVPROCESSTHREAD;//步进
                        }
                    }
                    return false;
                }
            }
            return true;
        }else{//一定排队
            int QueueLen = NetDevArrivalMap.get(thisDevID).getOrDefault(theCycleArrival - DownCycleShift, 0) - NETDEVPROCESSTHREAD;
            while(DownCycleShift <= 30) {// 查旧账
                DownCycleShift++;
                ArrivalNum = NetDevArrivalMap.get(thisDevID).getOrDefault(theCycleArrival - DownCycleShift, 0);
                SpareQueueSource += (NETDEVPROCESSTHREAD - ArrivalNum);
            }
            if(SpareQueueSource<0){// 旧账还得算
                QueueLen -= SpareQueueSource;// 正数的队长减去多出来的负数余度。相当于当前队长加上旧账队长后还有多少队长。
            }
            while(UpCycleShift < QUEUESHIFTLIMIT || QueueLen > ToleranceQueueLen){// 在排队极限中是否有机会排上队.容忍时间内，不超过排队队长
                UpCycleShift++;
                ArrivalNum = NetDevArrivalMap.get(thisDevID).getOrDefault(theCycleArrival - UpCycleShift, 0);
                if(QueueLen + ArrivalNum < NETDEVPROCESSTHREAD){//旧账加现有安排，依然有机会处理
                    return true;
                }else{
                    QueueLen += ArrivalNum - NETDEVPROCESSTHREAD;//步进
                }
            }
            return false;//排队没有尽头
        }

        // int queueNum = NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).getOrDefault(theCycleProcess, 0);
        // int queueCycleShift = 0;
        // boolean processStatus = false;
        // while(queueNum >= 0 || processStatus == false){
        //     if(NetDevProcessStatus.get(nextNextDevID).contains(theCycleProcess + queueCycleShift)){
        //         if(NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).containsKey(theCycleProcess + queueCycleShift)){
        //             if(!(NetDevProcessCapacity.get(nextNextDevID).get(FromPortNum).get(theCycleProcess + queueCycleShift) < ToleranceQueueLen)){
        //                 return false;
        //             }
        //         }
        //     }
        //     else{
        //         processStatus = true;
        //     }
        //     queueNum--;
        //     queueCycleShift++;
        //     if(queueCycleShift > QUEUESHIFTLIMIT){
        //         return false;
        //     }
        //     if(queueCycleShift > MAXQUEUESHIFT){
        //         MAXQUEUESHIFT = queueCycleShift;
        //     }
        // }
        // return true;
    }
    //
    public static Queue<Request> DataFragment(Request r){
        Queue<Request> requests = new LinkedList<>();
        r.TotalFragment = (int) Math.ceil((double) r.dataSize / MTU);
        r.dataSize = MTU;
        requests.add(r);
        int SendShift = EndMTUTransmissionDelay;
        for(int i = 2; i <= r.TotalFragment; i++) {
            Request requestFragment = r.clone();
            requestFragment.FragmentSource = r;
            requestFragment.FragmentNo = i;
            requestFragment.startTime = r.startTime + SendShift;//此处对终端来说是统一发送，但是网卡处会缓冲后调度处理
            SendShift += EndMTUTransmissionDelay;
            requests.add(requestFragment);
        }
        return requests;
    }
    public static void printNETDEVPROCESSSTATUS(){
        // 通过迭代器按升序输出键值对
        try {
            PrintWriter NETDEVPROCESSCAPACITY_TEXT_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./netdevprocesscapacity%d.json",SimulationEpoch))))));
            for(NetDev dev:SIMULATED_NET_DEVS){
                for (Map.Entry<Integer, Integer> StatusEntry : NetDevProcessStatus.get(dev.getNodeID()).entrySet()) {
                    NETDEVPROCESSCAPACITY_TEXT_FILE.println(dev.getNodeID() + ": " + StatusEntry.getKey() + ": " + StatusEntry.getValue());
                }
            }
            NETDEVPROCESSCAPACITY_TEXT_FILE.flush();
            NETDEVPROCESSCAPACITY_TEXT_FILE.close();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
    // public static void printNetDevProcessStatus(){
    //     // 通过迭代器按升序输出键值对
    //     try {
    //         PrintWriter NETDEVPROCESSSTATUS_TEXT_FILE = new PrintWriter(
    //                 new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./netdevprocesscapacity%d.json",SimulationEpoch))))));
    //         for(NetDev dev:SIMULATED_NET_DEVS){
    //             for (Map.Entry<Integer, Integer> StatusEntry : NetDevProcessStatus.get(dev.getNodeID()).entrySet()) {
    //                 NETDEVPROCESSSTATUS_TEXT_FILE.println(dev.getNodeID() + ": " + StatusEntry.getKey() + ": " + StatusEntry.getValue());
    //             }
    //         }
    //         NETDEVPROCESSSTATUS_TEXT_FILE.flush();
    //         NETDEVPROCESSSTATUS_TEXT_FILE.close();
    //     } catch (IOException e) {
    //         throw new RuntimeException(e);
    //     }
    // }
    public static void EndTransmitRequest(int SendNodeID) {
        Request NewREQUEST = PhaseQueue.get(SendNodeID).remove();
        if (EndTransmissionStatus.get(SendNodeID) <= LeastScheduleTime) {
            if (MTUMode) {
                int NodeTransQueueDelay = 0;
                for (Request Request : DataFragment(NewREQUEST)) {
                    SchedulingRequest sr = new SchedulingRequest(Request, 0, NodeTransQueueDelay);
                    Request.SetSchedulingRequest(sr);
                    ToScheduleRequests.add(sr);
                    NodeTransQueueDelay += EndMTUTransmissionDelay;
                    RequestNum++;
                }
                EndTransmissionStatus.put(SendNodeID, EndTransmissionStatus.get(SendNodeID) + NodeTransQueueDelay);
                ReSetEaliestTransTime(SendNodeID);
            } else {
                // TODO BANDWITH
                // EndTransmissionStatus.put(L, EndTransmissionStatus.get(L)+NewRequests.size()*EndMTUTransmissionDelay);
                RequestNum++;
            }
        }
    }
    // 设置各个节点最早发送时间 用于快速检查PhaseQueue出队判断
    // 1.EndTransmitRequest发送后
    // 2.加入新请求后
    public static void ReSetEaliestTransTime(int SendNodeID){
        Request NextRequest = PhaseQueue.get(SendNodeID).peek();
        if(NextRequest != null){
            int NextAvailibleTransTime = EndTransmissionStatus.get(SendNodeID);
            int EaliestTransTime = Math.max(NextRequest.startTime, NextAvailibleTransTime);
            EndEaliestTransTime.put(SendNodeID, EaliestTransTime);
            if(EaliestEndTransTime > EaliestTransTime){
                EaliestEndTransTime = EaliestTransTime;
            }
        }else{
            EndEaliestTransTime.put(SendNodeID, INF);
            EaliestEndTransTime = EndEaliestTransTime.values().stream().min(Integer::compare).orElse(INF);
        }
    }
    // 检查下一个请求输出，并完成输出
    public static void ChechNextTransRequestWithTrans(){
        if(LeastScheduleTime >= EaliestEndTransTime && LeastScheduleTime!=INF){
            for (Map.Entry<Integer, Integer> entry : EndEaliestTransTime.entrySet()) {
                System.out.println(LeastScheduleTime + " LeastScheduleTime" + EaliestEndTransTime + " EaliestEndTransTime");
                if(LeastScheduleTime >= EaliestEndTransTime && LeastScheduleTime!=INF) {
                    Integer id = entry.getKey();    // 获取键（终端ID）
                    Integer time = entry.getValue(); // 获取值（最早发送时间）
                    if (time == EaliestEndTransTime) {
                        System.out.println(id + " " + time + " " + LeastScheduleTime);
                        EndTransmitRequest(id);
                        EaliestEndTransTime = EndEaliestTransTime.values().stream().min(Integer::compare).orElse(INF);
                    }
                }
            }
        }
    }
}
