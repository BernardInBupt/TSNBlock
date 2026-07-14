package TSNBlock.network.protocol;

import TSNBlock.node.node.End;
import TSNBlock.node.routing.SP;
import TSNBlock.node.routing.SPLabel;
import TSNBlock.node.task.TCPMessageTask;

import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.node.routing.AbstractRoutingTable.getDistance;

// TCP connection
public class TCP {
	public final End Sender;
	public final End Receiver;
	public CongestionState CurrentCGStatus = CongestionState.CONGESTION_AVOIDANCE; // CongestionStatus 本该为慢启动
	public int SSThresh = MSS*CWND_DEFAULT;// SP-RWND接收窗口 暂时不考虑
	public int CWND = SSThresh;// SP-CWND拥塞窗口 这个是载荷每1460对应一个满MTU 10 继承后弃用
	public int RWND = INF;// SP-RWND接收窗口 暂时不考虑 继承后弃用
	public wVegasMPTCPCCA TheCCA;
	// 当前被占用的程度或已发送但尚未确认的数据量的术语是：Bytes In Flight 继承后弃用
	public int BytesInFlight = 0;// BytesInFlight < Effective Window

	public SP AllocatedSP;
 	// TODO Sender自动初始化为调用节点
	public TCP(End Sender, End Receiver) {
		this.Sender = Sender;
		this.Receiver = Receiver;
		if (ENABLE_NETWORK_CONNECTION_LOG) {
			System.out.printf("Connection %s to %s%n", Sender.getNodeID(), Receiver.getNodeID());
		}
		// this.currentState = State.CLOSED;
		// connect();
		// this.currentState = State.ESTABLISHED;
	}
	public void ACK_CCA(SPLabel ACK_SPLabel){
		if (ACK_SPLabel != null) {
			throw new IllegalArgumentException("TCP 没有ACK_SPLabel");
		}
		// 慢启动
		if(CurrentCGStatus == CongestionState.SLOW_START){
			CWND+=MSS;
			if(CWND>=SSThresh){
				CurrentCGStatus = CongestionState.CONGESTION_AVOIDANCE;
			}
		}
		// 拥塞避免
		if(CurrentCGStatus == CongestionState.CONGESTION_AVOIDANCE){
			CWND += (MSS*MSS)/CWND;
		}
		// 快速重传
		if(CurrentCGStatus == CongestionState.FAST_RETRANSMIT){
			SSThresh = ((CWND/MSS)/2)*MSS ;
			CWND = SSThresh;
			CurrentCGStatus = CongestionState.CONGESTION_AVOIDANCE;
		}
	}
	// 收到重传ACK
	public void DuplicaACK(){
		CurrentCGStatus = CongestionState.FAST_RETRANSMIT;
	}
	// 拥塞状态
	public enum CongestionState {
		SLOW_START,//慢启动 1->CWND>SSThresh->2
		CONGESTION_AVOIDANCE,//拥塞避免2->发送方收到三个重复的ACK->3
		FAST_RETRANSMIT,//快速重传3->发送方收到三个重复的ACK->4
		FAST_RECOVERY//快速恢复4->发送方收到三个重复的ACK->2 有不想做了，忽略
	}
	// 发送后确认数改变 ，PayLoad对应数据包MSS而不是MTU
	public void SEND_BytesInFlightAdapt(SPLabel ACK_SPLabel, int PayLoad){
		if (ACK_SPLabel != null) {
			throw new IllegalArgumentException("TCP 没有ACK_SPLabel");
		}
		BytesInFlight = BytesInFlight + PayLoad;
	}
	// 接收ACK后确认数改变 ，PayLoad对应数据包MSS而不是MTU
	public void ACK_BytesInFlightAdapt(SPLabel ACK_SPLabel, int PayLoad, TCPMessageTask theTCPToACK){
		if (ACK_SPLabel != null) {
			throw new IllegalArgumentException("TCP 没有ACK_SPLabel");
		}
		BytesInFlight = BytesInFlight - PayLoad;
		if (BytesInFlight < 0) {
			throw new IllegalArgumentException("BytesInFlight小于零： " + BytesInFlight );
		}
	}

