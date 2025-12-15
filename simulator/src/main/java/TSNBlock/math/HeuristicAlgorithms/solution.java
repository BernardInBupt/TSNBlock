package TSNBlock.math.HeuristicAlgorithms;

import TSNBlock.node.node.End;
import TSNBlock.node.structure.QueueTime;

import java.util.*;

import static TSNBlock.node.node.End.messageScheduled;
import static TSNBlock.node.node.Node.NODE_MAP;
import static TSNBlock.settings.SimulationConfiguration.L;
import static TSNBlock.settings.SimulationConfiguration.SHUFFLERATIO;
import static TSNBlock.simulator.Simulator.SIMULATED_ENDS;

public class solution{
	// TODO 相同的对象

	public Map<Integer, List<Integer>> MessageList = new HashMap<>();// 消息调度优先级
	public static solution currentSolution_ForSchedule = new solution();
	// DEBUGGER_TEXT_FILE.println("Solution:" + newSolution.MessageList);
	public solution() {
		// Phase 1消息流
		for (End end: SIMULATED_ENDS) {
			this.MessageList.put(end.getNodeID(),new ArrayList<>());
		}
		for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
			this.MessageList.get(L).add(neighbor.getNodeID());
		}
		Collections.sort(this.MessageList.get(L));
	}
	public solution(Map<Integer, List<Integer>> sMessageList) {// 进行一定程度的打乱
		this.MessageList = sMessageList;

	}
	public solution nextSolution() {
		// 1. 创建一个新的 Map 来存放深拷贝的结果
		Map<Integer, List<Integer>> deepCopiedSolution = new HashMap<>();
		// 2. 遍历原 Map 的 entry set
		for (Map.Entry<Integer, List<Integer>> TheEntry : this.MessageList.entrySet()) {
			Integer key = TheEntry.getKey();
			List<Integer> originalList = TheEntry.getValue();
			// 3. 关键修正：对 List<Integer> 进行深拷贝
			//    对于包含 Integer 对象的列表，只需创建新的 ArrayList，
			//    Integer 是不可变的，引用拷贝即可实现深拷贝效果。
			List<Integer> deepCopyOfList = new ArrayList<>(originalList);
			deepCopiedSolution.put(key, deepCopyOfList);
		}
		// 4. 对深拷贝后的 Solution 进行部分打乱操作
		deepCopiedSolution = partialShuffleWithRandomSelection(deepCopiedSolution , SHUFFLERATIO);
		// 5. 返回新的 solution 对象
		return new solution(deepCopiedSolution);
	}
	public static Map<Integer, List<Integer>> partialShuffleWithRandomSelection(Map<Integer, List<Integer>> TheSolution, double shuffleRatio) {
		int SolutionSize = 0;
		for (Map.Entry<Integer, List<Integer>> TheEntry : TheSolution.entrySet()) {
			SolutionSize += TheEntry.getValue().size();
		}
		int shuffleCount = (int) (SolutionSize * shuffleRatio);
		// 创建原始的副本
		// 1. 创建一个新的 Map 来存放深拷贝的结果
		Map<Integer, List<Integer>> ReturnSolution = new HashMap<>();


		// 2. 遍历原 Map 的 entry set
		for (Map.Entry<Integer, List<Integer>> TheEntry : TheSolution.entrySet()) {
			Integer key = TheEntry.getKey();
			List<Integer> originalList = TheEntry.getValue();
			// 3. 关键修正：对 List<Integer> 进行深拷贝
			//    对于包含 Integer 对象的列表，只需创建新的 ArrayList，
			//    Integer 是不可变的，引用拷贝即可实现深拷贝效果。
			List<Integer> deepCopyOfList = new ArrayList<>(originalList);
			ReturnSolution.put(key, deepCopyOfList);
		}

		printAsListOfLists(ReturnSolution);

		List<Integer> shufflePart = new ArrayList<>();
		Random random = new Random();

		// 随机选择节点元素添加到 shufflePart
		while (shufflePart.size() < shuffleCount) {
			int NodeIndex = random.nextInt(SolutionSize)+1+1;
			if(!shufflePart.contains(NodeIndex)){
				shufflePart.add(NodeIndex);
			}
		}
		// 遍历原 Map 的 entry set 移除元素，相当于进入 shufflePart
		for (Integer element : shufflePart) {
			boolean DetectRemoveFlag = false;
			for (Map.Entry<Integer, List<Integer>> TheEntry : ReturnSolution.entrySet()) {
				if(ReturnSolution.get(TheEntry.getKey()).contains(element)){
					ReturnSolution.get(TheEntry.getKey()).remove(element);
					DetectRemoveFlag = true;
					break;
				}
			}
			if(!DetectRemoveFlag){
				System.out.println("Removing Failed");
			}
		}

		printAsListOfLists(ReturnSolution);
		System.out.println("--- shufflePart ---");
		System.out.println(shufflePart);
		// 打乱选择的 一定比例的元素元素
		Collections.shuffle(shufflePart);

		// 将打乱的元素随机插入到保留部分
		System.out.println("--- shufflePart ---");
		System.out.println(shufflePart);
		int TotalNode = ReturnSolution.size();
		for (Integer element : shufflePart) {
			if(ReturnSolution.get(L).isEmpty()){
				ReturnSolution.get(L).add(element);
				continue;
			}
			int insertXPosition;
			do {
				insertXPosition = random.nextInt(TotalNode) + 1;  // 随机插入的发送节点位置ID 不是索引
			}while(insertXPosition == element);//自己不能发给自己
			int insertYPosition = random.nextInt(ReturnSolution.get(insertXPosition).size() + 1) ;  // 随机插入的发生顺序 是索引
			ReturnSolution.get(insertXPosition).add(insertYPosition, element);
			while(hasCycle(ReturnSolution)){// 无环
				ReturnSolution.get(insertXPosition).remove(element);
				insertXPosition = random.nextInt(TotalNode) + 1;  // 随机插入的发送节点位置ID 不是索引
				insertYPosition = random.nextInt(ReturnSolution.get(insertXPosition).size() + 1) ;  // 随机插入的发生顺序 是索引
				ReturnSolution.get(insertXPosition).add(insertYPosition, element);
			}

		}
		printAsListOfLists(ReturnSolution);

		checkMessageListContainOne(ReturnSolution);
		return ReturnSolution;
	}
	// // 检查是否有环
	// public static boolean CheckRing(Map<Integer, List<Integer>> ReturnSolution, int SendNodeID, int ReceiveNodeID) {
	// 	for (Map.Entry<Integer, List<Integer>> TheEntry : ReturnSolution.entrySet()) {
	// 		if(ReturnSolution.get(TheEntry.getKey()).contains(SendNodeID)){// 寻找是否已安排
	// 			if(TheEntry.getKey()==ReceiveNodeID){
	// 				return true;
	// 			}
	// 		}
	// 	}
	// 	return false;
	// }
	/**
	 * 检查给定的发送/接收 Map 中是否存在环。
	 * @param solution Map<发送节点ID, List<接收节点ID>>
	 * @return 如果存在环，返回 true；否则返回 false。
	 */
	public static boolean hasCycle(Map<Integer, List<Integer>> solution) {

		// 集合 1: 正在递归访问的节点 (灰色)
		Set<Integer> visiting = new HashSet<>();

		// 集合 2: 已完成访问的节点 (黑色)
		Set<Integer> visited = new HashSet<>();

		// 获取所有潜在的节点 (发送节点和接收节点)
		Set<Integer> allNodes = new HashSet<>(solution.keySet());
		for (List<Integer> receivers : solution.values()) {
			allNodes.addAll(receivers);
		}

		// 遍历所有节点，确保所有组件都被检查
		for (Integer node : allNodes) {
			if (!visited.contains(node)) {
				if (dfsCheckCycle(node, solution, visiting, visited)) {
					return true; // 发现环
				}
			}
		}

		return false; // 遍历完所有节点，未发现环
	}

	private static boolean dfsCheckCycle(
			Integer u,
			Map<Integer, List<Integer>> graph,
			Set<Integer> visiting,
			Set<Integer> visited)
	{
		// 1. 如果当前节点 u 已经在 'visiting' 集合中，说明找到了一个环。
		if (visiting.contains(u)) {
			return true;
		}

		// 2. 如果当前节点 u 已经被访问完成，说明它的子树没有环，可以跳过。
		if (visited.contains(u)) {
			return false;
		}

		// 3. 将 u 加入 'visiting' 集合，标记为正在访问中 (灰色)。
		visiting.add(u);

		// 获取节点 u 的所有邻接节点 (即接收节点)
		// 必须处理 u 在 Map 中没有对应 entry 的情况 (即 u 只是接收节点)
		List<Integer> neighbors = graph.getOrDefault(u, Collections.emptyList());

		// 4. 递归访问 u 的所有邻接节点 v
		for (Integer v : neighbors) {
			if (dfsCheckCycle(v, graph, visiting, visited)) {
				return true; // 子递归发现环，立即返回
			}
		}

		// 5. u 的所有子节点都已遍历完毕且没有环，将 u 状态从 'visiting' (灰色) 转移到 'visited' (黑色)。
		visiting.remove(u);
		visited.add(u);

		return false;
	}
	// 检查主节点是否被包含了
	public static void checkMessageListContainOne(Map<Integer, List<Integer>> messageList) {

		// 使用 stream.anyMatch 检查是否存在任何一个 List 满足包含 1 的条件
		boolean containsOne = messageList.values().stream()
				.anyMatch(list -> list.contains(1));
		if (containsOne) {
			// 发现包含 1 的情况，执行报错逻辑
			throw new IllegalArgumentException("错误：MessageList中发现有List包含元素 1。");
		}
		System.out.println("检查通过：所有 List 都不包含元素 1。");
	}
	// 转成list打印messageList
	public static void printAsListOfLists(Map<Integer, List<Integer>> messageList) {

		// 1. 获取 Map 中所有的值 (List<Integer>)
		List<List<Integer>> listOfLists = new ArrayList<>(messageList.values());

		// 2. 打印转换后的 List
		System.out.println("--- 转换成 List<List<Integer>> ---");
		System.out.println(listOfLists);
	}
}

