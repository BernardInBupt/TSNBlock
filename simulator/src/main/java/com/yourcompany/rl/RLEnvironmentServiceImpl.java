package com.yourcompany.rl;

import io.grpc.stub.StreamObserver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors; // 用于方便地处理流

// 导入生成的 Protobuf 和 gRPC 类
import com.yourcompany.rl.RLEnvironmentProto.*; // 导入所有生成的 Protobuf 消息类
import simblock.math.HeuristicAlgorithms.messageFlow; // 导入消息流定义
import com.yourcompany.rl.RLEnvironmentServiceGrpc; // 导入生成的 gRPC 服务类

// 导入 MyJavaRLAlgorithm 类
import com.yourcompany.rl.MyJavaRLAlgorithm;

// *** 新增：导入 AbstractRoutingTable 以访问 distanceGraph ***
import simblock.node.routing.AbstractRoutingTable;

import static simblock.settings.SimulationConfiguration.ENABLE_Server_OUTPUT;

public class RLEnvironmentServiceImpl extends RLEnvironmentServiceGrpc.RLEnvironmentServiceImplBase {

	private MyJavaRLAlgorithm myJavaAlgorithm;

	public RLEnvironmentServiceImpl(MyJavaRLAlgorithm algorithm) {
		this.myJavaAlgorithm = algorithm;
	}

	@Override
	// *** 修改：reset 方法的返回类型从 State 改为 ResetResponse ***
	public void reset(Empty request, StreamObserver<ResetResponse> responseObserver) {
		if(ENABLE_Server_OUTPUT)System.out.println("Java Env: Received Reset request.");

		// 1. 调用算法的 reset 方法获取初始状态数据
		myJavaAlgorithm.reset();
		double[] initialStateData = myJavaAlgorithm.getCurrentState();

		// 2. 构建 initial_observation (State 消息)
		State initialObservation = State.newBuilder()
				.addAllData(Arrays.stream(initialStateData).boxed().collect(Collectors.toList()))
				.build();

		// 3. *** 新增：构建 distance_graph (Matrix 消息) ***
		Matrix distanceGraphProto;
		if (AbstractRoutingTable.distanceGraph != null && AbstractRoutingTable.distanceGraph.length > 0 && AbstractRoutingTable.distanceGraph[0] != null) {
			int rows = AbstractRoutingTable.distanceGraph.length;
			int cols = AbstractRoutingTable.distanceGraph[0].length; // 假设所有行都有相同的列数
			List<Integer> flattenedData = new ArrayList<>();
			for (int[] row : AbstractRoutingTable.distanceGraph) {
				for (int val : row) {
					// flattenedData.add(val);
					flattenedData.add(1);
				}
			}
			distanceGraphProto = Matrix.newBuilder()
					.addAllData(flattenedData)
					.setRows(rows)
					.setCols(cols)
					.build();
			if(ENABLE_Server_OUTPUT)System.out.println("Java Env: Prepared distanceGraph for Python. Dimensions: " + rows + "x" + cols);
		} else {
			// 如果 distanceGraph 为空或未初始化，发送一个空矩阵 (0x0)
			distanceGraphProto = Matrix.newBuilder()
					.setRows(0)
					.setCols(0)
					.build();
			if(ENABLE_Server_OUTPUT)System.out.println("Java Env: distanceGraph is null or empty, sending empty Matrix.");
		}

		// 4. *** 构建 ResetResponse 消息 ***
		ResetResponse resetResponse = ResetResponse.newBuilder()
				.setInitialObservation(initialObservation)
				.setDistanceGraph(distanceGraphProto)
				.setTruncated(false) // 默认设置为 false。如果模拟器有截断逻辑，请根据实际情况修改
				.build();

		responseObserver.onNext(resetResponse);
		responseObserver.onCompleted();
		if(ENABLE_Server_OUTPUT)System.out.println("Java Env: Sent ResetResponse with initial state and distance graph.");
	}

	@Override
	public void step(Action request, StreamObserver<StepResult> responseObserver) {
		if(ENABLE_Server_OUTPUT)System.out.println("Java Env: Received Step request with weights: \n" );
		
		// 获取权重列表
		List<Double> weights = request.getWeightsList();
		if(ENABLE_Server_OUTPUT)System.out.println("Received weights: " + weights);
		
		// 将权重列表传递给算法
		MyJavaRLAlgorithm.StepResult algorithmResult = myJavaAlgorithm.step(weights);

		State nextState = State.newBuilder()
				.addAllData(Arrays.stream(algorithmResult.nextState).boxed().collect(Collectors.toList()))
				.build();

		StepResult stepResult = StepResult.newBuilder()
				.setNextState(nextState)
				.setReward(algorithmResult.reward)
				.setDone(algorithmResult.done)
				.setTruncated(false) // *** 新增：默认设置为 false。如果 algorithmResult 包含此信息，则更新 ***
				.build();
		responseObserver.onNext(stepResult);
		responseObserver.onCompleted();
		if(ENABLE_Server_OUTPUT)System.out.println("Java Env: Sent step result: " + algorithmResult.reward + ", done: " + algorithmResult.done);
	}
}