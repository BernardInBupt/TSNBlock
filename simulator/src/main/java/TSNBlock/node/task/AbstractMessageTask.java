/*
 * Copyright 2019 Distributed Systems Group
 *
 * <p>Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package TSNBlock.node.task;

import static TSNBlock.node.node.Node.NODE_MAP;
import static TSNBlock.node.routing.AbstractRoutingTable.*;
import static TSNBlock.settings.NetworkConfiguration.LINKDELAY_DISTRIBUTION;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.generateLinkDelay;
// import static simblock.simulator.Simulator.SIMULATED_NODES_MAP;
import static TSNBlock.simulator.Simulator.addSimulatedSendMesTimes;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Main.DEBUGGER_TEXT_FILE;
import static TSNBlock.simulator.Timer.putScheduledMesTask;

import TSNBlock.node.node.End;
import TSNBlock.node.node.Node;
import TSNBlock.node.routing.SP;

import java.util.HashMap;
import java.util.Map;

/**
 * The type Abstract message task.
 */
public abstract class AbstractMessageTask extends Task implements Cloneable {
	/**
	* The sending entity.
	*/
	public Node sendNode;
	/**
	* The sending entity.
	*/
	public final End from;
	/**
	* The receiving entity.
	*/
	public final End to;

	/**
	* The Start Time.开始在消息队列的开始时间
	*/
	public long StartTime;
	/**
	 *
	 */
	public Map<Node, Long> LeaveNodeTime = new HashMap<Node, Long>();
	public Map<Node, Long> ArriveNodeTime = new HashMap<Node, Long>();
	public boolean ReSendFlag = false;


  /**
   * SwitchPath 指定SP的消息不回按照传统路由传输
   */
  public SP MessageSP = null;

  /**
   * MTU信息
   * TotalFragment分片数
   * FragmentNo第几号分片
   * FragmentSize分片大小
   * FragmentFlag是否分片
   */
  public AbstractMessageTask FragmentSource = this;
  public int TotalFragment = 1;
  public int FragmentNo = 1;
  public int FragmentSize = MTU;//最后一片大小应该不足MTU，但是由于时间精度不考虑该影响
  public boolean FragmentFlag = false;

  /**
   * 排队时间测量.
   */
  public long EnInputTime = 0;
  // public long DeInputTime = 0;
  // public long EnOutputTime;
  // public long DeOutputTime;


  /**
   * The retransmitFlag. 如果为真，代表该信息发生重传了。
   */
  public boolean retransmitFlag = false;

  public void ReSetSelfNode(){
    this.selfNode = this.from;
  }

  @Override
  public String toString() {
    return "from: " + this.from.getNodeID() + " to: " + this.to.getNodeID() + "No: " + this.FragmentNo;
  }

  /**
   * 这条信息走到哪了
   */
  // private Node selfNode; 在Task里

  //$14 (\text{EthH}) + 20 (\text{IPH}) + 20 (\text{TCPH}) + 4 (\text{FCS}) = 58$ 字节
  public int getLength(){
    if(Payload <= 6){
      return 64;
    }else{
      return Payload + 58;
    }
  }

  public int Payload;

  /**
   * Instantiates a new Abstract message task.
   *
   * @param from the sending entity
   * @param to   the receiving entity
   */
  public AbstractMessageTask(End from, End to, int payload,SP PeerSP) {
    super(from);
    addSimulatedSendMesTimes();
    this.from = from;
    this.sendNode = from;
    this.to = to;
    this.StartTime = getCurrentTime();
    this.Payload = payload;
    if(PeerSP==null){
      this.MessageSP = null;
    }else{
      this.MessageSP = PeerSP.clone();
    }
    goToNextRouteNode();// 发送
  }
  /**
   * Get the sending node.
   *
   * @return the <em>from</em> node
   */
  public End getFrom() {
    return this.from;
  }
  /**
   * @param PosNodeID  路由的起始
   * @param DestNodeID 路由的终点
   * @return 下一个路由节点的NodeID
   */
  public static int getNextRouteNodeID(int PosNodeID, int DestNodeID){
    return ((next[PosNodeID - 1][DestNodeID - 1])+1);
  }
  /**
   * Get the message delay with regards to respective regions.移动代表该任务的所在位置是否变更
   * @param Flow True表示下一段耗时,然后会移动，Flase表示下一段耗时但是不移动，暂时只能用false
   * @return the message sending interval
   */
  public int experienceDuration(boolean Flow) {
    // long latency = getLatency(this.from.getRegionID(), this.to.getRegionID());
    int RandomDelay = generateLinkDelay(LINKDELAY_DISTRIBUTION);
    RandomDelay = 0;
    Node oldPosition = this.sendNode;// selfNode是发送节点
    Node NextPosition = NODE_MAP.get(getNextRouteNodeID(sendNode.getNodeID() ,to.getNodeID()));
    // next存的是ID-1
    // if(Flow){//(弃用) 只有交换机在发送时会执行goToNextRouteNode();
    //   goToNextRouteNode();
    //   System.out.println("Error:experienceDuration with True parameter");
    // }
    int Duration = (int) (getDistance(oldPosition, NextPosition) + RandomDelay);
    // System.out.println("oldPosition"+oldPosition.getNodeID()+"NextPosition"+NextPosition.getNodeID()+ "Time:" + getCurrentTime() + "Message:" + this.hashCode());
    // if(ENABLE_HOP_MEASURE)System.out.println("oldPosition"+oldPosition.getNodeID()+"NextPosition"+NextPosition.getNodeID()+ "Duration:" + Duration + "Message:" + this);
    return Duration;
  }

