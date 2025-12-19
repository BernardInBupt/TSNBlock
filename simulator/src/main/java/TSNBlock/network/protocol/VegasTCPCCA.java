package TSNBlock.network.protocol;

import TSNBlock.node.routing.SPLabel;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;


public class VegasTCPCCA{

	public class SubflowState {
		// TCP Vegas / wVegas 核心参数
		public double cwnd;            // 拥塞窗口 (Congestion Window)
		public long minRTT;            // 最小 RTT (Round Trip Time)，即 BaseRTT，用于计算预期速率
		public long currentRTT;        // 当前 RTT
		public double alpha;           // Vegas 参数，定义期望的最小额外排队数据量
		public double beta;            // Vegas 参数，定义期望的最大额外排队数据量
		public double gamma;           // MPTCP wVegas 权重参数 (Weight)

		// 用于计算速率
		public long bytesInFlight;     // 当前在途字节数

		public SubflowState(double initialCwnd, double alpha, double beta, double gamma) {
			this.cwnd = initialCwnd;
			this.minRTT = Long.MAX_VALUE; // 初始设为一个大值
			this.alpha = alpha;
			this.beta = beta;
			this.gamma = gamma;
			this.bytesInFlight = 0;
			this.currentRTT = 0;
		}

		// 更新 BaseRTT (BaseRTT 是所有 RTT 测量的最小值)
		public void updateMinRTT(long latestRTT) {
			if (latestRTT > 0) {
				this.minRTT = Math.min(this.minRTT, latestRTT);
			}
		}
	}
	public void addSubflow(SPLabel id, double initialCwnd, int baseRTT, double initialWeight) {
		return;
	}
	// 存储所有子流状态的 Map
	private final Map<String, SubflowState> subflows = new ConcurrentHashMap<>();

	// MPTCP 总 alpha 值（所有子流 alpha 的总和固定）
	private final double TOTAL_ALPHA_SUM = 4.0; // 假设的总和

	// 注册一个新的子流
	public void registerSubflow(String subflowId, double initialCwnd, double beta, double gamma) {
		// wVegas 的特点之一是所有子流的 alpha 和固定，这里简化处理，初始时平分
		double subflowAlpha = TOTAL_ALPHA_SUM / (subflows.size() + 1);

		SubflowState state = new SubflowState(initialCwnd, subflowAlpha, beta, gamma);
		subflows.put(subflowId, state);

		// 重新分配 alpha 给所有子流（如果需要精确模拟 wVegas）
		// 这里只是一个简化的演示
	}

	/**
	 * wVegas 拥塞避免阶段的核心逻辑：每个 RTT 结束后执行
	 * @param subflowId 收到 ACK 的子流 ID
	 * @param ackedBytes 本次 ACK 确认的字节数
	 * @param measuredRTT 本次 RTT 测量值
	 */
	public void onRTTCompletion(String subflowId, long ackedBytes, long measuredRTT) {
		SubflowState state = subflows.get(subflowId);
		if (state == null || state.minRTT == Long.MAX_VALUE) {
			// 还需要更多 RTT 样本来稳定 minRTT
			return;
		}

		// 1. 更新当前 RTT
		state.currentRTT = measuredRTT;
		state.updateMinRTT(measuredRTT);

		// 2. 计算预期速率和实际速率 (Expected and Actual Rate)
		// 速率 = CWND / RTT (以 Bytes/ms 计，简化处理，忽略单位转换)

		// 预期速率 (基于最小 RTT)
		double expectedRate = state.cwnd / state.minRTT;
		// 实际速率 (基于当前 RTT)
		double actualRate = state.cwnd / state.currentRTT;

		// 3. 计算排队差异 (Diff)
		// Diff = (Expected Rate - Actual Rate) * BaseRTT
		// 相当于：Diff = (CWND / BaseRTT - CWND / RTT) * BaseRTT
		//       Diff = CWND * (1 - BaseRTT / RTT)
		// Diff 实际上代表了额外排队的数据量 (Bytes)
		double diff = (expectedRate - actualRate) * state.minRTT;

		// 4. wVegas 窗口调整逻辑

		// 使用加权 alpha 和 beta
		double w_alpha = state.alpha / state.gamma; // 加权最小排队
		double w_beta  = state.beta  / state.gamma; // 加权最大排队

		if (diff < w_alpha) {
			// 情况 1: 排队过少 (利用率不足)，增加窗口
			// CWND 线性增加 (类似 Vegas 的加性增)
			state.cwnd += 1;
			System.out.println("Subflow " + subflowId + ": Underutilized (Diff=" + diff + "), cwnd -> " + state.cwnd);

		} else if (diff > w_beta) {
			// 情况 2: 排队过多 (拥塞开始)，减小窗口
			// CWND 线性减少 (类似 Vegas 的减性减)
			state.cwnd -= 1;
			state.cwnd = Math.max(state.cwnd, 2.0); // 确保 cwnd 不低于 2
			System.out.println("Subflow " + subflowId + ": Congestion (Diff=" + diff + "), cwnd -> " + state.cwnd);

		} else {
			// 情况 3: 理想状态 (排队在 Alpha 和 Beta 之间)，保持窗口不变
			// cwnd 保持不变
			System.out.println("Subflow " + subflowId + ": Ideal (Diff=" + diff + "), cwnd remains " + state.cwnd);
		}

		// 注： wVegas 还包含子流间的耦合逻辑和慢启动 (Slow Start)，此处简化。
	}
}