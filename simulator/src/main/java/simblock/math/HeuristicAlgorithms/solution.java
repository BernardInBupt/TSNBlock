package simblock.math.HeuristicAlgorithms;

import simblock.node.node.End;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static simblock.node.node.Node.NODE_MAP;
import static simblock.settings.SimulationConfiguration.L;
import static simblock.settings.SimulationConfiguration.SHUFFLERATIO;
import static simblock.simulator.Simulator.SIMULATED_ENDS;

public class solution{
	// TODO 相同的对象

	public List<messageFlow> MessageList = new ArrayList<>();// 消息调度优先级
	public static solution currentSolution_ForSchedule = new solution();
	// DEBUGGER_TEXT_FILE.println("Solution:" + newSolution.MessageList);
	public solution() {
		// 首先Phase 1消息流
		for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
			this.MessageList.add(new messageFlow(L, neighbor.getNodeID(), 1));
		}
		
		// 添加Phase 2的消息流
		for (End from: NODE_MAP.get(1).getRoutingTable().getPeers()) {
			for (End to: from.getRoutingTable().getPeers()) {
				this.MessageList.add(new messageFlow(from.getNodeID(), to.getNodeID(), 2));
			}
		}
		
		// 添加Phase 3的消息流
		for (End from: SIMULATED_ENDS) {
			for (End to: from.getRoutingTable().getPeers()) {
				this.MessageList.add(new messageFlow(from.getNodeID(), to.getNodeID(), 3));
			}
		}

		// 使用Collections.sort()进行排序，利用messageFlow类的compareTo方法
		Collections.sort(this.MessageList);
	}
	public solution(List<messageFlow> sMessageList) {// 进行一定程度的打乱
		this.MessageList = sMessageList;

	}
	public solution nextSolution() {
		List<messageFlow> deepCopiedList = new ArrayList<>();
		for (messageFlow MESSAGEFLOW : this.MessageList) {
			deepCopiedList.add(MESSAGEFLOW.deepCopy());
		}
		deepCopiedList = partialShuffleWithRandomSelection(deepCopiedList , SHUFFLERATIO);
		return new solution(deepCopiedList);
	}
	public static <T> List<T> partialShuffleWithRandomSelection(List<T> list, double shuffleRatio) {
		int shuffleCount = (int) (list.size() * shuffleRatio);
		List<T> retainedPart = new ArrayList<>(list);  // 创建原始列表的副本
		List<T> shufflePart = new ArrayList<>();

		Random random = new Random();

		// 随机选择元素添加到 shufflePart 并从 retainedPart 中移除
		for (int i = 0; i < shuffleCount; i++) {
			int index = random.nextInt(retainedPart.size());
			shufflePart.add(retainedPart.remove(index));
		}

		// 打乱选择的 一定比例的元素元素
		Collections.shuffle(shufflePart);

		// 将打乱的元素随机插入到保留部分
		for (T element : shufflePart) {
			int insertPosition = random.nextInt(retainedPart.size() + 1);  // 随机插入位置
			retainedPart.add(insertPosition, element);
		}

		return retainedPart;
	}

}

