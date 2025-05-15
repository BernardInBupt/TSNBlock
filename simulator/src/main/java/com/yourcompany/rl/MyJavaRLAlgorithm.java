package com.yourcompany.rl;

import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;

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
		this.currentState = new double[]{
				ThreadLocalRandom.current().nextDouble(-0.1, 0.1),
				ThreadLocalRandom.current().nextDouble(-0.1, 0.1)
		};
		this.stepCount = 0;
	}

	public double[] getCurrentState() {
		return currentState;
	}

	public StepResult step(int action) {
		System.out.println("  [Algorithm] Executing action: " + action);
		double reward = -0.1;
		boolean done = false;

		if (action == 0) { // Action 0: Move towards target
			currentState[0] += 0.05;
			currentState[1] += 0.05;
		} else if (action == 1) { // Action 1: Move away from target
			currentState[0] -= 0.05;
			currentState[1] -= 0.05;
		}

		if (currentState[0] > 0.8 && currentState[1] > 0.8) {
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