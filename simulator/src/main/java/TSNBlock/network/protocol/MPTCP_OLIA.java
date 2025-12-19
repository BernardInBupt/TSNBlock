package TSNBlock.network.protocol;

import java.util.ArrayList;
import java.util.List;

public class MPTCP_OLIA {
	private static final int SCALE = 10;

	// MPTCP 子流信息
	static class Subflow {
		Socket sk;
		OliaCA ca;
		long srttUs; // SRTT in microseconds
		long sndCwnd; // Congestion window
		long sndSsthresh; // Slow start threshold
		long sndUna; // First unacknowledged sequence number
		boolean canSend; // Whether subflow can send

		public Subflow() {
			this.ca = new OliaCA();
		}
	}

	// OLIA 拥塞控制状态
	static class OliaCA {
		long mptcpLoss1;
		long mptcpLoss2;
		long mptcpLoss3;
		int epsilonNum;
		long epsilonDen;
		int mptcpSndCwndCnt;
	}

	// 简化的 Socket 表示
	static class Socket {
		Subflow subflow;
		boolean inRecovery;
		boolean isCwndLimited;
		MPTCPCB mpcb;

		public Socket() {
			this.subflow = new Subflow();
			this.subflow.sk = this;
		}
	}

	// MPTCP 控制块
	static class MPTCPCB {
		List<Socket> subflows = new ArrayList<>();
		int cntEstablished;
	}

	// 初始化 OLIA
	public static void mptcpOliaInit(Socket sk) {
		Subflow sf = sk.subflow;
		sf.ca.mptcpLoss1 = sf.sndUna;
		sf.ca.mptcpLoss2 = sf.sndUna;
		sf.ca.mptcpLoss3 = sf.sndUna;
		sf.ca.mptcpSndCwndCnt = 0;
		sf.ca.epsilonNum = 0;
		sf.ca.epsilonDen = 1;
	}

	// 设置状态
	public static void mptcpOliaSetState(Socket sk, int newState) {
		// TCP_CA_Loss, TCP_CA_Recovery, TCP_CA_CWR constants would be defined elsewhere
		if (newState == 0 /* TCP_CA_Loss */ ||
				newState == 1 /* TCP_CA_Recovery */ ||
				newState == 2 /* TCP_CA_CWR */) {

			OliaCA ca = sk.subflow.ca;
			if (ca.mptcpLoss3 != ca.mptcpLoss2 /* && icsk->icsk_retransmits == 0 */) {
				ca.mptcpLoss1 = ca.mptcpLoss2;
				ca.mptcpLoss2 = ca.mptcpLoss3;
			}
		}
	}

	// 获取当前拥塞窗口
	private static long mptcpGetCrtCwnd(Socket sk) {
		if (sk.inRecovery) {
			return sk.subflow.sndSsthresh;
		} else {
			return sk.subflow.sndCwnd;
		}
	}

	// 缩放值
	private static long mptcpOliaScale(long val, int scale) {
		return val << scale;
	}

	// 计算速率
	private static long mptcpGetRate(MPTCPCB mpcb, long pathRtt) {
		long rate = 1; // Avoid zero-rate as divisor

		for (Socket sk : mpcb.subflows) {
			Subflow sf = sk.subflow;
			if (!sf.canSend || sf.srttUs == 0) {
				continue;
			}

			long tmpCwnd = mptcpGetCrtCwnd(sk);
			long scaledNum = mptcpOliaScale(tmpCwnd, SCALE) * pathRtt;
			rate += scaledNum / sf.srttUs;
		}

		return rate * rate;
	}

	// 获取最大拥塞窗口
	private static long mptcpGetMaxCwnd(MPTCPCB mpcb) {
		long bestCwnd = 0;

		for (Socket sk : mpcb.subflows) {
			Subflow sf = sk.subflow;
			if (!sf.canSend) {
				continue;
			}

			long tmpCwnd = mptcpGetCrtCwnd(sk);
			if (tmpCwnd > bestCwnd) {
				bestCwnd = tmpCwnd;
			}
		}

		return bestCwnd;
	}

