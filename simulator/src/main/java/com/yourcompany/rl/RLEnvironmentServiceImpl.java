package com.yourcompany.rl;

import io.grpc.stub.StreamObserver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// 导入生成的 Protobuf 和 gRPC 类
import com.yourcompany.rl.RLEnvironmentProto.*; // 导入所有生成的 Protobuf 消息类 (Empty, State, Action, StepResult)
import simblock.math.HeuristicAlgorithms.messageFlow;
import com.yourcompany.rl.RLEnvironmentServiceGrpc; // 导入生成的 gRPC 服务类

// 导入 MyJavaRLAlgorithm 类
import com.yourcompany.rl.MyJavaRLAlgorithm; // 现在它是一个独立的类了

public class RLEnvironmentServiceImpl extends RLEnvironmentServiceGrpc.RLEnvironmentServiceImplBase {

	private MyJavaRLAlgorithm myJavaAlgorithm;

	public RLEnvironmentServiceImpl(MyJavaRLAlgorithm algorithm) {
		this.myJavaAlgorithm = algorithm;
	}

	@Override
	public void reset(Empty request, StreamObserver<State> responseObserver) {
		System.out.println("Java Env: Received Reset request.");
		myJavaAlgorithm.reset();
		double[] initialStateData = myJavaAlgorithm.getCurrentState();
		State state = State.newBuilder()
				.addAllData(Arrays.stream(initialStateData).boxed().toList())
				.build();
		responseObserver.onNext(state);
		responseObserver.onCompleted();
		System.out.println("Java Env: Sent initial state: " + Arrays.toString(initialStateData));
	}

	@Override
	public void step(Action request, StreamObserver<StepResult> responseObserver) {
		System.out.println("Java Env: Received Step request with action: \n" );
		List<simblock.math.HeuristicAlgorithms.messageFlow> action = new ArrayList<>();
		// 遍历所有message_flow
		for (MessageFlow flow : request.getMessageFlowsList()) {
			System.out.printf("FromNode: %d, ToNode: %d, Phase: %d\n",
					flow.getFromNodeId(),
					flow.getToNodeId(),
					flow.getPhase());
			action.add(new messageFlow(flow.getFromNodeId(), flow.getToNodeId(), flow.getPhase()));
		}
		MyJavaRLAlgorithm.StepResult algorithmResult = myJavaAlgorithm.step(action);

		State nextState = State.newBuilder()
				.addAllData(Arrays.stream(algorithmResult.nextState).boxed().toList())
				.build();

		StepResult stepResult = StepResult.newBuilder()
				.setNextState(nextState)
				.setReward(algorithmResult.reward)
				.setDone(algorithmResult.done)
				.build();
		responseObserver.onNext(stepResult);
		responseObserver.onCompleted();
		System.out.println("Java Env: Sent step result: " + algorithmResult.reward + ", done: " + algorithmResult.done);
	}
}