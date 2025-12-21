package TSNBlock.network.protocol;
import TSNBlock.node.routing.SPLabel;

import java.util.LinkedList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static TSNBlock.settings.SimulationConfiguration.MSS;
import static TSNBlock.settings.SimulationConfiguration.RTT_SAMPLE_NUM;

// 参考文章 2012年 Delay-based Congestion Control for Multipath TCP
// L最小 链路 ，接着是子流r Path ，最大是端到端下的总路径s Flow
// 三者不是递进，多个r构成s，而r虽然由多个l构成，但不是并行，而是串联
public class wVegasMPTCPCCA{
	public enum wVegasMode {
		RATE_BASED,        // 基于速率的 wVegas (理论公式 19)曾经认为有，后来认为是误解，故弃用该模式
		WINDOW_BASED       // 基于窗口的 wVegas (实际实现算法 3)
	}
	public class SubflowState {
		public SPLabel subflowId;
		public double cwnd;            // 拥塞窗口 (Bytes)
		public int baseRTT;         // 最小 RTT (ms)
		public int currentRTT;      // 当前测量 RTT (ms)
		public LinkedList<Integer> Sampled_RRTs = new LinkedList<>();

		// wVegas 参数
		public double weight;          // 子流权重 k_s,r
		public double totalAlpha_r;      // MPTCP 连接的总Alpha
		public double totalAlpha_w;       // MPTCP 连接的总   弃用
		public double alpha_r = 2;         // 子流的加权 Alpha_r
		public double equilibrium_rate = 0;// 平衡速率
		public int queue_delay = 0;// 预估排队时间


		public SubflowState(SPLabel id, double initialCwnd, int baseRTT, double totalAlpha_r, double totalAlpha_w, double initialWeight) {
			this.subflowId = id;
			this.cwnd = initialCwnd;
			this.baseRTT = baseRTT;// TODO 待初始化
			this.currentRTT = 0;
			this.totalAlpha_r = totalAlpha_r;
			this.totalAlpha_w = totalAlpha_w;
			this.weight = initialWeight;
		}

		public void updateBaseRTT(int latestRTT) {
			if (latestRTT > 0) {
				if(Sampled_RRTs.size() > RTT_SAMPLE_NUM - 1){
					Sampled_RRTs.remove();
				}
				Sampled_RRTs.add(latestRTT);
				// 使用 Stream API 计算总和
				int sum = Sampled_RRTs.stream()
						.mapToInt(Integer::intValue)
						.sum();
				// 均值 = 总和 / 数量
				this.currentRTT = sum / Sampled_RRTs.size();
			}else {
				throw new IllegalArgumentException("BaseRTT must be zero or greater");
			}
		}

		// 用于 Window-based
		public double calculateDiff() {
			if (this.baseRTT == Double.MAX_VALUE || currentRTT <= this.baseRTT) {
				return 0.0;
			}
			return this.cwnd * (1.0  - (double)this.baseRTT / this.currentRTT);
		}

		public void updateWeightedParams() {
			double alpha_r = this.weight * this.totalAlpha_r;
			this.alpha_r = Math.max(10, alpha_r);
		}
	}
	public final Map<SPLabel, SubflowState> subflows = new ConcurrentHashMap<>();
	private wVegasMode currentMode; // 模式选择标识符

	private static final int DATA_PACKET_SIZE = MSS; // MSS (Bytes)
	private static final double WVEGAS_TOTAL_ALPHA = 100;
	private static final double WVEGAS_TOTAL_BETA = 10;// Alpha_s

	public wVegasMPTCPCCA(wVegasMode mode) {
		this.currentMode = mode;
	}

	public void setMode(wVegasMode mode) {
		this.currentMode = mode;
		System.out.println("--- 切换 wVegas 模式到: " + mode + " ---");
	}

