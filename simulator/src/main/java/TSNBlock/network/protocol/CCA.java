// package TSNBlock.network.protocol;
//
// import TSNBlock.node.routing.SPLabel;
//
// import java.util.LinkedList;
// import java.util.Map;
// import java.util.concurrent.ConcurrentHashMap;
//
// import static TSNBlock.settings.SimulationConfiguration.MSS;
// import static TSNBlock.settings.SimulationConfiguration.RTT_SAMPLE_NUM;
//
// public abstract class CCA {
// 	public class SubflowState {
// 		public SPLabel subflowId;
// 		public double cwnd;            // 拥塞窗口 (Bytes)
// 		public int baseRTT;         // 最小 RTT (ms)
// 		public int currentRTT;      // 当前测量 RTT (ms)
// 		public LinkedList<Integer> Sampled_RRTs = new LinkedList<>();
//
// 		// wVegas 参数
// 		public double weight;          // 子流权重 k_s,r
// 		public double totalAlpha_r;      // MPTCP 连接的总
// 		public double totalAlpha_w;       // MPTCP 连接的总  (仅用于 Window-based)
// 		public double alpha_r = 2;         // 子流的加权 Alpha_r
// 		public double equilibrium_rate = 0;// 平衡速率
// 		public int queue_delay = 0;// 预估排队时间
//
//
// 		public SubflowState(SPLabel id, double initialCwnd, double totalAlpha_r, double totalAlpha_w, double initialWeight) {
// 			this.subflowId = id;
// 			this.cwnd = initialCwnd;
// 			this.baseRTT = 100;// TODO 待初始化
// 			this.currentRTT = 0;
// 			this.totalAlpha_r = totalAlpha_r;
// 			this.totalAlpha_w = totalAlpha_w;
// 			this.weight = initialWeight;
// 		}
//
// 		public void updateBaseRTT(int latestRTT) {
// 			if (latestRTT > 0) {
// 				if(Sampled_RRTs.size() > RTT_SAMPLE_NUM - 1){
// 					Sampled_RRTs.remove();
// 				}
// 				Sampled_RRTs.add(latestRTT);
// 				// 使用 Stream API 计算总和
// 				int sum = Sampled_RRTs.stream()
// 						.mapToInt(Integer::intValue)
// 						.sum();
// 				// 均值 = 总和 / 数量
// 				this.currentRTT = sum / Sampled_RRTs.size();
// 			}else {
// 				throw new IllegalArgumentException("BaseRTT must be zero or greater");
// 			}
// 		}
//
// 		// 用于 Window-based
// 		public double calculateDiff() {
// 			if (baseRTT == Double.MAX_VALUE || currentRTT <= baseRTT) {
// 				return 0.0;
// 			}
// 			return this.cwnd * (1.0  - this.baseRTT / this.currentRTT);
// 		}
//
// 		public void updateWeightedParams() {
// 			double alpha_r = this.weight * this.totalAlpha_r;
// 			this.alpha_r = Math.max(2, alpha_r);
// 		}
// 	}
// 	public abstract final Map<SPLabel, SubflowState> subflows;
//
// 	private static final int DATA_PACKET_SIZE = MSS; // MSS (Bytes)
// 	private static final double WVEGAS_TOTAL_ALPHA = 10;
// 	private static final double WVEGAS_TOTAL_BETA = 10;// Alpha_s
//
//
// 	public abstract void addSubflow(SPLabel id, double initialCwnd,int baseRTT, double initialWeight);
//
// 	/**
// 	 * MPTCP wVegas 拥塞控制的主入口，在每个 ACK 到达时触发
// 	 */
// 	public void onAckEvent(SPLabel subflowId, int measuredRTT) {
// 		CCA.SubflowState state = subflows.get(subflowId);
// 		if (state == null) throw new IllegalArgumentException("subflowId " + subflowId + " not found");
// 		// average RTT estimated in the last round
// 		state.updateBaseRTT(measuredRTT);
// 		double diff = state.calculateDiff();
// 		if (diff >= state.alpha_r) {
// 			state.equilibrium_rate = state.weight/state.currentRTT;
// 			adjustWeights();
// 			state.updateWeightedParams();
// 		}
// 		// window adjustment
// 		if (diff > state.alpha_r) {
// 			state.cwnd -= MSS;
// 			System.out.printf("[Window-based MD] %s: Diff=%.2f > Beta_r=%.2f. ", state.subflowId, diff, state.alpha_r);
// 		} else {
// 			state.cwnd += MSS;
// 			System.out.printf("[Window-based AI] %s: Diff=%.2f <= Alpha_r=%.2f. ", state.subflowId, diff, state.alpha_r);
// 		}
// 		// try to drain link queue if needed
// 		int current_queue_delay = state.currentRTT - state.baseRTT;
// 		if (state.queue_delay == 0 || state.queue_delay > current_queue_delay) {
// 			state.queue_delay = current_queue_delay;
// 		}
// 		if(current_queue_delay >= state.queue_delay * 2){//突发
// 			double BackOff_Factor = 0.5 * state.baseRTT/state.currentRTT;
// 			state.cwnd *= BackOff_Factor;
// 			state.queue_delay = 0;
// 		}
// 		state.cwnd = Math.max(2, state.cwnd);
// 		System.out.printf("CWND -> %.2f B, Weight=%.3f%n", state.cwnd, state.weight);
// 	}
// 	// MD (拥塞)
// 	public void LossPacketEvent(SPLabel subflowId){
// 		CCA.SubflowState state = subflows.get(subflowId);
// 		state.equilibrium_rate = 0;
// 		state.queue_delay = 0;
// 	}
// 	// --- wVegas 耦合逻辑: 权重更新 ---
// 	private void adjustWeights() {
// 		double totalRate = subflows.values().stream()
// 				.mapToDouble(s -> s.equilibrium_rate)
// 				.sum();
// 		if (totalRate <= 0.0) throw new IllegalArgumentException("Total Rate must be greater than zero");
// 		for (CCA.SubflowState state : subflows.values()) {
// 			double rate = state.cwnd / state.baseRTT;
// 			if (!Double.isInfinite(rate) && !Double.isNaN(rate) && rate > 0) {
// 				state.weight = rate / totalRate;
// 				state.updateWeightedParams();
// 			}
// 		}
// 	}
// }
