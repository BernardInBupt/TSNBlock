package com.yourcompany.rl;

import TSNBlock.math.HeuristicAlgorithms.messageFlow;
import TSNBlock.math.HeuristicAlgorithms.solution;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static TSNBlock.math.HeuristicAlgorithms.solution.currentSolution_ForSchedule;
import static TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue.ScheduleMain;
import static TSNBlock.settings.SimulationConfiguration.*;

public class MyJavaRLAlgorithm {
    // 用于存储消息流及其权重的内部类
    private static class MessageFlowWithWeight {
        messageFlow flow;
        double weight;
        
        MessageFlowWithWeight(messageFlow flow, double weight) {
            this.flow = flow;
            this.weight = weight;
        }
    }
    private static solution OrderSolution = new solution();

	private double[] currentState;
	private int stepCount;
	private int BestTryCount;// 最优尝试次数
	private final int MAX_STEPS = 500;

	public MyJavaRLAlgorithm() {
		this.currentState = new double[]{0.0, 0.0};
		this.stepCount = 0;
	}

	public void reset() {
		if(ENABLE_AGENT_OUTPUT)System.out.println("  [Algorithm] Resetting environment...");

		// this.currentState = new double[]{
		// 		ThreadLocalRandom.current().nextDouble(-0.1, 0.1),
		// 		ThreadLocalRandom.current().nextDouble(-0.1, 0.1)
		// };
		this.currentState = new double[]{0.0, 0.0, 0.0, 0.0};//节点数 最优解 次优解 最优解次数
		this.currentState[0] = NUM_OF_NODES;
		this.stepCount = 0;
		this.BestTryCount = 0;
	}

	public double[] getCurrentState() {
		return currentState;
	}

	public StepResult step(List<Double> action) {
		if(ENABLE_Server_OUTPUT)System.out.println("  [Algorithm] Executing action: " + action);
		double reward;
		boolean done = false;
		currentState[0] = NUM_OF_NODES;

		// 获取当前默认顺序的MessageList
		// List<messageFlow> originalList = new ArrayList<>(OrderSolution.MessageList);
		List<messageFlow> originalList = new ArrayList<>();
		if(ENABLE_AGENT_OUTPUT)System.out.println("Order MessageList:" + originalList);

		// 创建一个带权重的消息流列表
		List<MessageFlowWithWeight> weightedFlows = new ArrayList<>();
		// for (int i = 0; i < originalList.size() && i < action.size(); i++) {
		// 	weightedFlows.add(new MessageFlowWithWeight(originalList.get(i), action.get(i)));
		// }
		
		// 根据权重排序（从大到小）
		Collections.sort(weightedFlows, (a, b) -> Double.compare(b.weight, a.weight));
		
		// 提取排序后的消息流列表
		List<messageFlow> sortedFlows = new ArrayList<>();
		for (MessageFlowWithWeight weighted : weightedFlows) {
			sortedFlows.add(weighted.flow);
		}
		
		// 更新MessageList
		// currentSolution_ForSchedule.MessageList = sortedFlows;
		if(ENABLE_AGENT_OUTPUT)System.out.println("Weight MessageList:" + sortedFlows);
		int PreDictTime = ScheduleMain(PBFTBLOCKINTERVAL, true);
		if(currentState[1] == 0){
			currentState[1] = PreDictTime;
		}
		if(PreDictTime + CYCLE < currentState[1]){//更新最优解
			BestTryCount = stepCount;
			currentState[2] = currentState[1];
			currentState[1] = PreDictTime;
			currentState[3] = 0;
			reward = 5.0;
		}else{
			reward = -0.1;
			currentState[3] ++;
		}

		if (currentState[3] > 50) {// 局部最优
			reward = 20.0;
			done = true;
			System.out.println("BestTryCount: " + BestTryCount);
		}

		if (stepCount++ >= MAX_STEPS) {
			BestTryCount = MAX_STEPS;
			done = true;
			reward = -10.0;
			System.out.println("BestTryCount: " + BestTryCount);
		}
		currentState[0] = currentState[0]/100;
		currentState[1] = currentState[0]/100000;
		currentState[2] = currentState[0]/100000;
		currentState[3] = currentState[0]/100;

		if(ENABLE_AGENT_OUTPUT)System.out.println("  [Algorithm] New state: " + Arrays.toString(currentState) + ", Reward: " + reward + ", Done: " + done);
		return new StepResult(currentState, reward, done);
	}

	public static class StepResult { // 保持为静态内部类
		public double[] nextState;
		public double reward;
		public boolean done;

		public StepResult(double[] nextState, double reward, boolean done) {
			this.nextState = nextState;
			this.reward = reward;
			this.done = done;
		}
	}
}