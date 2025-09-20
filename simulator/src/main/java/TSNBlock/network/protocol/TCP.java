package TSNBlock.network.protocol;

import TSNBlock.node.node.End;

import java.util.LinkedList;
import java.util.Queue;
import java.util.Random;
// TCP connection
public class TCP {



	private final End Sender;
	private final End Receiver;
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
	// TODO Sender自动初始化为调用节点
	public TCP(End Sender, End Receiver) {
		this.Sender = Sender;
		this.Receiver = Receiver;
		// this.currentState = State.CLOSED;
		System.out.printf("Connection %s to %s%n", Sender.getNodeID(), Receiver.getNodeID());
		// connect();
		// this.currentState = State.ESTABLISHED;
	}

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