package com.yourcompany.rl;

import simblock.math.HeuristicAlgorithms.messageFlow;

import java.util.Arrays;
import java.util.List;

import static simblock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue.ScheduleMain;
import static simblock.settings.SimulationConfiguration.PBFTBLOCKINTERVAL;

public class MyJavaRLAlgorithm {
	private double[] currentState;
	private int stepCount;
	private final int MAX_STEPS = 100;

	public MyJavaRLAlgorithm() {
		this.currentState = new double[]{0.0, 0.0};
		this.stepCount = 0;
	}

	public void reset() {
		System.out.println("  [Algorithm] Resetting environment...");
		// this.currentState = new double[]{
		// 		ThreadLocalRandom.current().nextDouble(-0.1, 0.1),
		// 		ThreadLocalRandom.current().nextDouble(-0.1, 0.1)
		// };
		this.currentState = new double[]{0.0, 0.0, 0.0};
		this.stepCount = 0;
	}

	public double[] getCurrentState() {
		return currentState;
	}

	public StepResult step(List<messageFlow> action) {
		System.out.println("  [Algorithm] Executing action: " + action);
		double reward = -0.1;
		boolean done = false;


		int PreDictTime = ScheduleMain(PBFTBLOCKINTERVAL, true);
		currentState[0] = PreDictTime;
		if(PreDictTime < currentState[1]){//更新最优解
			currentState[1] = PreDictTime;
			currentState[2] = 0;
			reward = 1.0;
		}else{
			reward = -0.1;
			currentState[2] ++;
		}

		if (currentState[2] > 50) {// 局部最优
			reward = 10.0;
			done = true;
		}

		if (stepCount++ >= MAX_STEPS) {
			done = true;
			reward = -5.0;
		}

		System.out.println("  [Algorithm] New state: " + Arrays.toString(currentState) + ", Reward: " + reward + ", Done: " + done);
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