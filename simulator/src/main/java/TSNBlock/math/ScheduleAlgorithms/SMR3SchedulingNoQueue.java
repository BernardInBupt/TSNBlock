package TSNBlock.math.ScheduleAlgorithms;

import TSNBlock.math.HeuristicAlgorithms.messageFlow;
import TSNBlock.math.HeuristicAlgorithms.solution;
import TSNBlock.network.protocol.MPTCP;
import TSNBlock.network.protocol.TCP;
import TSNBlock.node.node.DNNetDev;
import TSNBlock.node.node.ElectEnd;
import TSNBlock.node.node.End;
import TSNBlock.node.node.NetDev;
import TSNBlock.node.routing.EndRoutingTable;
import TSNBlock.node.routing.NetDevCoreTable;
import TSNBlock.node.routing.SP;

import java.io.*;
import java.util.*;

// import static TSNBlock.math.AlgorithmTimePrediction.QueueingLengthPrediction.CheckQUEUEMESSAGESCHEDULED;
import static TSNBlock.math.HeuristicAlgorithms.SimulatedAnnealing.ExpLoss;
import static TSNBlock.math.HeuristicAlgorithms.solution.currentSolution_ForSchedule;
// import static TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingWithQueue.DeterminePBFTRequestWithoutSchedule;
import static TSNBlock.node.node.End.messageScheduled;
import static TSNBlock.node.node.Node.NODE_MAP;
import static TSNBlock.node.routing.AbstractRoutingTable.*;
import static TSNBlock.node.task.AbstractMessageTask.getNextRouteNodeID;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.settings.SimulationConfiguration.L;
import static TSNBlock.simulator.Main.*;
import static TSNBlock.simulator.Simulator.*;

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
	public static int LeastScheduleTime = 0;// *折返调度的推进时间* TimeFeet
	// 终端网卡发送使用情况ID-Priority-TimeFeet
	private static final Map<Integer,Map<Integer, Integer>> EndTransmissionStatus = new HashMap<>();
	// EndEaliestTransTime终端最早可数据包的发送时间ID-Priority-Time，初始化为INF
	private static final Map<Integer, Map<Integer, Integer>> EndEaliestTransTime = new HashMap<>();
	private static int EaliestEndTransTime = 0;
	// NetDevDequeueCycle网络设备 进入发送队列的周期ID-InterfaceOut-ProcessCycle-Len
	private static final Map<Integer, Map<Integer, Map<Integer, Integer>>> NetDevDequeueCycle = new HashMap<Integer, Map<Integer, Map<Integer, Integer>>>();
	// NetDevProcessStatus网络设备 处理器空闲情况ID-Cycles-NETDEVPROCESSTHREAD
	private static final Map<Integer, Map<Integer, Integer>> NetDevProcessStatus = new HashMap<Integer, Map<Integer, Integer>>();
	private static final Map<Integer,Integer> VoteCountP = new HashMap<>();//
	private static final Map<Integer,Integer> VoteCountC = new HashMap<>();//
	private static final Map<Integer,List<Integer>> VoteC = new HashMap<>();//
	private static final Map<Integer,List<Integer>> VoteP = new HashMap<>();//
	private static final Map<Integer,Map<Integer,Integer>> NetDevArrivalMap = new HashMap<>();//记录抵达数，推算队列长度ID-Cycle-Num
	// PhaseQueue => ToScheduleRequests  => SchedulingRequests =>ScheduledRequestQueue
	// private static final PriorityQueue<SendingRequest> ToSendRequests = new PriorityQueue<>();// 将从端点发送的发送请求
	private static final Map<Integer, PriorityQueue<Request>> PhaseQueue = new HashMap<>();// 将从端点发送的发送请求 NodeID - Queue
	private static final PriorityQueue<SchedulingRequest> ToScheduleRequests = new PriorityQueue<>();// 还没调度的请求
	private static final PriorityQueue<SchedulingRequest> SchedulingRequests = new PriorityQueue<>();// 正在安排调度的请求
	private static final Set<Integer> CommitWaitQueue = new HashSet<>();// Commit阶段因为PP消息未收到导致的等待而产生的待发送队列 NodeID
	private static final solution GreedySolution = new solution();// Commit阶段因为PP消息未收到导致的等待而产生的待发送队列 NodeID
	private static final List<Integer> GreedyReadyList = new ArrayList<>();// 可以安排的发送节点
	private static final List<Integer> GreedyToSendList = new ArrayList<>();// 未安排安排的接收节点

	private static final Queue<Request> ScheduledRequestQueue = new LinkedList<>();
	private static final Set<Request> OverTimeRequests = new HashSet<>();// 记录time shift过长的节点
	public static int DetectNodeID = -1;//用于测试窗口的节点
	// public static int InputQueueDelay = 500;// (弃用)QUEUESHIFTLIMIT 2000 + QueLen 500
	// public static int InputQueuePreDict = -1;// 预测算法的排队时间预测
	// TODO
	public static final int  OutputQueueDelay = 5;//
	public static int BlockPreTime = 0;// 调度是预测的共识时间
	// Request 更像是一个流
	// SchedulingRequest 更像是一个包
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
		public int FragmentNo = 1;// MTU Number
		public int time_shift = 0;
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
		// 关键代码 设置调度时间
		public void SetScheduleTime(int schduledTime){
			this.scheduledTime = schduledTime;
		}
		public void SetSchedulingRequest(SchedulingRequest schedulingRequest){
			this.schedulingRequest = schedulingRequest;
		}

		public String toString() {
			return "Request{" +
					"from=" + from.getNodeID() +
					", to=" + to.getNodeID()  +
					", startTime='" + startTime + '\'' +
					'}';
		}
		/**
		 * 优先级最大、起始时间次之
		 */
		@Override
		public int compareTo(Request o) {// 没有优先级时比起始时间
			if(this.priority == INF && o.priority == INF){
				return (this.startTime - o.startTime);
			}
			else {// 有优先级比优先级
				if(this.priority == o.priority){
					return (this.startTime - o.startTime);//
				}else{
					return (this.priority - o.priority);
				}
			}
		}
		@Override
		public Request clone() {
			try {
				Request cloned = (Request) super.clone();
				// cloned.AllocatedSP = null;//分片不分接口,应该还没确认路径
				return cloned;
			} catch (CloneNotSupportedException e) {
				throw new AssertionError();
			}
		}
	}
	public static class SchedulingRequest implements Comparable<SchedulingRequest> { //Request
		public Request request;
		public Map<Integer, Integer> NetDevScheduleCycle = new HashMap<Integer, Integer>();// 预计离开设备的时间NetDev Cycle
		public int FinishedTime = INF;
		public int TimePoint;
		public int thisNodeID;
		public int preNodeID;
		public int theArrivalTimeNoOutput = -1;
		public int SendEndQueueTime = 0;// 因为排队产生的时间 包含在OriginalSendTime里
		public int OriginalSendTime = 0;
		public Map<Integer, Integer> theCycleArrivalMap = new HashMap<>();//NetDev-Cycle
		public int firstHopDDL;
		Map<Integer, Integer> occupationCycles = new HashMap<>();// 涉及网络设备处理器空闲占用周期 NetDevID-Cycles
		public SP AllocatedSP;
		public int Interface_Priority;// clone安全
		public static int StockTestMax = 0 ;
		// public SchedulingRequest(Request r) {
		// 	this.request = r;
		// 	this.TimePoint = r.startTime;
		// 	this.preNodeID = r.from.getNodeID();
		// 	this.thisNodeID = getNextRouteNodeID(r.from.getNodeID(),r.to.getNodeID());
		// 	r.SetSchedulingRequest(this);
		// }
		public SchedulingRequest(Request r, int SendEndQueueTime, SP AllocatedSP, int Interface_Priority) {
			this.request = r;
			this.TimePoint = LeastScheduleTime + SendEndQueueTime;
			this.OriginalSendTime = this.TimePoint;//原先发送时间，实际为原先发送时间加时间偏置
			this.preNodeID = r.from.getNodeID();
			this.Interface_Priority = Interface_Priority;
			if(r.from.getNodeID()==2&&r.to.getNodeID()==9){
				System.out.println("Pass");
			}
			if(AllocatedSP == null){
				this.thisNodeID = getNextRouteNodeID(r.from.getNodeID(),r.to.getNodeID());
				this.AllocatedSP = null;
			}else{
				this.AllocatedSP = AllocatedSP.clone();
				this.thisNodeID = this.AllocatedSP.SwitchingPath.remove();
			}
			r.SetSchedulingRequest(this);
			this.SendEndQueueTime = SendEndQueueTime;

			// int TransCycle = this.request.startTime + this.time_shift + this.NodeTransQueueDelay;
			// EndTransmissionStatus.get(this.request.from.getNodeID()).add(Time2EndTransmissionCycle(TransCycle));
		}
		public void DetermineOutputQueueDelay() {
			int NextNodePortID = ((NetDevCoreTable) NODE_MAP.get(this.preNodeID).getRoutingTable()).nodeMacPortMap.get(thisNodeID).get(1).InterfaceOut;
			int Len = 0;
			int EndCycle = this.occupationCycles.get(this.preNodeID);// 抵达时刻
			int StartCycle = getProcessCycle(getNextCycleTime(EndCycle*PROCESSCYCLE) - CYCLE);// 本周期开始时刻
			boolean CloseToCycle = false;
			// 如果太过接近做最坏的打算
			if(EndCycle - StartCycle <= 1){
				StartCycle = getProcessCycle(StartCycle*PROCESSCYCLE - CYCLE);
				CloseToCycle = true;
			}
			double Overstock = 0;
			double MaxOverstock = 0;
			if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("EndCycle:"+EndCycle+"StartCycle:"+StartCycle);
			if(NODE_MAP.get(this.preNodeID) instanceof DNNetDev){
				// 计算输出排列队长
				while(StartCycle <= EndCycle){
					if(NetDevDequeueCycle.get(this.preNodeID).get(NextNodePortID).containsKey(StartCycle)){
						Len += NetDevDequeueCycle.get(this.preNodeID).get(NextNodePortID).get(StartCycle);
					}
					StartCycle += 1;
				}
				// 往前找积压的队列

				if(NODE_MAP.get(this.thisNodeID).identify() == "End"){
					int StartCQFCycle = getProcessCycle(getNextCycleTime(EndCycle*PROCESSCYCLE) - CYCLE)-1;// 抵达时刻
					while(Overstock >= -12){
						double StackInCycle = 0;//本周期内的积压
						for(int ProcessCycleShift = 0; ProcessCycleShift<15; ProcessCycleShift++){
							if(NetDevDequeueCycle.get(this.preNodeID).get(NextNodePortID).containsKey(StartCQFCycle - ProcessCycleShift)){
								StackInCycle += NetDevDequeueCycle.get(this.preNodeID).get(NextNodePortID).get(StartCQFCycle - ProcessCycleShift);
							}
						}
						// Overstock += StackInCycle - (double) CYCLE /EndMTUTransmissionDelay;
						Overstock += StackInCycle - CYCLE /EndMTUTransmissionDelay;
						if(Overstock>MaxOverstock)MaxOverstock=Overstock;//只取历史最大值
						StartCQFCycle -=(2*CYCLE)/PROCESSCYCLE;
					}
				}
				if(MaxOverstock > StockTestMax){
					StockTestMax = (int) MaxOverstock;
					System.out.println("StockTestMax: "+StockTestMax);
					if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("StockTestMax: "+StockTestMax);
				}
			}else{
				int ProcessCycleShift = 0;
				int TransmissionDelay = EndMTUTransmissionDelay;
				if(NODE_MAP.get(this.thisNodeID).identify() == "NetDev"){
					TransmissionDelay = NetDevMTUTransmissionDelay;
				}else if(NODE_MAP.get(this.thisNodeID).identify() == "End"){
					TransmissionDelay = EndMTUTransmissionDelay;
				}
				while(Overstock >= -12){
					if(NetDevDequeueCycle.get(this.preNodeID).get(NextNodePortID).containsKey(EndCycle - ProcessCycleShift)){
						Overstock += NetDevDequeueCycle.get(this.preNodeID).get(NextNodePortID).get(EndCycle - ProcessCycleShift);
					}
					if(Overstock>MaxOverstock)MaxOverstock=Overstock;//只取历史最大值
					Overstock -= (double) PROCESSCYCLE /TransmissionDelay;
					ProcessCycleShift++;
				}
				Len = (int) MaxOverstock;
				MaxOverstock = 0;

			}



			int theCycleArrival;
			// System.out.println("OutputQueueTime Test: " + OutputQueueTime);
			// if(this.request.FragmentNo==this.request.TotalFragment){
			// 	System.out.println("OutputQueueTime Test: " + OutputQueueTime);
			// }
			int OutputQueueTime = 0;
			if((NUM_OF_NODES>=20)){
				if(CloseToCycle){
					OutputQueueTime = CYCLE;
				}
				QueueProcessGuardTime_S = 10;
			}else{
				QueueProcessGuardTime_S = 10;
			}
			if(NODE_MAP.get(this.thisNodeID).identify() == "NetDev"){
				OutputQueueTime += Len*NetDevMTUTransmissionDelay;
				theCycleArrival = getProcessCycle(this.theArrivalTimeNoOutput + OutputQueueTime);
			}else if(NODE_MAP.get(this.thisNodeID).identify() == "End"){
				OutputQueueTime += ((int) (Math.ceil(Len+MaxOverstock)))*EndMTUTransmissionDelay + QueueProcessGuardTime_S;
				theCycleArrival = getProcessCycle(this.theArrivalTimeNoOutput + OutputQueueTime);
			}
			else {
				throw new IllegalArgumentException("Error NODE Type");
			}
			if(NODE_MAP.get(this.preNodeID) instanceof DNNetDev){
				this.NetDevScheduleCycle.put(this.preNodeID, (getNextCycleTime(EndCycle*PROCESSCYCLE) + OutputQueueTime)/PROCESSCYCLE);// 预测的离开时间 中继发送
			}else{
				this.NetDevScheduleCycle.put(this.preNodeID, (EndCycle*PROCESSCYCLE + OutputQueueTime)/PROCESSCYCLE);// 预测的离开时间 中继发送
			}
			if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("Request:"+ request + "No:" + request.FragmentNo + "RelayID: "+ thisNodeID+ " QueueTime:" + OutputQueueTime + " TimePoint:" + TimePoint + "theArrivalTimeNoOutput:" + theArrivalTimeNoOutput + "theCycleArrival:"+theCycleArrival);
			this.TimePoint = this.theArrivalTimeNoOutput + OutputQueueTime;
			this.theCycleArrivalMap.put(this.thisNodeID, theCycleArrival);
		}
		/**
		 *
		 */
		@Override
		public int compareTo(SchedulingRequest o) {//
			if(this.TimePoint == o.TimePoint){
				if(this.request.phase == o.request.phase){
					if(this.request.priority == o.request.priority){
						return (this.request.FragmentNo - o.request.FragmentNo);// 四级序列
					}
					else{
						return (this.request.priority - o.request.priority);// 三级优先
					}
				}
				else{
					return (this.request.phase - o.request.phase);// 二级阶段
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
				Set<Integer> QueueIndexSet = new HashSet<>();
				for(int InComeNodeID : ((NetDevCoreTable) dev.getRoutingTable()).nodeMacPortMap.keySet()){
					for(InterfaceIn_InterfaceOut The_InterfaceIn_InterfaceOut : ((NetDevCoreTable) dev.getRoutingTable()).nodeMacPortMap.get(InComeNodeID).values()) {
						QueueIndexSet.add(The_InterfaceIn_InterfaceOut.InterfaceOut);
					}
				}
				for(int QueueIndex : QueueIndexSet){
					NetDevDequeueCycle.get(dev.getNodeID()).put(QueueIndex, new TreeMap<>());
				}
			}
		}
		GreedyReadyList.add(1);
		for(int i = 2;i<=NUM_OF_NODES;i++){
			GreedyToSendList.add(i);
		}
		// 测试 PrioritySolution
		// currentSolution_ForSchedule = currentSolution_ForSchedule.nextSolution();
		for(End end:SIMULATED_ENDS){
			// ((ElectEnd)end).CandidateFlag
			Map<Integer,Integer> EaliestTransTime = new HashMap<>();
			Map<Integer,Integer> TransmissionStatus = new HashMap<>();
			TransmissionStatus.put(1, 0);
			EaliestTransTime.put(1,INF);
			if(end.getNodeID() == L){
				TransmissionStatus.put(2, 0);
				EaliestTransTime.put(2,INF);
			}
			EndTransmissionStatus.put(end.getNodeID(), TransmissionStatus);
			EndEaliestTransTime.put(end.getNodeID(), EaliestTransTime);
			PhaseQueue.put(end.getNodeID(), new PriorityQueue<>());
			VoteCountP.put(end.getNodeID() ,0);
			VoteCountC.put(end.getNodeID() ,0);
			VoteP.put(end.getNodeID() ,new ArrayList<>());
			VoteC.put(end.getNodeID() ,new ArrayList<>());
		}
	}
	public static void clearMap(){
		// 清空Map
		GreedyReadyList.clear();
		GreedyToSendList.clear();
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
		CommitWaitQueue.clear();
		// ToSendRequests.clear();
	}
	public static int ScheduleMain(int MAXTIME, boolean scheduleFlag) {
		clearMap();
		initialMap();
		RequestNum = 0;
		MAXQUEUESHIFT = 0;
		if(scheduleFlag){
			DeterminePBFTRequest(MAXTIME);
		}else{
			// DeterminePBFTRequestWithoutSchedule(MAXTIME);
		}
		if(ENABLE_SCHEDULED_RESULT) System.out.println("OverTimeRequests.Size:" + OverTimeRequests.size());
		return PreDictTime;
	}



	// TODO 优化N方的遍历方法
	public static void DeterminePBFTRequest(int MAXTIME) {
		if(QUEUEPREDICTMODE) {
			if(ENABLE_SCHEDULED_PRIORITY)System.out.println("Solution:" + currentSolution_ForSchedule.MessageList);
			// DEBUGGER_TEXT_FILE.flush();
		}

		boolean CycleFlag;
		do {
			// *关键代码* //
			CycleFlag = DeterminePBFTProcess(MAXTIME);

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
			if(Sr.FragmentNo==1) {
				// System.out.println("Phase: " + Sr.phase + " From: " + Sr.from.getNodeID() + " To: " + Sr.to.getNodeID() + " scheduleTime: " + Sr.scheduledTime + " Priority: " + Sr.priority);
				messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(Sr.from.getNodeID(), Sr.scheduledTime);
				if (ENABLE_SCHEDULED_RESULT)
					System.out.println("Phase: " + Sr.phase + " From: " + Sr.from.getNodeID() + " To: " + Sr.to.getNodeID() + " scheduleTime: " + Sr.scheduledTime + " Priority: " + Sr.priority);
				for (Map.Entry<Integer, Integer> NetDevEntry : Sr.schedulingRequest.NetDevScheduleCycle.entrySet()) {
					if(NetDevEntry.getKey() == Sr.from.getNodeID()){
						messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(Sr.from.getNodeID(), Sr.scheduledTime);
					}
					else{
						messageScheduled.get(Sr.phase).get(Sr.from.getNodeID()).get(Sr.to.getNodeID()).put(NetDevEntry.getKey(), NetDevEntry.getValue() * PROCESSCYCLE);
					}
				}
				// if (ENABLE_SCHEDULED_RESULT)
				// 	System.out.println("NetDevScheduleCycle: " + Sr.schedulingRequest.NetDevScheduleCycle);
			}
		}
        // CheckQUEUEMESSAGESCHEDULED();
        System.out.println("\n--- 按 phase, from, to 依次从小到大打印 ---");

        // 1. 遍历 messageScheduled (第一层：按 phase 排序)
        messageScheduled.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()) // 按 phase (Integer) 键排序
                .forEach(phaseEntry -> {
                    Integer phase = phaseEntry.getKey();
                    Map<Integer, Map<Integer, Map<Integer, Integer>>> fromMap = phaseEntry.getValue();

                    // 2. 遍历 fromMap (第二层：按 from.getNodeID() 排序)
                    fromMap.entrySet().stream()
                            .sorted(Map.Entry.comparingByKey()) // 按 fromNodeID (Integer) 键排序
                            .forEach(fromEntry -> {
                                Integer fromNodeID = fromEntry.getKey();
                                Map<Integer, Map<Integer, Integer>> toMap = fromEntry.getValue();

                                // 3. 遍历 toMap (第三层：按 to.getNodeID() 排序)
                                toMap.entrySet().stream()
                                        .sorted(Map.Entry.comparingByKey()) // 按 toNodeID (Integer) 键排序
                                        .forEach(toEntry -> {
                                            Integer toNodeID = toEntry.getKey();
                                            Map<Integer, Integer> innerMap = toEntry.getValue(); // 最内层 Map

                                            // 打印当前层级的头信息
                                            System.out.println("Phase: " + phase +
                                                    " From: " + fromNodeID +
                                                    " To: " + toNodeID);

                                            // 4. 遍历最内层 Map (通常也按键排序，确保输出一致性)
                                            innerMap.entrySet().stream()
                                                    .sorted(Map.Entry.comparingByKey()) // 按最内层 Map 的键 (NodeID/DevID) 排序
                                                    .forEach(innerEntry -> {
                                                        System.out.println("    Device/Node ID: " + innerEntry.getKey() +
                                                                ", Scheduled Time: " + innerEntry.getValue());
                                                    });
                                        });
                            });
                });
		if (ENABLE_SCHEDULED_RESULT){
			System.out.println("RequestNum:" + RequestNum);
			System.out.println("MAXQUEUESHIFT:" + MAXQUEUESHIFT);
		}

	}
	// 确认PBFT过程
	public static boolean DeterminePBFTProcess(int MAXTIME){


		if(QSIMULATEDANNEALINGMODE){
			if(ExpLoss == -1){
				int NodeID = currentSolution_ForSchedule.MessageList.get(L).get(0);
				GreedyToSendList.remove((Integer)NodeID);
				Request NewREQUEST = new Request(((End) NODE_MAP.get(L)),((End) NODE_MAP.get(NodeID)),1,DATA_SIZE_PP, startTime, -1, getDistance(L, NodeID),
						0);
				PhaseQueue.get(L).add(NewREQUEST);
				NodeID = currentSolution_ForSchedule.MessageList.get(L).get(1);
				GreedyToSendList.remove((Integer)NodeID);
				NewREQUEST = new Request(((End) NODE_MAP.get(L)),((End) NODE_MAP.get(NodeID)),1,DATA_SIZE_PP, startTime, -1, getDistance(L, NodeID),
						1);
				PhaseQueue.get(L).add(NewREQUEST);
			}else {
				for(int NodeID : currentSolution_ForSchedule.MessageList.get(L)){
					int priority = currentSolution_ForSchedule.MessageList.get(L).indexOf(NodeID);
					Request NewREQUEST = new Request(((End) NODE_MAP.get(L)),((End) NODE_MAP.get(NodeID)),1,DATA_SIZE_PP, startTime, -1, getDistance(L, NodeID),
							priority);
					PhaseQueue.get(L).add(NewREQUEST);
				}
			}
		}else{
			int priority = INF;
			if(RPP){
				int NodeID = currentSolution_ForSchedule.MessageList.get(L).get(0);
				GreedyToSendList.remove((Integer)NodeID);
				Request NewREQUEST = new Request(((End) NODE_MAP.get(L)),((End) NODE_MAP.get(NodeID)),1,DATA_SIZE_PP, startTime, -1, getDistance(L, NodeID),
						0);
				PhaseQueue.get(L).add(NewREQUEST);
				NodeID = currentSolution_ForSchedule.MessageList.get(L).get(1);
				GreedyToSendList.remove((Integer)NodeID);
				NewREQUEST = new Request(((End) NODE_MAP.get(L)),((End) NODE_MAP.get(NodeID)),1,DATA_SIZE_PP, startTime, -1, getDistance(L, NodeID),
						1);
				PhaseQueue.get(L).add(NewREQUEST);
			}else{
				for(int nodeNo = 2; nodeNo <= NUM_OF_NODES; nodeNo++) {
					Request NewREQUEST = new Request(((End) NODE_MAP.get(L)),((End) NODE_MAP.get(nodeNo)),1,DATA_SIZE_PP, startTime, -1, getDistance(L, nodeNo),
							priority);
					PhaseQueue.get(L).add(NewREQUEST);
				}
			}
		}
		EndEaliestTransTime.get(L).put(1, 0);
		EndEaliestTransTime.get(L).put(2, 0);
		EaliestEndTransTime = 0;
		// 主节点有空闲带宽可以发送
		Global_TransNextRequest();
		// 初始化TSR和SR队列
		ReSetToScheduleRequests();
		Map<Request,Set<Integer>> TransmittingRequests = new HashMap<>();
		Map<Integer, Integer> occupationCycles = new HashMap<>();// 涉及网络设备处理器空闲占用周期 NetDevID-Cycles
		if(QUEUENETDEVMODE == "SINGLE") {
			int MAXTIMESHIFT = 0 ;// 用于调试，记录最大的偏置
			int ToleranceProcessLen = (int)(ToleranceProcessFactor*NETDEVPROCESSTHREAD);//每个时隙保留多少处理容量
			List<Integer> BlockPreTimeList = new ArrayList<>();// 记录预测时间

			// 初始化ScheduleRequests SR
			int preDDL = -1;//下一节点接收的时间
			int theCycleArrival = -1;
			// 一般不执行
			if(SchedulingRequests.isEmpty()){
				System.out.println("Error Empty SchedulingRequests A");
				Request r = PhaseQueue.get(L).peek();
				Global_TransNextRequest();
			}
			SchedulingRequest sr = SchedulingRequests.peek();
			if (sr != null) {
				// t*初始化
				LeastScheduleTime = sr.TimePoint;
				preDDL = calculateFirstArriveTime(sr.TimePoint, 0, 0 , sr.request.from.getNodeID(), getNextRouteNodeID(sr.request.from.getNodeID(),sr.request.to.getNodeID()));
				theCycleArrival = getProcessCycle(preDDL);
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
				if(SH_IteraTimeAssignMode){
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
							System.out.println("ERROR THE CYCLE ARRIVAL MAP NOT FOUND");
						}
						// if(ENABLE_HOP_MEASURE)System.out.println("theCycleArrival:" + theCycleArrival);

						if (NODE_MAP.get(thisNodeID).identify()!="End"){//未安排完成，继续安排
							if(!NetDevArrivalMap.get(thisNodeID).containsKey(theCycleArrival)){
								NetDevArrivalMap.get(thisNodeID).put(theCycleArrival, 1);
							}else{
								NetDevArrivalMap.get(thisNodeID).compute(theCycleArrival, (k, originNum) -> originNum + 1);
							}
							int occupationCycle = -1;// 预计占有的处理周期时隙
							if(checkQueueAvailable(thisNodeID, theCycleArrival)){//(不需要检查排队资源)下一节点有空闲但需要排队的带宽资源，安排
								int InputQueueDelay = 0;// 预测算法的排队时间预测值
								int processCycleShift = 1;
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
									// // 从头开始检查节点资源
									sr.request.time_shift += processCycleShift;
								}
								else{//完成一个节点安排
									sr.occupationCycles.put(thisNodeID, occupationCycle);
									if(sr.preNodeID == sr.request.from.getNodeID()){sr.firstHopDDL = getNextCycleTime(occupationCycle*PROCESSCYCLE);}
									// 下一跳
									int prevNextDevID = thisNodeID;// 过去指向现在
									// 现在更新到下一跳
									if(sr.AllocatedSP == null){
										thisNodeID = getNextRouteNodeID(prevNextDevID,sr.request.to.getNodeID());
									}else{
										thisNodeID = sr.AllocatedSP.SwitchingPath.remove();
										// System.out.println("thisNodeID: "+thisNodeID+" From:"+sr.request.from.getNodeID()+" To:"+sr.request.to.getNodeID());
									}
									sr.preNodeID = prevNextDevID;
									sr.thisNodeID = thisNodeID;
									// if(((NetDevCoreTable) NODE_MAP.get(prevNextDevID).getRoutingTable()).nodeMacPortMap.get(thisNodeID).keySet().iterator().next() == 2){
									// 	System.out.println("nodeMacPortMap:" + ((NetDevCoreTable) NODE_MAP.get(prevNextDevID).getRoutingTable()).nodeMacPortMap.get(thisNodeID));
									// }
									int NextNodePortID = ((NetDevCoreTable) NODE_MAP.get(prevNextDevID).getRoutingTable()).nodeMacPortMap.get(thisNodeID).get(1).InterfaceOut;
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
									if(NODE_MAP.get(prevNextDevID) instanceof DNNetDev){
										preDDL = getNextCycleTime(sr.TimePoint) + TransmissionDelay + getDistance(prevNextDevID, thisNodeID);
									}else{
										preDDL = sr.TimePoint + TransmissionDelay + getDistance(prevNextDevID, thisNodeID);
									}
									sr.theArrivalTimeNoOutput = preDDL;// 该值会在DetermineOutputQueueDelay()中确认：当
									if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("From:" + sr.request.from.getNodeID() + "To:" + sr.request.to.getNodeID() + "prevNextDevID: "+ prevNextDevID+ "occupationCycle:"+occupationCycle  + " No:" + sr.request.FragmentNo);
									// if(ENABLE_HOP_MEASURE)System.out.println("From:" + sr.request.from.getNodeID() + "To:" + sr.request.to.getNodeID() + "prevNextDevID: "+ prevNextDevID+ "occupationCycle:"+occupationCycle  + " No:" + sr.request.FragmentNo);

									// ReAssign(LeastTime) 折返重定向sr
									sr = getRequestByPriority(sr, false);
									// *关键语句*
								}
							}
						}
						else{//安排完成
							// TODO sr.request.time_shift会增加后续传输的SendEndQueueTime
							if(sr.request.FragmentNo==1) {
								sr.request.SetScheduleTime(sr.OriginalSendTime + sr.request.time_shift);
							}
							// 只有FragmentNo才设置了调度时间，其他消息包没有调度时间
							DEBUGGER_TEXT_FILE.println(" from:"+sr.request.from.getNodeID()+" to:"+sr.request.to.getNodeID()+" phase:"+sr.request.phase+" Time:"+sr.request.scheduledTime + "NO:" + sr.request.FragmentNo);
							DEBUGGER_TEXT_FILE.flush();
							// sr.request.completeTime = sr.firstHopDDL + (sr.occupationCycles.keySet().size()-1)*CYCLE + finalOutputDelay + getDistance(sr.preNodeID, thisNodeID) + EndMTUTransmissionDelay;
							sr.request.completeTime = theCycleArrival*PROCESSCYCLE;
							sr.TimePoint = sr.request.completeTime;
							int ReceiveToDoNodeID = sr.request.to.getNodeID();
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
									System.out.println("Request:"+sr.request + "CompletedTime:" + sr.TimePoint);
									TransmittingRequests.remove(sr.request.FragmentSource);
									if(sr.request.phase == 1){// 收到 PP
										GreedyReadyList.add((Integer)ReceiveToDoNodeID);
										if(QSIMULATEDANNEALINGMODE||RPP){
											// 收到PP的节点开始负责中继
											// TODO按优先级中继
											if(ExpLoss == -1){
												if(!GreedyToSendList.isEmpty()){
													int NodeIndex = GreedyToSendList.remove(0);
													int priority = 0;
													Request NewREQUEST = new Request(((End) NODE_MAP.get(ReceiveToDoNodeID)),((End) NODE_MAP.get(NodeIndex)),1,DATA_SIZE_PP, sr.request.completeTime, -1, getDistance(ReceiveToDoNodeID, NodeIndex),
															priority);
													PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
													ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
												}
											}else {
												if(!currentSolution_ForSchedule.MessageList.get(ReceiveToDoNodeID).isEmpty()) {
													for (int NodeID : currentSolution_ForSchedule.MessageList.get(ReceiveToDoNodeID)) {
														int priority = currentSolution_ForSchedule.MessageList.get(ReceiveToDoNodeID).indexOf(NodeID);
														Request NewREQUEST = new Request(((End) NODE_MAP.get(ReceiveToDoNodeID)), ((End) NODE_MAP.get(NodeID)), 1, DATA_SIZE_PP, sr.request.completeTime, -1, getDistance(ReceiveToDoNodeID, NodeID),
																priority);
														PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
														ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
													}
												}
											}
										}
										List<End> endList = new ArrayList<>(sr.request.to.getPeers());
										Collections.sort(endList);
										for(End neighbor:endList) {
											int priority = INF;
											Request NewREQUEST = new Request((sr.request.to), neighbor, 2, DATA_SIZE_P, sr.request.completeTime, -1, getDistance(sr.request.to, neighbor), priority);
											PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
											ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
										}
										if(!CommitWaitQueue.contains(ReceiveToDoNodeID)) {
											System.out.println("1ADD:" + ReceiveToDoNodeID);
											CommitWaitQueue.add(ReceiveToDoNodeID);
										}
										else {
											Collections.sort(VoteP.get(ReceiveToDoNodeID));
											for(End neighbor:endList){
												int priority = INF;
												Request NewREQUEST = new Request((sr.request.to), neighbor, 3, DATA_SIZE_C, sr.request.completeTime , -1, getDistance(sr.request.to, neighbor),
														priority);
												PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
												ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
											}
											System.out.println("ReceiveToDoNodeID:" + ReceiveToDoNodeID);
										}

									}else if(sr.request.phase == 2){// 收到 Prepare
										VoteCountP.put(ReceiveToDoNodeID, VoteCountP.get(ReceiveToDoNodeID)+1);
										VoteP.get(ReceiveToDoNodeID).add(sr.request.completeTime);
										if(VoteCountP.get(ReceiveToDoNodeID) == NUM_OF_NODES - 2){
											if(CommitWaitQueue.contains(ReceiveToDoNodeID)||ReceiveToDoNodeID == L){
												Collections.sort(VoteP.get(ReceiveToDoNodeID));
												int StartTime = VoteP.get(ReceiveToDoNodeID).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2-1)-1);//VoteP的值是list所以要减一才能获得对应索引的值 收到2f-1个即可
												int L = 1;
												if(ReceiveToDoNodeID == L){
													StartTime = VoteP.get(ReceiveToDoNodeID).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);//主节点收到2f个
												}
												List<End> endList = new ArrayList<>(sr.request.to.getPeers());
												Collections.sort(endList);
												for(End neighbor:endList){
													int priority = INF;
													// if(QUEUEPREDICTMODE || PRIORITY_MODE){
													// 	priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(ReceiveToDoNodeID, neighbor.getNodeID(), 3));
													// }
													Request NewREQUEST = new Request((sr.request.to), neighbor, 3, DATA_SIZE_C, StartTime , -1, getDistance(sr.request.to, neighbor),
															priority);
													PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
													ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
												}
											}else{
												CommitWaitQueue.add(ReceiveToDoNodeID);
											}
										}
									}else if(sr.request.phase == 3){// 收到 Commit
										VoteCountC.put(ReceiveToDoNodeID, VoteCountC.get(ReceiveToDoNodeID)+1 );
										VoteC.get(ReceiveToDoNodeID).add(sr.request.completeTime);

										if(VoteCountC.get(ReceiveToDoNodeID) == NUM_OF_NODES - 1){
											Collections.sort(VoteC.get(ReceiveToDoNodeID));
											int PreTime = VoteC.get(ReceiveToDoNodeID).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);// 收到2f个即可再加上误差(几微秒误差消不掉)
											CONSENSUS_PRE_TEXT_FILE.println("Node:" + ReceiveToDoNodeID + " consensus Time Predicted:" + PreTime);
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
							if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("Phase:"+ sr.request.phase +"From:" + sr.request.from.getNodeID() + "EndID: "+ thisNodeID+ "occupationCycle:" + sr.request.completeTime/PROCESSCYCLE + " No:" + sr.request.FragmentNo);
							if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("firstHopDDL:"+ sr.firstHopDDL +"CYCLE:" + (sr.occupationCycles.keySet().size()-1)*CYCLE + "distanceGraph: "+ getDistance(sr.preNodeID, thisNodeID));
							sr.NetDevScheduleCycle.put(thisNodeID,sr.request.completeTime/PROCESSCYCLE);// 预测的抵达时间 节点接收
							System.out.println("Phase:"+ sr.request.phase + "EndID: "+ thisNodeID +"From:" + sr.request.from.getNodeID()+ "occupationCycle:" + sr.request.completeTime/PROCESSCYCLE + " No:" + sr.request.FragmentNo);
							if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("NetDevScheduleCycle: " + sr.NetDevScheduleCycle);
							SchedulingRequests.remove(sr);
							ScheduledRequestQueue.add(sr.request);
							sr = getRequestByPriority(sr,  true);
							if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.flush();
							break;
						}
					}
				}else{
					while (true){//对一个time_shift遍历所有节点检查是否有空闲资源，没有资源则增加time_shift
						// 第一种情况 确认处理时间
						int thisNodeID = sr.thisNodeID;
						if(sr.theCycleArrivalMap.containsKey(thisNodeID)){
							theCycleArrival = sr.theCycleArrivalMap.get(sr.thisNodeID);
						}
						else {
							System.out.println("ERROR THE CYCLE ARRIVAL MAP NOT FOUND");
						}
						if (NODE_MAP.get(thisNodeID).identify()!="End"){//未安排完成，继续安排
							if(!NetDevArrivalMap.get(thisNodeID).containsKey(theCycleArrival)){
								NetDevArrivalMap.get(thisNodeID).put(theCycleArrival, 1);
							}else{
								NetDevArrivalMap.get(thisNodeID).compute(theCycleArrival, (k, originNum) -> originNum + 1);
							}
							int occupationCycle = -1;// 预计占有的处理周期时隙
							if(checkQueueAvailable(thisNodeID, theCycleArrival)){//(不需要检查排队资源)下一节点有空闲但需要排队的带宽资源，安排
								int processCycleShift = 1;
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
									// // 从头开始检查节点资源
									sr.request.time_shift += processCycleShift;
								}
								else{//完成一个节点安排
									sr.occupationCycles.put(thisNodeID, occupationCycle);
									if(sr.preNodeID == sr.request.from.getNodeID()){sr.firstHopDDL = getNextCycleTime(occupationCycle*PROCESSCYCLE);}
									// 下一跳
									int prevNextDevID = thisNodeID;// 过去指向现在
									// 现在更新到下一跳
									if(sr.AllocatedSP == null){
										thisNodeID = getNextRouteNodeID(prevNextDevID,sr.request.to.getNodeID());
									}else{
										thisNodeID = sr.AllocatedSP.SwitchingPath.remove();
										// System.out.println("thisNodeID: "+thisNodeID+" From:"+sr.request.from.getNodeID()+" To:"+sr.request.to.getNodeID());
									}
									sr.preNodeID = prevNextDevID;
									sr.thisNodeID = thisNodeID;
									int NextNodePortID = ((NetDevCoreTable) NODE_MAP.get(prevNextDevID).getRoutingTable()).nodeMacPortMap.get(thisNodeID).get(1).InterfaceOut;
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
									if(NODE_MAP.get(prevNextDevID) instanceof DNNetDev){
										sr.TimePoint = getNextCycleTime(occupationCycle*PROCESSCYCLE) +
												(NetDevDequeueCycle.get(prevNextDevID).get(NextNodePortID).get(occupationCycle)*TransmissionDelay) +
												getDistance(prevNextDevID, thisNodeID);
									}else{
										sr.TimePoint = occupationCycle*PROCESSCYCLE +
												(NetDevDequeueCycle.get(prevNextDevID).get(NextNodePortID).get(occupationCycle)*TransmissionDelay) +
												getDistance(prevNextDevID, thisNodeID);
									}
									sr.TimePoint = getNextCycleTime(occupationCycle*PROCESSCYCLE) +
											(NetDevDequeueCycle.get(prevNextDevID).get(NextNodePortID).get(occupationCycle)*TransmissionDelay) +
											getDistance(prevNextDevID, thisNodeID);
									// 完成该安排确定下个无排队的抵达时间
									if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("From:" + sr.request.from.getNodeID() + "To:" + sr.request.to.getNodeID() + "prevNextDevID: "+ prevNextDevID+ "occupationCycle:"+occupationCycle  + " No:" + sr.request.FragmentNo);
									theCycleArrival = getProcessCycle(sr.TimePoint);
									sr.theCycleArrivalMap.put(sr.thisNodeID, theCycleArrival);

									// ReAssign(LeastTime) 折返重定向sr
									sr = getRequestByPriority(sr, false);
									// *关键语句*
								}
							}
						}
						else{//安排完成
							// TODO sr.request.time_shift会增加后续传输的SendEndQueueTime
							if(sr.request.FragmentNo==1) {
								sr.request.SetScheduleTime(sr.OriginalSendTime + sr.request.time_shift);
							}
							// 只有FragmentNo才设置了调度时间，其他消息包没有调度时间
							DEBUGGER_TEXT_FILE.println(" from:"+sr.request.from.getNodeID()+" to:"+sr.request.to.getNodeID()+" phase:"+sr.request.phase+" Time:"+sr.request.scheduledTime + "NO:" + sr.request.FragmentNo);
							DEBUGGER_TEXT_FILE.flush();
							// sr.request.completeTime = sr.firstHopDDL + (sr.occupationCycles.keySet().size()-1)*CYCLE + finalOutputDelay + getDistance(sr.preNodeID, thisNodeID) + EndMTUTransmissionDelay;
							sr.request.completeTime = theCycleArrival*PROCESSCYCLE;
							sr.TimePoint = sr.request.completeTime;
							int ReceiveToDoNodeID = sr.request.to.getNodeID();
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
									System.out.println("Request:"+sr.request + "CompletedTime:" + sr.TimePoint);
									TransmittingRequests.remove(sr.request.FragmentSource);
									if(sr.request.phase == 1){// 收到 PP
										GreedyReadyList.add((Integer)ReceiveToDoNodeID);
										if(QSIMULATEDANNEALINGMODE||RPP){
											// 收到PP的节点开始负责中继
											// TODO按优先级中继
											if(ExpLoss == -1){
												if(!GreedyToSendList.isEmpty()){
													int NodeIndex = GreedyToSendList.remove(0);
													int priority = 0;
													Request NewREQUEST = new Request(((End) NODE_MAP.get(ReceiveToDoNodeID)),((End) NODE_MAP.get(NodeIndex)),1,DATA_SIZE_PP, sr.request.completeTime, -1, getDistance(ReceiveToDoNodeID, NodeIndex),
															priority);
													PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
													ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
												}
											}else {
												if(!currentSolution_ForSchedule.MessageList.get(ReceiveToDoNodeID).isEmpty()) {
													for (int NodeID : currentSolution_ForSchedule.MessageList.get(ReceiveToDoNodeID)) {
														int priority = currentSolution_ForSchedule.MessageList.get(ReceiveToDoNodeID).indexOf(NodeID);
														Request NewREQUEST = new Request(((End) NODE_MAP.get(ReceiveToDoNodeID)), ((End) NODE_MAP.get(NodeID)), 1, DATA_SIZE_PP, sr.request.completeTime, -1, getDistance(ReceiveToDoNodeID, NodeID),
																priority);
														PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
														ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
													}
												}
											}
										}
										List<End> endList = new ArrayList<>(sr.request.to.getPeers());
										Collections.sort(endList);
										for(End neighbor:endList) {
											int priority = INF;
											Request NewREQUEST = new Request((sr.request.to), neighbor, 2, DATA_SIZE_P, sr.request.completeTime, -1, getDistance(sr.request.to, neighbor), priority);
											PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
											ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
										}
										if(!CommitWaitQueue.contains(ReceiveToDoNodeID)) {
											System.out.println("1ADD:" + ReceiveToDoNodeID);
											CommitWaitQueue.add(ReceiveToDoNodeID);
										}
										else {
											Collections.sort(VoteP.get(ReceiveToDoNodeID));
											for(End neighbor:endList){
												int priority = INF;
												Request NewREQUEST = new Request((sr.request.to), neighbor, 3, DATA_SIZE_C, sr.request.completeTime , -1, getDistance(sr.request.to, neighbor),
														priority);
												PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
												ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
											}
											System.out.println("ReceiveToDoNodeID:" + ReceiveToDoNodeID);
										}

									}else if(sr.request.phase == 2){// 收到 Prepare
										VoteCountP.put(ReceiveToDoNodeID, VoteCountP.get(ReceiveToDoNodeID)+1);
										VoteP.get(ReceiveToDoNodeID).add(sr.request.completeTime);
										if(VoteCountP.get(ReceiveToDoNodeID) == NUM_OF_NODES - 2){
											if(CommitWaitQueue.contains(ReceiveToDoNodeID)||ReceiveToDoNodeID == L){
												Collections.sort(VoteP.get(ReceiveToDoNodeID));
												int StartTime = VoteP.get(ReceiveToDoNodeID).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2-1)-1);//VoteP的值是list所以要减一才能获得对应索引的值 收到2f-1个即可
												int L = 1;
												if(ReceiveToDoNodeID == L){
													StartTime = VoteP.get(ReceiveToDoNodeID).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);//主节点收到2f个
												}
												List<End> endList = new ArrayList<>(sr.request.to.getPeers());
												Collections.sort(endList);
												for(End neighbor:endList){
													int priority = INF;
													// if(QUEUEPREDICTMODE || PRIORITY_MODE){
													// 	priority = currentSolution_ForSchedule.MessageList.indexOf(new messageFlow(ReceiveToDoNodeID, neighbor.getNodeID(), 3));
													// }
													Request NewREQUEST = new Request((sr.request.to), neighbor, 3, DATA_SIZE_C, StartTime , -1, getDistance(sr.request.to, neighbor),
															priority);
													PhaseQueue.get(ReceiveToDoNodeID).add(NewREQUEST);
													ReSetEarliestTransTime(ReceiveToDoNodeID, 0, true);
												}
											}else{
												CommitWaitQueue.add(ReceiveToDoNodeID);
											}
										}
									}else if(sr.request.phase == 3){// 收到 Commit
										VoteCountC.put(ReceiveToDoNodeID, VoteCountC.get(ReceiveToDoNodeID)+1 );
										VoteC.get(ReceiveToDoNodeID).add(sr.request.completeTime);

										if(VoteCountC.get(ReceiveToDoNodeID) == NUM_OF_NODES - 1){
											Collections.sort(VoteC.get(ReceiveToDoNodeID));
											int PreTime = VoteC.get(ReceiveToDoNodeID).get(((int)Math.floor(((NUM_OF_NODES-1)/3.0))*2)-1);// 收到2f个即可再加上误差(几微秒误差消不掉)
											CONSENSUS_PRE_TEXT_FILE.println("Node:" + ReceiveToDoNodeID + " consensus Time Predicted:" + PreTime);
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
							if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("Phase:"+ sr.request.phase +"From:" + sr.request.from.getNodeID() + "EndID: "+ thisNodeID+ "occupationCycle:" + sr.request.completeTime/PROCESSCYCLE + " No:" + sr.request.FragmentNo);
							if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("firstHopDDL:"+ sr.firstHopDDL +"CYCLE:" + (sr.occupationCycles.keySet().size()-1)*CYCLE + "distanceGraph: "+ getDistance(sr.preNodeID, thisNodeID));
							sr.NetDevScheduleCycle.put(thisNodeID,sr.request.completeTime/PROCESSCYCLE);// 预测的抵达时间 节点接收
							System.out.println("Phase:"+ sr.request.phase + "EndID: "+ thisNodeID +"From:" + sr.request.from.getNodeID()+ "occupationCycle:" + sr.request.completeTime/PROCESSCYCLE + " No:" + sr.request.FragmentNo);
							if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.println("NetDevScheduleCycle: " + sr.NetDevScheduleCycle);
							SchedulingRequests.remove(sr);
							ScheduledRequestQueue.add(sr.request);
							sr = getRequestByPriority(sr,  true);
							if(ENABLE_HOP_MEASURE)HOPMEASURE_TEXT_FILE.flush();
							break;
						}
					}
				}
			}while(sr != null);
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
	// EndSendQueueTime代表因为偏置产生的排队偏置
	public static int calculateFirstArriveTime(int StartTimePoint , int EndSendQueueTime, int time_shift, int prevDevID, int thisDevID){
		return  (StartTimePoint + time_shift + EndSendQueueTime + EndMTUTransmissionDelay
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
		Global_TransNextRequest();
		// sr出队
		ReSetToScheduleRequests();
		if(!RemoveFlag)SchedulingRequests.add(PREsr);// 如果完成分配就不需要继续安排所以出队
		sr = SchedulingRequests.peek();
		if(SchedulingRequests.isEmpty() && ToScheduleRequests.isEmpty()){
			if(ENABLE_SCHEDULED_RESULT)System.out.println("Clear Queue Finished");
		}else {
			if(ENABLE_TimePoint)System.out.println("LeastScheduleTime:" + LeastScheduleTime);
			if(ENABLE_TimePoint)System.out.println("TimePoint:" + sr.TimePoint + " From:" + sr.request.from.getNodeID() + " To:" + sr.request.to.getNodeID() + " Phase" + sr.request.phase + " ThisID" + sr.thisNodeID + " No:" + sr.request.FragmentNo );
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
				int preDDL = calculateFirstArriveTime(peek.OriginalSendTime, 0, peek.request.time_shift, peek.request.from.getNodeID(), getNextRouteNodeID(peek.request.from.getNodeID(), peek.request.to.getNodeID()));//下一节点接收的时间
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
		r.TotalFragment = (int) Math.ceil((double) r.dataSize / MSS);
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
	// }
	//     }
	public static void EndGreedyRPP(int SendNodeID, int Priority){
		if(!GreedyToSendList.isEmpty()) {
			int NodeID = GreedyToSendList.remove(0);
			if(SendNodeID == L && DetectNodeID == -1 && !((ElectEnd) NODE_MAP.get(NodeID)).CandidateFlag){//选中节点
				DetectNodeID = NodeID;
			}
			int priority = currentSolution_ForSchedule.MessageList.get(SendNodeID).indexOf(NodeID);
			int startTime = EndTransmissionStatus.get(SendNodeID).get(Priority);
			Request NewToSendREQUEST = new Request(((End) NODE_MAP.get(SendNodeID)), ((End) NODE_MAP.get(NodeID)), 1, DATA_SIZE_PP, startTime, -1, getDistance(SendNodeID, NodeID),
					priority);
			PhaseQueue.get(SendNodeID).add(NewToSendREQUEST);
			ReSetEarliestTransTime(SendNodeID, Priority, true);
		}
	}
	public static Request EndTransmitRequest(int SendNodeID, int Priority) {
		if(PhaseQueue.get(SendNodeID).isEmpty()){
			throw new IllegalStateException("Error PhaseQueue Empty");
		}
		Request NewSendingREQUEST = PhaseQueue.get(SendNodeID).remove();
		if (EndTransmissionStatus.get(SendNodeID).get(Priority) <= LeastScheduleTime) {
			// System.out.println("phase:" + NewREQUEST.phase + " From:" + NewREQUEST.from + " To:" + NewREQUEST.to);
			if (MTUMode) { 
				int NodeTransQueueDelay = 0;
				TCP ThePeerTCP = ((EndRoutingTable)NewSendingREQUEST.from.getRoutingTable()).TCPs.get(NewSendingREQUEST.to.getNodeID());
				SP ThePeerSP = null;
				if(PeerMPTCPMode){
					MPTCP ThePeerMPTCP = ((MPTCP)ThePeerTCP);
					if(ThePeerMPTCP.SPUnits.get(ThePeerMPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port).get(TS_LSP_ReceiverPort)) != null){
						ThePeerSP = ThePeerMPTCP.SPUnits.get(ThePeerMPTCP.SPort_RPort2SPLabel.get(MPTCP_Start_Port).get(TS_LSP_ReceiverPort)).clone();
					}
				}else {
					// TODO
					ThePeerSP = null;
				}
				for (Request r : DataFragment(NewSendingREQUEST)) {
					SchedulingRequest sr = new SchedulingRequest(r, NodeTransQueueDelay, ThePeerSP, Priority);
					int theCycleArrival = getProcessCycle(sr.TimePoint);
					sr.NetDevScheduleCycle.put(sr.preNodeID, theCycleArrival);// 预测的离开时间 节点发送
					r.SetSchedulingRequest(sr);
					ToScheduleRequests.add(sr);
					NodeTransQueueDelay += EndMTUTransmissionDelay;
					RequestNum++;
				}
				EndTransmissionStatus.get(SendNodeID).put(Priority, Math.max(EndTransmissionStatus.get(SendNodeID).get(Priority), LeastScheduleTime) + NodeTransQueueDelay);
			} else {
				// TODO BANDWITH
				// EndTransmissionStatus.put(L, EndTransmissionStatus.get(L)+NewRequests.size()*EndMTUTransmissionDelay);
				RequestNum++;
			}
			return NewSendingREQUEST;
		}else{
			throw new IllegalStateException("Error Sending Request");
		}
	}
	// 设置各个节点最早发送时间 用于快速检查PhaseQueue出队判断
	// 1.EndTransmitRequest发送后 isAdd == false
	// 2.加入新请求后 isAdd == true
	public static void ReSetEarliestTransTime(int SendNodeID, int Priority, boolean isAdd){
		Request NextRequest = PhaseQueue.get(SendNodeID).peek();
		if(isAdd) {//加入请求后和绝大多数发送后的情况，PhaseQueue.get(SendNodeID)是有序队列
			// System.out.println("EndTransmissionStatus: " + EndTransmissionStatus + "SendID" + SendNodeID + "Priority" + Priority + "isAdd" + isAdd);
			int NextAvailibleTransTime = EndTransmissionStatus.get(SendNodeID).get(1);
			int LeastPriority = 1;
			for (int thisPriority : EndTransmissionStatus.get(SendNodeID).keySet()) {
				int thisPriorityAvailibleTransTime = EndTransmissionStatus.get(SendNodeID).get(thisPriority);
				if (NextAvailibleTransTime > thisPriorityAvailibleTransTime) {
					LeastPriority = thisPriority;
					NextAvailibleTransTime = thisPriorityAvailibleTransTime;
				}
			}
			int EaliestTransTime = Math.max(NextRequest.startTime, NextAvailibleTransTime);
			EndEaliestTransTime.get(SendNodeID).put(LeastPriority, EaliestTransTime);
			if (EaliestEndTransTime > EaliestTransTime) {
				// TODO 存疑语句 如果该节点新的发送时间比全局发送触发时间更小则更新，否则无操作
				EaliestEndTransTime = EaliestTransTime;
				System.out.println("New EaliestEndTransTime:" + EaliestEndTransTime + "NextRequest:" + NextRequest);
			}
		}
		else {
			if (NextRequest != null) {
				int NextAvailibleTransTime = EndTransmissionStatus.get(SendNodeID).get(Priority);
				int EaliestTransTime = Math.max(NextRequest.startTime, NextAvailibleTransTime);
				EndEaliestTransTime.get(SendNodeID).put(Priority, EaliestTransTime);
				// 完成该节点的INF赋值后，从全网找最优
				EaliestEndTransTime = EndEaliestTransTime.values().stream()
						// flatMap 将所有终端ID对应的 Map<Priority, Time> 中的所有 Time 值，合并到一个单一的 Stream 中
						.flatMap(mapOfPriorities -> mapOfPriorities.values().stream())
						// 从这个包含所有 Time 值的 Stream 中找出最小值
						.min(Integer::compare)
						.orElse(INF);
				System.out.println("Old EaliestEndTransTime:" + EaliestEndTransTime);
			} else {
				//冒险isAdd为true时不可能走该语句
				//空队列时期
				if (Priority == 0) {
					throw new IllegalStateException("不该为0，发生冒险");
				}
				if (SendNodeID == L) {
					for (int ThisPriority : EndEaliestTransTime.get(SendNodeID).keySet()) {
						EndEaliestTransTime.get(SendNodeID).put(ThisPriority, INF);
					}
				} else {
					EndEaliestTransTime.get(SendNodeID).put(Priority, INF);
				}
				// 完成该节点的INF赋值后，从全网找最优
				EaliestEndTransTime = EndEaliestTransTime.values().stream()
						// flatMap 将所有终端ID对应的 Map<Priority, Time> 中的所有 Time 值，合并到一个单一的 Stream 中
						.flatMap(mapOfPriorities -> mapOfPriorities.values().stream())
						// 从这个包含所有 Time 值的 Stream 中找出最小值
						.min(Integer::compare)
						.orElse(INF);
				System.out.println("Old EaliestEndTransTime:" + EaliestEndTransTime);
			}
		}
	}
	// 检查下一个应当输出的请求并完成输出
	public static void Global_TransNextRequest(){
		if(LeastScheduleTime >= EaliestEndTransTime && LeastScheduleTime!=INF){// 当前时刻达到全局最早可发送时间，且该值不是终止时间
			for (Map.Entry<Integer, Map<Integer, Integer>> entry : EndEaliestTransTime.entrySet()) {
				if(LeastScheduleTime >= EaliestEndTransTime && LeastScheduleTime!=INF) {// 当前时刻达到全局最早可发送时间，且该值不是终止时间
					Integer id = entry.getKey();    // 获取键（终端ID）
					Map<Integer, Integer> Priority_Time = entry.getValue();
					List<Integer> GreedyRPPPriority = new ArrayList<>();
					for (Map.Entry<Integer, Integer> Priority_Time_entry : Priority_Time.entrySet()) {
						if (LeastScheduleTime >= EaliestEndTransTime && LeastScheduleTime != INF) {// 当前时刻达到全局最早可发送时间，且该值不是终止时间
							Integer priority = Priority_Time_entry.getKey(); // 获取值（最早发送时间）
							Integer time = Priority_Time_entry.getValue(); // 获取值（最早发送时间）
							if (time == EaliestEndTransTime) {
								Request SendingRequest = EndTransmitRequest(id, priority);
								ReSetEarliestTransTime(id, priority, false);// 发送后更新全局最早可发送时间
								// RPP调度
								if(SendingRequest.phase == 1 && RPP){
									GreedyRPPPriority.add(priority);
								}
							}
						}
					}
					if(ExpLoss == -1 && RPP){
						for(int Priority : GreedyRPPPriority){
							EndGreedyRPP(id, Priority);
						}
					}
				}
			}
		}
	}
}
