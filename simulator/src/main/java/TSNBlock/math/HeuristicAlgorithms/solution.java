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


		List<Integer> shufflePart = new ArrayList<>();
		Random random = new Random();

		// 随机选择节点元素添加到 shufflePart
		while (shufflePart.size() < shuffleCount) {
			int NodeIndex = random.nextInt(SolutionSize)+1;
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


		// 打乱选择的 一定比例的元素元素
		Collections.shuffle(shufflePart);

		// 将打乱的元素随机插入到保留部分
		int TotalNode = ReturnSolution.size();
		for (int element : shufflePart) {
			int insertXPosition = random.nextInt(TotalNode) + 1 ;  // 随机插入的发送节点位置 不是索引
			int insertYPosition = random.nextInt(ReturnSolution.get(insertXPosition).size() + 1) ;  // 随机插入的发生顺序 是是索引
			ReturnSolution.get(insertXPosition).add(insertYPosition, element);
		}

		return ReturnSolution;
	}

}