	public void addSubflow(SPLabel id, double initialCwnd, int baseRTT, double initialWeight) {
		subflows.put(id, new SubflowState(id, initialCwnd, baseRTT,
				WVEGAS_TOTAL_ALPHA, WVEGAS_TOTAL_BETA, initialWeight));
	}
	// public void initCWND(){
	// 	double CWND_INIT = WVEGAS_TOTAL_ALPHA *
	// 	for (SPLabel id : subflows.keySet()) {
	// 		subflows.get(id).cwnd =
	// 	}
	// }
	/**
	 * MPTCP wVegas 拥塞控制的主入口，在每个 ACK 到达时触发
	 */
	public void onAckEvent(SPLabel subflowId, int measuredRTT, boolean DebuggerLogFlag) {
		SubflowState state = subflows.get(subflowId);
		if (state == null) throw new IllegalArgumentException("subflowId " + subflowId + " not found");
		// average RTT estimated in the last round
		state.updateBaseRTT(measuredRTT);
		double diff = state.calculateDiff();
		if (diff >= state.alpha_r * MSS) {
			state.equilibrium_rate = state.cwnd/state.currentRTT;
			adjustWeights();
			state.updateWeightedParams();
		}
		// window adjustment
		if (diff > state.alpha_r * MSS) {
			state.cwnd -= MSS;
			// System.out.printf("[Window-based MD] %s: Diff=%.2f > Beta_r=%.2f. ", state.subflowId, diff, state.alpha_r);
		} else {
			state.cwnd += MSS;
			// System.out.printf("[Window-based AI] %s: Diff=%.2f <= Alpha_r=%.2f. ", state.subflowId, diff, state.alpha_r);
		}
		// try to drain link queue if needed
		int current_queue_delay = state.currentRTT - state.baseRTT;
		if (state.queue_delay == 0 || state.queue_delay > current_queue_delay) {
			state.queue_delay = current_queue_delay;
		}
		if(current_queue_delay >= state.queue_delay * 2){//突发
			double BackOff_Factor = 0.5 * state.baseRTT/state.currentRTT;
			state.cwnd *= BackOff_Factor;
			state.queue_delay = 0;
		}
		state.cwnd = Math.max(20 * MSS, state.cwnd);
		// if(DebuggerLogFlag) System.out.printf("CWND -> %.2f B, Weight=%.3f, SPLabel=%s%n", state.cwnd, state.weight,subflowId.toString());
	}
	// MD (拥塞)
	public void LossPacketEvent(SPLabel subflowId){
		SubflowState state = subflows.get(subflowId);
		state.equilibrium_rate = 0;
		state.queue_delay = 0;
	}
	// --- wVegas 耦合逻辑: 权重更新 ---
	private void adjustWeights() {
		double totalRate = subflows.values().stream()
				.mapToDouble(s -> s.equilibrium_rate)
				.sum();
		if (totalRate <= 0.0) throw new IllegalArgumentException("Total Rate must be greater than zero");
		for (SubflowState state : subflows.values()) {
			double rate = state.equilibrium_rate;
			if (!Double.isInfinite(rate) && !Double.isNaN(rate) && rate > 0) {
				state.weight = rate / totalRate;
			}
		}
	}
	// // --- 算法实现 1: Rate-based wVegas (基于速率公式 19) --- TODO 争议
	// private void handleRateBased(SubflowState state) {
	// 	// Path Price (q_r): RTT - BaseRTT
	// 	double pathPrice = state.currentRTT - state.baseRTT;
	//
	// 	// 避免除以零或负数 price
	// 	if (pathPrice <= 0.0) {
	// 		pathPrice = 0.001;
	// 	}
	//
	// 	// 核心公式 (19) 思想: New_Rate = (k_s,r * Alpha_s) / q_r
	// 	double newRate = (state.weight * state.totalAlpha_r) / pathPrice;
	//
	// 	// 更新 CWND: CWND = Rate * BaseRTT
	// 	double newCwnd = newRate * state.baseRTT;
	//
	// 	state.cwnd = newCwnd;
	// 	state.cwnd = Math.max(state.cwnd, DATA_PACKET_SIZE);
	//
	// 	System.out.printf("[Rate-based] %s: Price=%.3fms, NewRate=%.2f B/ms, CWND=%.2f B, Weight=%.3f%n",
	// 			state.subflowId, pathPrice, newRate, state.cwnd, state.weight);
	// }

	public static void main(String[] args) {

		// 1. 初始化 MPTCPCCA，默认选择 Rate-based 模式
		wVegasMPTCPCCA cca = new wVegasMPTCPCCA(wVegasMode.RATE_BASED);
		SPLabel SP_BE = new SPLabel( 8080, 8080, 1);
		SPLabel SP_TS = new SPLabel( 8080, 8081, 1);
		// 注册两个子流
		cca.addSubflow(SP_BE, 10.0,50, 0.5);
		cca.addSubflow(SP_TS, 10.0,50, 0.5);

		// 模拟 BaseRTT 稳定
		cca.subflows.get(SP_BE).updateBaseRTT(50);
		cca.subflows.get(SP_TS).updateBaseRTT(200);

		System.out.println("--- 初始化完成 ---");
		// // --- 运行 Rate-based 模式 ---
		// System.out.println("\n=== 模式一：RATE_BASED ===");
		// // A: RTT=50.1ms (几乎空闲，Price=0.1) -> 预期 CWND 大幅增加
		// cca.onAckEvent(SP_BE, 50.1);
		// // B: RTT=250ms (排队 50ms) -> 预期 CWND 减小
		// cca.onAckEvent(SP_TS, 250.0);

		// --- 切换到 Window-based 模式 ---
		cca.setMode(wVegasMode.WINDOW_BASED);

		System.out.println("\n=== 模式二：WINDOW_BASED ===");
		// B: 此时 CWND 较小，假设 RTT 恢复到 200ms (空闲) -> Diff ≈ 0 < Alpha_r
		cca.onAckEvent(SP_BE, 200, false);

		// A: 此时 CWND 较大，假设 RTT 增加到 80ms (拥塞) -> Diff > Beta_r
		cca.onAckEvent(SP_TS, 80, false);
	}
}

