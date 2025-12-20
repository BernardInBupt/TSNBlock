package TSNBlock.node.node;

import TSNBlock.node.routing.AbstractRoutingTable;
import TSNBlock.node.routing.NetDevCoreTable;
import TSNBlock.node.task.*;

import java.util.*;

import static TSNBlock.node.node.ElectEnd.AddOverTimeTimes;
import static TSNBlock.node.node.End.messageScheduled;
import static TSNBlock.node.node.Node.NODE_MAP;
import static TSNBlock.node.routing.AbstractRoutingTable.next;
import static TSNBlock.node.task.AbstractMessageTask.getNextRouteNodeID;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Main.*;
import static TSNBlock.simulator.Simulator.addSimulatedResendMesTimes;
import static TSNBlock.simulator.Timer.*;
import static TSNBlock.simulator.Timer.getCurrentTime;

public class BENetDev extends NetDev {
    final int BandWidth = BANDWIDTH;
    private int AvailableProcessThread = NETDEVPROCESSTHREAD;
    private boolean InputProcessStatus = false;// 	弃用
	private Map<Integer, Boolean> OutputProcessStatus = new HashMap<Integer, Boolean>();// Output是否已有安排，已有安排就排队 目前只有0会用到 index不是no
    public void setInputProcessStatus(boolean inputProcessStatus) {
        this.InputProcessStatus = inputProcessStatus;
    }
    public void setOutputProcessStatus(int index , boolean Status) {
		this.OutputProcessStatus.put(index ,Status);
	}
    public static int MAXInputQueueDelay = 0 ;
    protected int inputPortSelIndex = 0;//轮询指针
    public void setInputPortSelIndex() {
        if(inputPortSelIndex < PORTQUEUESIZE -1){
            inputPortSelIndex ++;
        }
        else{
            inputPortSelIndex = 0;
        }
    }
    protected int outputPortSelIndex = 0;//轮询指针
    public void setOutputPortSelIndex() {
        if(outputPortSelIndex < PORTQUEUESIZE -1){
            outputPortSelIndex ++;
        }
        else{
            outputPortSelIndex = 0;
        }
    }


    protected final Queue<AbstractMessageTask> inputPortLogicQueue = new LinkedList<AbstractMessageTask>();;// 模拟逻辑单队列
    protected final Queue<AbstractMessageTask> outputPortLogicQueue= new LinkedList<AbstractMessageTask>();;// 模拟逻辑单队列

