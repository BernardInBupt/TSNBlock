// package TSNBlock.math.HeuristicAlgorithms;
//
// import TSNBlock.node.node.End;
// import TSNBlock.simulator.Simulator;
//
// import java.util.*;
// import java.util.stream.Collectors;
//
// import static TSNBlock.node.node.Node.NODE_MAP;
// import static TSNBlock.node.routing.AbstractRoutingTable.getDistance;
// import static TSNBlock.node.routing.AbstractRoutingTable.getIdOfNext;
// import static TSNBlock.settings.SimulationConfiguration.*;
// import static TSNBlock.settings.SimulationConfiguration.CYCLE;
// import static TSNBlock.simulator.Simulator.getSimulatedEnds;
//
// public class InitialSolutionGenerate {
// 	public static List<messageFlow> selectHighPriorityPackets() {
// 		List<messageFlow> priorityPackets = new ArrayList<>();
// 		calculatePBFTPhaseDelay(priorityPackets);
//
// 		return priorityPackets;
// 	}
// 	// 函数低效，但是足够
// 	public static int calculatePBFTPhaseDelay(List<messageFlow> priorityPackets) {
// 		// 初始化
// 		int size = Simulator.getSimulatedEnds().size();
// 		int[][] Delay_PP = new int[size][size];
// 		int[][] Delay_P = new int[size][size];
// 		int[][] Delay_C = new int[size][size];
// 		for (int i = 0; i < size; i++) {
// 			for (int j = 0; j < size; j++) {
// 				Delay_PP[i][j] = INF;
// 				Delay_P[i][j] = INF;
// 				Delay_C[i][j] = INF;
// 			}
// 		}
// 		int L = 0;// 主节点
// 		Map<Integer, Integer> C_Start = new HashMap<>();// Commit 开始节点
// 		//phase == 1
// 		for(End neighbor:((End)NODE_MAP.get(L+1)).getPeers()){
// 			Delay_PP[L][neighbor.getNodeID()-1] = calculateDelay(L+1,neighbor.getNodeID(),0);
// 		}
// 		//phase == 2
// 		for(End sendNode:((End)NODE_MAP.get(L+1)).getPeers()){
// 			for(End receivedNode:sendNode.getPeers()){
// 				Delay_P[sendNode.getNodeID()-1][receivedNode.getNodeID()-1] = Delay_PP[L][sendNode.getNodeID()-1] + calculateDelay(sendNode.getNodeID(),receivedNode.getNodeID(),Delay_PP[L][sendNode.getNodeID()-1]);
// 			}
// 		}
// 		int n = (int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) * 2 - 1;
// 		int[] Start_C = new int[size];
// 		Start_C[L] = getNthCommunicationDelay(Delay_P, L , n + 1);
// 		for(int i = 1; i < size; i++){
// 			Start_C[i] = getNthCommunicationDelay(Delay_P, i , n);
// 		}
// 		//phase == 3
// 		for(End sendNode: getSimulatedEnds()){
// 			for(End receivedNode:sendNode.getPeers()){
// 				Delay_C[sendNode.getNodeID()-1][receivedNode.getNodeID()-1] = Start_C[sendNode.getNodeID()-1] + calculateDelay(sendNode.getNodeID(),receivedNode.getNodeID(),Start_C[sendNode.getNodeID()-1]);
// 			}
// 		}
// 		n = (int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) * 2;// 2f
// 		int[] End_C = new int[size];
// 		for(int i = 0; i < size; i++){
// 			End_C[i] = getNthCommunicationDelay(Delay_C, i , n);
// 		}
// 		n = (int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) + 1;// f + 1
//
// 		// 1. 将数组转换为列表并排序
// 		List<Integer> sortedList = Arrays.stream(End_C).boxed().sorted().collect(Collectors.toList());
//
// 		// 2. 返回第 f+1 小的值
// 		int EndTime = sortedList.get(n);
// 		List<Integer> FinishedCommit = new ArrayList<>();
// 		for(int i = 0; i < size; i++){
// 			if (End_C[i] != INF) {  // 排除自身并确保时延有效
// 				if(End_C[i] <= EndTime){
// 					FinishedCommit.add(i);
// 				}
// 			}else {System.out.println("Error: INF");}
// 		}
// 		Set<Integer> FinishedPrepared = new HashSet<>();// 正常情况会是全部节点，理想情况会少一两个
// 		for (Integer ReicevedNodeIndex : FinishedCommit) {
// 			List<Integer> TempFinishedPrepared = getMatchDelayIndex(Delay_C, ReicevedNodeIndex, End_C[ReicevedNodeIndex], 3);
// 			FinishedPrepared.addAll(TempFinishedPrepared);
// 			for (Integer SendNodeIndex : TempFinishedPrepared) {
// 				priorityPackets.add(new messageFlow(SendNodeIndex+1,ReicevedNodeIndex+1,3));
// 			}
// 		}
// 		Set<Integer> FinishedPrePrepared = new HashSet<>();// 正常情况会是全部节点，理想情况也不会少
// 		for (Integer ReicevedNodeIndex : FinishedPrepared) {
// 			List<Integer> TempFinishedPrePrepared = getMatchDelayIndex(Delay_P, ReicevedNodeIndex, Start_C[ReicevedNodeIndex], 2);
// 			FinishedPrePrepared.addAll(TempFinishedPrePrepared);
// 			for (Integer SendNodeIndex : TempFinishedPrePrepared) {
// 				priorityPackets.add(new messageFlow(SendNodeIndex+1,ReicevedNodeIndex+1,2));
// 			}
// 		}
// 		for (Integer ReicevedNodeIndex : FinishedPrePrepared) {
// 			priorityPackets.add(new messageFlow(L+1,ReicevedNodeIndex+1,1));
// 		}
//
// 		return EndTime;
// 	}
// 	public static int getNthCommunicationDelay(int[][] Delay, int ReceivedNodeIndex, int n) {
// 		// 创建一个 List 来存储节点到指定节点的通信时延
// 		List<Integer> delays = new ArrayList<>();
//
// 		for (int i = 0; i < NUM_OF_NODES; i++) {
// 			if (i != ReceivedNodeIndex && Delay[i][ReceivedNodeIndex] != INF) {  // 排除自身并确保时延有效
// 				delays.add(Delay[i][ReceivedNodeIndex]);
// 			}
// 		}
//
// 		// 对时延列表进行排序
// 		Collections.sort(delays);
// 		System.out.println("List:" + delays + " n:" + delays.get(n));
// 		// 返回第 n 个最小的时延
// 		return delays.get(n);
// 	}
// 	public static List<Integer> getMatchDelayIndex(int[][] Delay, int ReceivedNodeIndex, int delay, int phase) {
// 		// 创建一个 List 来存储节点到指定节点的通信时延
// 		List<Integer> Index = new ArrayList<>();
// 		List<Integer> TempIndex = new ArrayList<>();
// 		int n;
// 		if (phase == 2){
// 			n = (int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) * 2 - 1;//2f -1
// 			if(ReceivedNodeIndex == 0){
// 				n = (int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) * 2;// 2f
// 			}
// 		}else{
// 			n = (int) Math.floor(((NUM_OF_NODES - 1) / 3.0)) * 2;// 2f
// 		}
// 		for (int i = 0; i < NUM_OF_NODES; i++) {
// 			if (i != ReceivedNodeIndex && Delay[i][ReceivedNodeIndex] != INF) {  // 排除自身并确保时延有效
// 				if(Delay[i][ReceivedNodeIndex] < delay){
// 					Index.add(i);
// 				}else if(Delay[i][ReceivedNodeIndex] == delay){
// 					TempIndex.add(i);
// 				}
// 			}
// 		}
// 		for (int i = 0; i < TempIndex.size(); i++) {
// 			if(Index.size()==n){
// 				break;
// 			}else{
// 				Index.add(TempIndex.get(i));
// 			}
// 		}
// 		// 返回第 n 个最小的时延
// 		return Index;
// 	}
// 	public static int calculateDelay(int fromID, int toID, int startTime) {
// 		List<Integer> delays = new ArrayList<>();
// 		int sendID = fromID;
// 		int nextID = getIdOfNext(fromID, toID);
// 		// 端点到交换机
// 		if(Objects.equals(NODE_MAP.get(sendID).identify(), "End")){
// 			if(Objects.equals(NODE_MAP.get(nextID).identify(), "NetDev")){
// 				int delay = getDistance(sendID, nextID);
// 				if(startTime%CYCLE + delay > CYCLE){// 多出来的超过一个Cycle
// 					delay = 2*CYCLE - startTime%CYCLE;
// 				}else{
// 					delay = CYCLE - startTime%CYCLE;
// 				}
// 				delays.add(delay);
// 			}else{
// 				System.out.println("1Error Wrong Type");
// 			}
// 		}else {
// 			System.out.println("1Error Wrong Type");
// 		}
// 		// 交换机到交换机
// 		sendID = nextID;
// 		nextID = getIdOfNext(nextID, toID);
// 		while(Objects.equals(NODE_MAP.get(nextID).identify(), "NetDev")){
// 			if(Objects.equals(NODE_MAP.get(sendID).identify(), "NetDev")){
// 				int delay = getDistance(sendID, nextID);
// 				if(delay > CYCLE){
// 					delay = CYCLE;
// 					System.out.println("2Error Distance:"+delay);
// 				}
// 				delays.add(delay);
// 			}else {
// 				System.out.println("2Error Wrong Type");
// 			}
// 			sendID = nextID;
// 			nextID = getIdOfNext(nextID, toID);
// 		}
// 		// 交换机到终端
// 		if(Objects.equals(NODE_MAP.get(sendID).identify(), "NetDev")){
// 			if(Objects.equals(NODE_MAP.get(nextID).identify(), "End")){
// 				int delay = getDistance(sendID, nextID);
// 				delays.add(delay);
// 			}else{
// 				System.out.println("3Error Wrong Type");
// 			}
// 		}else {
// 			System.out.println("3Error Wrong Type");
// 		}
// 		return delays.stream().mapToInt(Integer::intValue).sum();
// 	}
// }