	/**
	 * 尝试为一个待发送分片占用 TCP 发送窗口。
	 *
	 * 关闭发送窗口约束时，这里直接允许发送且不维护 BytesInFlight。这样取消的只是
	 * CWND/RWND 对发送速率的节流，分片随后仍必须竞争 End 的物理发送时隙，因此不会
	 * 变成零时延传输。MPTCP 会覆盖本方法，并在启用约束时使用对应子流的窗口。
	 */
	public boolean tryReserveSendWindow(SPLabel sendSPLabel, int payload, TCPMessageTask task) {
		if (!ENABLE_TCP_SEND_WINDOW_CONSTRAINT) {
			return true;
		}
		int effectiveWindow = Math.min(CWND, RWND);
		if (BytesInFlight + payload > effectiveWindow) {
			return false;
		}
		BytesInFlight += payload;
		return true;
	}

	/** ACK 到达后释放普通 TCP 的在途字节；窗口约束关闭时保持为无操作。 */
	public void releaseSendWindow(SPLabel ackSPLabel, int payload, TCPMessageTask task) {
		if (!ENABLE_TCP_SEND_WINDOW_CONSTRAINT) {
			return;
		}
		BytesInFlight -= payload;
		if (BytesInFlight < 0) {
			throw new IllegalStateException("TCP BytesInFlight小于零：" + BytesInFlight);
		}
	}

	/**
	 * 处理 ACK 带来的拥塞控制更新。窗口约束关闭后 ACK 仍会取消 RTO，但不再调整 CWND。
	 */
	public void onAckReceived(SPLabel ackSPLabel, int measuredRtt, boolean timeSensitivePath) {
		if (ENABLE_TCP_SEND_WINDOW_CONSTRAINT) {
			ACK_CCA(null);
		}
	}

	/** 窗口约束关闭时丢包仍触发重传，但不再缩小拥塞窗口。 */
	public void onPacketLoss(SPLabel sendSPLabel) {
		if (ENABLE_TCP_SEND_WINDOW_CONSTRAINT) {
			DuplicaACK();
		}
	}

	/** 普通 TCP 没有子流 RTT，直接使用当前路由距离的双程值作为 RTO 基础。 */
	public int getBaseRtt(SPLabel sendSPLabel) {
		return Math.max(1, getDistance(Sender, Receiver) * 2);
	}

	// *简化TCP* //
	// private State currentState;
	// private final Queue<TCPPacket> receiveBuffer = new LinkedList<>();
	// private final Random random = new Random();
	// // 模拟的序列号
	// private int SenderSeqNum;
	// private int ReceiverSeqNum;
	// TCP 连接状态机
	// public enum State {
	// 	CLOSED,
	// 	LISTEN,
	// 	SYN_SENT,
	// 	SYN_RECEIVED,
	// 	ESTABLISHED,
	// 	FIN_WAIT_1,
	// 	FIN_WAIT_2,
	// 	TIME_WAIT,
	// 	CLOSE_WAIT,
	// 	LAST_ACK
	// }
	//
	// // 内部类，模拟 TCP 数据包
	// private static class TCPPacket {
	// 	private final int seqNum;
	// 	private final int ackNum;
	// 	private final String data;
	// 	private final boolean syn;
	// 	private final boolean ack;
	// 	private final boolean fin;
	//
	// 	public TCPPacket(int seqNum, int ackNum, String data, boolean syn, boolean ack, boolean fin) {
	// 		this.seqNum = seqNum;
	// 		this.ackNum = ackNum;
	// 		this.data = data;
	// 		this.syn = syn;
	// 		this.ack = ack;
	// 		this.fin = fin;
	// 	}
	//
	// 	@Override
	// 	public String toString() {
	// 		return String.format("Packet[SYN=%b, ACK=%b, FIN=%b, Seq=%d, Ack=%d, Data='%s']",
	// 				syn, ack, fin, seqNum, ackNum, data);
	// 	}
	// }