  /**
   * Get the message delay with regards to respective regions.
   *
   * @return the message sending interval
   */
  public long getDuration() {
    return experienceDuration(false);
  }


  /**
   * Get the receiving node.
   *
   * @return the <em>to</em> node
   */
  public End getTo() {
    return this.to;
  }

  /**
   * Receive message at the <em>to</em> side.
   */
  public void run() {
    // if(selfNode == to){
    // if(this.from.getNodeID()==1&&this.to.getNodeID()==2&&this.FragmentNo==70)
    if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("Run message:" + this + "current time:" + getCurrentTime() + "selfNode:" + selfNode.getNodeID() + "next ID:" + (next[selfNode.getNodeID() - 1][to.getNodeID() - 1]+1));
    DEBUGGER_TEXT_FILE.flush();
    // if(ENABLE_RUNTASK_DEBUGGERLOG)System.out.println("Run message:" + this + "current time:" + getCurrentTime() + "selfNode:" + selfNode.getNodeID() + "next ID:" + (next[selfNode.getNodeID() - 1][to.getNodeID() - 1]+1));
    boolean NetLayerFlag = false;// 网络层数据包处理
    if(this.selfNode.identify() == "End"){
      if(this instanceof ACKMessageTask){// TCP 的ACK
        NetLayerFlag = true;
      }
      if(NetLayerFlag|| this.FragmentFlag){
        ((End)this.selfNode).receiveDataFragment(this);
      }
    }else{
      this.selfNode.receiveMessage(this);
    }
 	ArriveNodeTime.put(this.selfNode, getCurrentTime());
    // if(ENABLE_RUNTASK_DEBUGGERLOG)System.out.println("Running:"+getCurrentTime()+"Message:"+this.hashCode());
    // }
    // else{
    //   // 保护：中转必须是NetDev
    //   this.selfNode.sendMessage(this, 0);
    // }
  }

  /**
   * 送入下一个节点，修改selfNode
   * 发生在，End发送,NetDev转发时
   */
  public void goToNextRouteNode() {
    this.sendNode = this.selfNode;
    if(this.MessageSP == null){
      this.selfNode = NODE_MAP.get(getNextRouteNodeID(this.sendNode.getNodeID(), this.to.getNodeID()));
    }else{
      // System.out.println("GotoSend message:" + this + "current time:" + getCurrentTime() + "sendNode:" + this.sendNode.getNodeID() + "selfNode:" + this.selfNode.getNodeID());
      // System.out.println("MessageSP.SwitchingPath:" + MessageSP.SwitchingPath + "Code:"+MessageSP);
      this.selfNode = NODE_MAP.get(MessageSP.SwitchingPath.remove());
    }
	// TODO冒险语句安排的时间不是当前时间
	LeaveNodeTime.put(this.sendNode, getCurrentTime());
    if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("GotoSend message:" + this.getClass() + ":" + this + "current time:" + getCurrentTime() + "sendNode:" + this.sendNode.getNodeID() + "selfNode:" + this.selfNode.getNodeID());
  }
  public void EndSendMessage(long AllocatedTime, int TransmissionDelay){
    // if(AllocatedTime > getCurrentTime() + 500){
    //   System.out.println("Pause");
    // }
    this.StartTime = AllocatedTime;
    putScheduledMesTask(this, AllocatedTime, TransmissionDelay);// 第一个分片
  }
  @Override
  public AbstractMessageTask clone() {
    try {
      AbstractMessageTask cloned = (AbstractMessageTask) super.clone();
      if (this.MessageSP != null) {
        cloned.MessageSP = this.MessageSP.clone();
      }
      cloned.sendNode =  this.sendNode;
      cloned.selfNode = this.selfNode;
      return cloned;//TODO 这个clone是父类还是子类
    } catch (CloneNotSupportedException e) {
      throw new AssertionError();
    }
  }
}