	// 计算 epsilon 值
	private static void mptcpGetEpsilon(MPTCPCB mpcb) {
		long bestInt = 0, bestRtt = 1;
		long maxCwnd = mptcpGetMaxCwnd(mpcb);
		int M = 0, B_not_M = 0;

		// Find the best path
		for (Socket sk : mpcb.subflows) {
			Subflow sf = sk.subflow;
			if (!sf.canSend) {
				continue;
			}

			long tmpRtt = sf.srttUs * sf.srttUs;
			long tmpInt = Math.max(sf.ca.mptcpLoss3 - sf.ca.mptcpLoss2,
					sf.ca.mptcpLoss2 - sf.ca.mptcpLoss1);

			if (tmpInt * bestRtt >= bestInt * tmpRtt) {
				bestRtt = tmpRtt;
				bestInt = tmpInt;
			}
		}

		// Find size of M and B_not_M
		for (Socket sk : mpcb.subflows) {
			Subflow sf = sk.subflow;
			if (!sf.canSend) {
				continue;
			}

			long tmpCwnd = mptcpGetCrtCwnd(sk);
			if (tmpCwnd == maxCwnd) {
				M++;
			} else {
				long tmpRtt = sf.srttUs * sf.srttUs;
				long tmpInt = Math.max(sf.ca.mptcpLoss3 - sf.ca.mptcpLoss2,
						sf.ca.mptcpLoss2 - sf.ca.mptcpLoss1);

				if (tmpInt * bestRtt == bestInt * tmpRtt) {
					B_not_M++;
				}
			}
		}

		// Set epsilon values for each subflow
		for (Socket sk : mpcb.subflows) {
			Subflow sf = sk.subflow;
			if (!sf.canSend) {
				continue;
			}

			if (B_not_M == 0) {
				sf.ca.epsilonNum = 0;
				sf.ca.epsilonDen = 1;
			} else {
				long tmpRtt = sf.srttUs * sf.srttUs;
				long tmpInt = Math.max(sf.ca.mptcpLoss3 - sf.ca.mptcpLoss2,
						sf.ca.mptcpLoss2 - sf.ca.mptcpLoss1);
				long tmpCwnd = mptcpGetCrtCwnd(sk);

				if (tmpCwnd < maxCwnd && tmpInt * bestRtt == bestInt * tmpRtt) {
					sf.ca.epsilonNum = 1;
					sf.ca.epsilonDen = (long) mpcb.cntEstablished * B_not_M;
				} else if (tmpCwnd == maxCwnd) {
					sf.ca.epsilonNum = -1;
					sf.ca.epsilonDen = (long) mpcb.cntEstablished * M;
				} else {
					sf.ca.epsilonNum = 0;
					sf.ca.epsilonDen = 1;
				}
			}
		}
	}

	// 拥塞避免算法
	public static void mptcpOliaCongAvoid(Socket sk, long ack, long acked) {
		Subflow sf = sk.subflow;
		MPTCPCB mpcb = sk.mpcb;

		sf.ca.mptcpLoss3 = sf.sndUna;

		if (!sk.isCwndLimited) {
			return;
		}

		// Slow start
		if (sf.sndCwnd <= sf.sndSsthresh) {
			// tcpSlowStart would be implemented elsewhere
			// For simplicity, we just increase cwnd by acked
			sf.sndCwnd += acked;
			return;
		}

		mptcpGetEpsilon(mpcb);
		long rate = mptcpGetRate(mpcb, sf.srttUs);
		long cwndScaled = mptcpOliaScale(sf.sndCwnd, SCALE);
		long incDen = sf.ca.epsilonDen * sf.sndCwnd * rate;
		if (incDen == 0) incDen = 1;

		long incNum;
		if (sf.ca.epsilonNum == -1) {
			if (sf.ca.epsilonDen * cwndScaled * cwndScaled < rate) {
				incNum = rate - sf.ca.epsilonDen * cwndScaled * cwndScaled;
				sf.ca.mptcpSndCwndCnt -= (int) (mptcpOliaScale(incNum, SCALE) / incDen);
			} else {
				incNum = sf.ca.epsilonDen * cwndScaled * cwndScaled - rate;
				sf.ca.mptcpSndCwndCnt += (int) (mptcpOliaScale(incNum, SCALE) / incDen);
			}
		} else {
			incNum = sf.ca.epsilonNum * rate + sf.ca.epsilonDen * cwndScaled * cwndScaled;
			sf.ca.mptcpSndCwndCnt += (int) (mptcpOliaScale(incNum, SCALE) / incDen);
		}

		if (sf.ca.mptcpSndCwndCnt >= (1 << SCALE) - 1) {
			// cwnd_clamp would be a maximum cwnd value
			sf.sndCwnd++;
			sf.ca.mptcpSndCwndCnt = 0;
		} else if (sf.ca.mptcpSndCwndCnt <= -(1 << SCALE) + 1) {
			sf.sndCwnd = Math.max(1, sf.sndCwnd - 1);
			sf.ca.mptcpSndCwndCnt = 0;
		}
	}

	public static void main(String[] args) {
		// 示例用法
		MPTCPCB mpcb = new MPTCPCB();
		mpcb.cntEstablished = 2;

		Socket sk1 = new Socket();
		sk1.mpcb = mpcb;
		sk1.subflow.srttUs = 100000; // 100ms
		sk1.subflow.sndCwnd = 10;
		sk1.subflow.sndSsthresh = 20;
		sk1.subflow.sndUna = 1000;
		sk1.subflow.canSend = true;

		Socket sk2 = new Socket();
		sk2.mpcb = mpcb;
		sk2.subflow.srttUs = 200000; // 200ms
		sk2.subflow.sndCwnd = 15;
		sk2.subflow.sndSsthresh = 25;
		sk2.subflow.sndUna = 1500;
		sk2.subflow.canSend = true;

		mpcb.subflows.add(sk1);
		mpcb.subflows.add(sk2);

		// 初始化 OLIA
		mptcpOliaInit(sk1);
		mptcpOliaInit(sk2);

		// 模拟拥塞避免
		mptcpOliaCongAvoid(sk1, 1100, 100);
		mptcpOliaCongAvoid(sk2, 1600, 100);

		System.out.println("Subflow 1 cwnd: " + sk1.subflow.sndCwnd);
		System.out.println("Subflow 2 cwnd: " + sk2.subflow.sndCwnd);
	}
}