	// 忽略建立TCP连接个过程，还有维持TCP的KeepAlive开销（克服防火墙NAT的Idle Timeout）
	// public State getState() {
	// 	return currentState;
	// }
	//
	// /**
	//  * 模拟 TCP 连接建立 (客户端行为)
	//  */
	// public void connect() {
	// 	if (currentState != State.CLOSED) {
	// 		System.err.println("Error: Cannot connect, connection is not CLOSED.");
	// 		return;
	// 	}
	//
	// 	System.out.println("Starting 3-way handshake...");
	// 	mySeqNum = random.nextInt(10000); // 模拟初始序列号
	//
	// 	// 1. 客户端发送 SYN
	// 	System.out.println("Client sending: " + new TCPPacket(mySeqNum, 0, "", true, false, false));
	//
	// 	// 模拟服务器响应 SYN-ACK
	// 	TCPPacket synAckPacket = new TCPPacket(peerSeqNum, mySeqNum + 1, "", true, true, false);
	// 	System.out.println(Receiver.getNodeID() + " responding: " + synAckPacket);
	//
	// 	// 2. 客户端接收 SYN-ACK 并发送 ACK
	// 	mySeqNum++;
	// 	peerSeqNum = synAckPacket.seqNum + 1;
	// 	System.out.println("Client sending: " + new TCPPacket(mySeqNum, peerSeqNum, "", false, true, false));
	//
	// 	currentState = State.ESTABLISHED;
	// 	System.out.println("Connection to " + Receiver.getNodeID() + " is now " + currentState);
	// }
	//
	// /**
	//  * 模拟发送数据
	//  */
	// public void sendData(String data) {
	// 	if (currentState != State.ESTABLISHED) {
	// 		System.err.println("Error: Cannot send data, connection is not ESTABLISHED.");
	// 		return;
	// 	}
	//
	// 	System.out.println("Sending data: " + new TCPPacket(mySeqNum, peerSeqNum, data, false, true, false));
	// 	mySeqNum += data.length();
	//
	// 	// 模拟接收对端的确认
	// 	System.out.println(Receiver.getNodeID() + " acknowledging: " + new TCPPacket(peerSeqNum, mySeqNum, "", false, true, false));
	// }
	//
	// /**
	//  * 模拟接收数据
	//  */
	// public void receiveData(String data) {
	// 	// 模拟将数据放入接收缓冲区
	// 	receiveBuffer.add(new TCPPacket(peerSeqNum, mySeqNum + 1, data, false, true, false));
	// 	peerSeqNum += data.length();
	// 	System.out.println(Receiver.getNodeID() + " received data, sending ACK: " + new TCPPacket(mySeqNum, peerSeqNum, "", false, true, false));
	// }
	//
	// /**
	//  * 模拟关闭连接 (客户端行为)
	//  */
	// public void close() {
	// 	if (currentState != State.ESTABLISHED) {
	// 		System.err.println("Error: Cannot close, connection is not ESTABLISHED.");
	// 		return;
	// 	}
	//
	// 	System.out.println("Starting 4-way handshake to close...");
	//
	// 	// 1. 客户端发送 FIN
	// 	System.out.println("Client sending FIN: " + new TCPPacket(mySeqNum, peerSeqNum, "", false, false, true));
	// 	currentState = State.FIN_WAIT_1;
	//
	// 	// 2. 模拟服务器回应 ACK
	// 	System.out.println(Receiver.getNodeID() + " acknowledging client FIN: " + new TCPPacket(peerSeqNum, mySeqNum + 1, "", false, true, false));
	// 	currentState = State.FIN_WAIT_2;
	//
	// 	// 3. 模拟服务器发送 FIN
	// 	System.out.println(Receiver.getNodeID() + " sending FIN: " + new TCPPacket(peerSeqNum, mySeqNum, "", false, false, true));
	//
	// 	// 4. 客户端回应 ACK
	// 	System.out.println("Client acknowledging " + Receiver.getNodeID() + " FIN: " + new TCPPacket(mySeqNum + 1, peerSeqNum + 1, "", false, true, false));
	//
	// 	currentState = State.CLOSED;
	// 	System.out.println("Connection to " + Receiver.getNodeID() + " is now " + currentState);
	// }

	// public static void main(String[] args) {
	// 	// 创建一个模拟的连接实例
	// 	TCP connection = new TCP("RemoteHost");
	//
	// 	// 模拟三次握手建立连接
	// 	connection.connect();
	// 	System.out.println("--------------------");
	//
	// 	// 模拟发送和接收数据
	// 	connection.sendData("Hello, this is the first message.");
	// 	System.out.println("--------------------");
	// 	connection.receiveData("Hello from the other side.");
	// 	System.out.println("--------------------");
	//
	// 	// 模拟关闭连接 (四次挥手)
	// 	connection.close();
	// }
}
