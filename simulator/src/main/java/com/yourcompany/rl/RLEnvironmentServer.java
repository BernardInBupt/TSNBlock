package com.yourcompany.rl;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

// 导入 MyJavaRLAlgorithm 类
import com.yourcompany.rl.MyJavaRLAlgorithm;

public class RLEnvironmentServer {
	private final int port;
	private final Server server;

	public RLEnvironmentServer(int port) {
		this.port = port;
		// 创建 gRPC 服务器，并添加服务实现
		// RLEnvironmentServiceImpl 构造函数现在接收 MyJavaRLAlgorithm 的实例
		this.server = ServerBuilder.forPort(port)
				.addService(new RLEnvironmentServiceImpl(new MyJavaRLAlgorithm()))
				.build();
	}

	public void start() throws IOException {
		server.start();
		System.out.println("Java gRPC Server started, listening on " + port);
		Runtime.getRuntime().addShutdownHook(new Thread() {
			@Override
			public void run() {
				System.err.println("*** shutting down gRPC server since JVM is shutting down");
				try {
					RLEnvironmentServer.this.stop();
				} catch (InterruptedException e) {
					System.err.println("*** server shut down error: " + e.getMessage());
					e.printStackTrace(System.err);
				}
				System.err.println("*** server shut down");
			}
		});
	}

	public void stop() throws InterruptedException {
		if (server != null) {
			server.shutdown().awaitTermination(30, TimeUnit.SECONDS);
		}
	}

	private void blockUntilShutdown() throws InterruptedException {
		if (server != null) {
			server.awaitTermination();
		}
	}

	public static void main(String[] args) throws IOException, InterruptedException {
		int port = 50051; // 定义服务器监听端口
		RLEnvironmentServer server = new RLEnvironmentServer(port);
		server.start();
		server.blockUntilShutdown();
	}
}