    public BENetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
		for (int i = 0; i < PORTQUEUESIZE; i++) {
			this.OutputProcessStatus.put(i,false);
		}
    }
    /**
     * 重置回起始状态,不改组网络
     */
    public void reset(){
        super.reset();
        this.inputPortSelIndex = 0;
        // this.outputPortSelIndex = 0;
        InputProcessStatus = false;
        for (int i = 0; i < PORTQUEUESIZE; i++) {
			this.OutputProcessStatus.put(i,false);
            this.inputPortQueue[i].clear();
			this.outputPortQueue[i].clear();
        }
        this.inputPortLogicQueue.clear();
        this.outputPortLogicQueue.clear();
    }




    /**
     * 接收的时间
     * @param message the message
     */
    public void receiveMessage(AbstractMessageTask message) {

        // 忽略接收时进入输入队列的拥塞情况
        // TODO slice MTU
        // int SliceNum = (int)Math.ceil((double) length / MTU);
        // 1接收延迟
        // DEBUGGER_TEXT_FILE.println("NODEID:" + this.getNodeID()+"selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
        int length = message.getLength();
        // int ReceptionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);// 不存在撞车collision
        int ReceptionDelay = 1;// 不存在撞车collision
        // if(message.FragmentFlag == true){
        //     length = message.FragmentSize;
        //
        //     if(message.sendNode.identify() == "End"){// 终端汇聚数据
        //         ReceptionDelay = EndMTUTransmissionDelay;
        //     }else{// 网络设备汇聚数据
        //         ReceptionDelay = NetDevMTUTransmissionDelay;
        //     }
        // }

        putTask(new Scheduled_NetDev_en_Input_QueueTask(this, ReceptionDelay, getCurrentTime()+ReceptionDelay, message));
    }
    public void doScheduledNetDevenInputQueueTask(Scheduled_NetDev_en_Input_QueueTask task){
        AbstractMessageTask message = task.messageTask;
        if(ENABLE_DEBBUGER_LOG)if(message.from.getNodeID()==2&&message.to.getNodeID()==1) {
            DEBUGGER_TEXT_FILE.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
        }
        enInputQueueMessage(message);
    }
    /**
     * 排队时间
     *
     * @param message the message
     */
    public void enInputQueueMessage(AbstractMessageTask message) {
        // enQueue
        if(message instanceof PBFTVoteTask){
            // MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).StartQueueTime.Probability = 1;
            // MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).StartQueueTime.LastTime = getCurrentTime();
            // MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).StartQueueTime.FinalTime = getCurrentTime();
        }
        // 输入队列延迟
        // Process
        message.EnInputTime = getCurrentTime();
        if(message.EnInputTime < message.StartTime){
            System.out.println("StartTime:" + message.StartTime);
        }

        if(QUEUENETDEVMODE == "PRIVATE"){
            int QueueIndex = getFromToQueueIndex(this, message.sendNode.getNodeID());
            if(InputProcessStatus ==false && inputPortQueue[QueueIndex].isEmpty()){
                setInputProcessStatus(true);// 该布尔值确定了处理数据包的链式过程，如果为真则正在处理于是进入排队池等待，处理完成的触发器
                // AbstractMessageTask scheduleMessage = scheduleMessage(message);
                if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message EnInputQueue:"+ message + "CurrentTime:" + getCurrentTime());
                // processMessage(scheduleMessage);
                processMessage(message);
                if(scheduleMessage()!=null){
                    System.out.println("Error");
                }
            }
            // Queue
            else{
                //congestion
                if(ENABLE_INPUTPORT_CONGESTION && inputPortQueue[QueueIndex].size() >= PORTQUEUELENGTHLIMIT){
                    // DEBUGGER_TEXT_FILE.println("WARNING CONGESTION inputPortQueue:"+ inputPortQueue[QueueIndex].size());
                    if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION message:"+ message);
                    reTransmission(message);
                }
                else{
                    inputPortQueue[QueueIndex].add(message);
                    if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message EnInputQueue:"+ message + "CurrentTime:" + getCurrentTime());
                    // 终端发送时，数据包是同一时刻抵达的
                    // if(QueueIndex == 1){
                    //     System.out.println("inputPortQueue Size:"+ inputPortQueue[QueueIndex].size() + "CurrentTime:" + getCurrentTime());
                    // }
                }
            }
        }
        else if(QUEUENETDEVMODE == "SINGLE") {
            if (ENABLE_HOP_MEASURE)
                DEBUGGER_TEXT_FILE.println("message EnInputQueue:" + message + "CurrentTime:" + getCurrentTime());
            //congestion
            if (ENABLE_INPUTPORT_CONGESTION && inputPortLogicQueue.size() >= PORTQUEUELENGTHLIMIT) {
                if (ENABLE_CONGESTION_WARNING) DEBUGGER_TEXT_FILE.println("WARNING CONGESTION message:" + message);
                reTransmission(message);
            } else {
                processMessage(message);
            }
        }
    }

    /**
     * 调度抢占 Preempting
     *
     */
    // TODO 验证进行链式处理前会不会有存在数据包的情况
    // public AbstractMessageTask scheduleMessage(AbstractMessageTask message) {
    public AbstractMessageTask scheduleMessage() {
        // AbstractMessageTask scheduleMessage = message;
        AbstractMessageTask scheduleMessage = null;

        if(QUEUENETDEVMODE == "PRIVATE" && MULTIQUEUENETDEV_SCHDECULE_MODE == "POLL"){
            int index;
            // 轮询列表，找到最近的数据包返回，没有返回空值
            for (index = 0; index < PORTQUEUESIZE; index++) {
                if(!inputPortQueue[inputPortSelIndex].isEmpty()){
                    scheduleMessage = inputPortQueue[inputPortSelIndex].remove();// 队列为空会异常
                    int InputQueueDelay = (int) (getCurrentTime() - scheduleMessage.EnInputTime);//记录最大排队时延
                    if(InputQueueDelay > MAXInputQueueDelay){
                        MAXInputQueueDelay = InputQueueDelay;
                    }
                    // DEBUGGER_TEXT_FILE.println("inputPortQueue:" + inputPortQueue[inputPortSelIndex].toString());
                    break;
                }
                setInputPortSelIndex();
            }
        }
        else if(QUEUENETDEVMODE == "SINGLE"){
            scheduleMessage = inputPortLogicQueue.poll();
        }
        return scheduleMessage;
    }
    /**
     * scheduledMessage message.处理时间
     *
     * @param message the message
     */
    public void processMessage(AbstractMessageTask message) {
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            HOPMEASURE_TEXT_FILE.println(this.nodeID + "NODEID, Process Message:"+ message + " NO：" + message.FragmentNo + " Process CurrentTime Is" + getCurrentTime());
        }
        if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message DeInputQueue:"+ message + "CurrentTime:" + getCurrentTime());
        if(AvailableProcessThread != 0){
            AvailableProcessThread --;
            int ServerTime = (int) Math.floor(ExponentialGenerator.generateExponential(Lambda));
            ServerTime = NETDEVPROCESSDURATION;
            putTask(new Scheduled_NetDev_ProcessTask(this, ServerTime, getCurrentTime()+ServerTime, message));
        }else{
            inputPortLogicQueue.add(message);
            // System.out.println("EnQueue: " + inputPortLogicQueue.size() + "Message:" + message);
        }
    }
    // TODO 待验证代码////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    public void doScheduledNetDevProcessTask(AbstractScheduledTask task){
        en_Output_QueueMessage(((Scheduled_NetDev_ProcessTask) task).messageTask);
        AvailableProcessThread ++;
        // input队列基本不排队，这里只是保护
        if(!inputPortLogicQueue.isEmpty()){
            AbstractMessageTask scheduleMessage = scheduleMessage();// 下一个处理的数据包
            if(scheduleMessage != null){
                processMessage(scheduleMessage);
                // System.out.println("DeQueue: " + inputPortLogicQueue.size() + "Message:" + scheduleMessage);
            }
        }
    }
    /**
     * 入出队列的预操作 比如排队实际记录
     *
     * @param message the message
     */
    public void Pre_enOutputQueueMessage(AbstractMessageTask message) {
        // dequeue
        if(message instanceof PBFTVoteTask){
            // MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).EndQueueTime.Probability = 1;
            // MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).EndQueueTime.FinalTime = getCurrentTime();
            // MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).EndQueueTime.LastTime = getCurrentTime();
        }
    }
    /**
     * 排队时间
     *
     * @param message the message
     */
    public void en_Output_QueueMessage(AbstractMessageTask message) {
        // 进入输出队列
        // ***<没有排队过程>
        // ***因为处理时间大于最大传输时间，所以每次进入输出队列的包必然直接进入输出接口不需要排队。
        // 离开输出队列 多输出队列
        Pre_enOutputQueueMessage(message);
		int nextNodeID = getNextRouteNodeID(this.nodeID, message.to.nodeID);
		int QueueIndex = getFromToQueueIndex(this, nextNodeID);
		// System.out.println("QueueIndex:" + QueueIndex);
		if(OutputProcessStatus.get(QueueIndex) ==false){
			if(outputPortQueue[QueueIndex].isEmpty()){
				setOutputProcessStatus(QueueIndex,true);// 该布尔值确定了处理数据包的链式过程，如果为真则正在处理于是进入排队池等待，处理完成的触发器
			}else {
				System.out.println("Error");
			}
			deOutputQueue(message,QueueIndex);
		}else{
			outputPortQueue[QueueIndex].add(message);
		}
    }
    public void deOutputQueue(AbstractMessageTask message, int QueueIndex){
		super.sendMessage(message);// 第一个PortID不注册
		scheduleOutputPortStatus(QueueIndex);
    }
	public void scheduleOutputPortStatus(int QueueIndex) {
		AbstractMessageTask scheduleMessage = null;
		if(!outputPortQueue[QueueIndex].isEmpty()){//不为空则出列
			if(!SerialStatus.contains(QueueIndex)){
				scheduleMessage = outputPortQueue[QueueIndex].remove();
				SerialStatus.add(QueueIndex);
				deOutputQueue(scheduleMessage, QueueIndex);

			}
			long ScheduleTime = NetDevAvailableTransmissionTime.get(QueueIndex);
			if(ScheduleTime < getCurrentTime()){
				ScheduleTime = getCurrentTime();
			}
			putTaskAbsoluteTime((new Scheduled_NetDev_de_Output_QueueTask(this, -1, ScheduleTime, scheduleMessage)),
					ScheduleTime);
		}else{//为空停止服务
			setOutputProcessStatus(QueueIndex,false);
		}
	}
    public void doScheduledNetDevdeOutputQueueTask(AbstractScheduledTask task){
		AbstractMessageTask message = ((Scheduled_NetDev_de_CQF_QueueTask) task).messageTask;
		int nextNodeID = getNextRouteNodeID(this.nodeID, message.to.nodeID);
		int QueueIndex = getFromToQueueIndex(this, nextNodeID);
		deOutputQueue(message, QueueIndex);
    }

    /**
     * Do Schedule.
     *
     * @param task the message
     */
    public void doSchedule(AbstractScheduledTask task) {
        // 输入队列入队
        if(task instanceof Scheduled_NetDev_en_Input_QueueTask){
            doScheduledNetDevenInputQueueTask((Scheduled_NetDev_en_Input_QueueTask)task);
            // AbstractMessageTask message = ((Scheduled_NetDev_en_Input_QueueTask) task).messageTask;
            // if(message.from.getNodeID()==2&&message.to.getNodeID()==1) {
            //     DEBUGGER_TEXT_FILE.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
            // }
            // enInputQueueMessage(((Scheduled_NetDev_en_Input_QueueTask) task).messageTask);
            return;
        }

        // 输入队列出队，输出队列入队。之间隔着处理时延
        if(task instanceof Scheduled_NetDev_ProcessTask){
            doScheduledNetDevProcessTask(task);
            return;
        }

        //* deOutputQueue();
        // 输出队列出队
        if(task instanceof Scheduled_NetDev_de_Output_QueueTask){
            doScheduledNetDevdeOutputQueueTask(task);
            return;
        }
    }

    // TODO 超时重传不应该全局触发
    public void reTransmission(AbstractMessageTask message){
        message.ReSetSelfNode();
        // TODO 重传时需要占用带宽
        // message.from.AvailableTransmissionTime =
        putScheduledMesTask(message, (int)(message.StartTime + RTT), EndMTUTransmissionDelay);
        message.goToNextRouteNode();//重传
        message.retransmitFlag = true;
        message.StartTime = message.StartTime + RTT;
        if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("reTransmission:" + message.StartTime);
        addSimulatedResendMesTimes();
    }
	public static int getFromToQueueIndex(NetDev netdev, int toID) {
		return ((NetDevCoreTable)netdev.routingTable).nodeMacPortMap.get(toID).get(1).InterfaceOut - 1;
	}
}


