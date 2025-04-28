package simblock.node.node;

import simblock.node.routing.NetDevCoreTable;
import simblock.node.task.*;

import java.util.HashSet;
import java.util.LinkedList;
import java.util.Queue;
import java.util.Set;

import static simblock.math.PoissonProbability.poissonProbability;
import static simblock.node.node.End.messageScheduled;
import static simblock.node.routing.AbstractRoutingTable.next;
import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Main.MESSAGEQUEUETIME;
import static simblock.simulator.Simulator.addSimulatedResendMesTimes;
import static simblock.simulator.Main.DEBUGGER_TEXT_FILE;
import static simblock.simulator.Timer.*;
import static simblock.simulator.Timer.getCurrentTime;

public class BENetDev extends NetDev {
    final int BandWidth = BANDWIDTH;
    private boolean InputProcessStatus = false;
    private boolean OutputProcessStatus = false;
    public void setInputProcessStatus(boolean inputProcessStatus) {
        this.InputProcessStatus = inputProcessStatus;
    }
    public void setOutputProcessStatus(boolean outputProcessStatus) {
        this.OutputProcessStatus = outputProcessStatus;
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
    protected final Queue<AbstractMessageTask>[] inputPortQueue;
    protected final Queue<AbstractMessageTask> inputPortLogicQueue = new LinkedList<AbstractMessageTask>();;// 模拟逻辑单队列
    protected final Queue<AbstractMessageTask>[] outputPortQueue;
    protected final Queue<AbstractMessageTask> outputPortLogicQueue= new LinkedList<AbstractMessageTask>();;// 模拟逻辑单队列

    public BENetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
        @SuppressWarnings("unchecked")
        Queue<AbstractMessageTask>[] tempInputPortQueue = (Queue<AbstractMessageTask>[]) new LinkedList<?>[PORTQUEUESIZE];
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            tempInputPortQueue[i] = new LinkedList<AbstractMessageTask>();
        }
        inputPortQueue = tempInputPortQueue;
        @SuppressWarnings("unchecked")
        Queue<AbstractMessageTask>[] tempOutputPortQueue = (Queue<AbstractMessageTask>[]) new LinkedList<?>[PORTQUEUESIZE];
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            tempOutputPortQueue[i] = new LinkedList<AbstractMessageTask>();
        }
        outputPortQueue = tempOutputPortQueue;

    }
    /**
     * 重置回起始状态,不改组网络
     */
    public void reset(){
        super.reset();
        this.inputPortSelIndex = 0;
        // this.outputPortSelIndex = 0;
        InputProcessStatus = false;
        OutputProcessStatus = false;
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            this.inputPortQueue[i].clear();
        }
        for (int i = 0; i < PORTQUEUESIZE; i++) {
            this.outputPortQueue[i].clear();
        }
        this.inputPortLogicQueue.clear();
        this.outputPortLogicQueue.clear();
    }
    public static Set<Integer> DebugSet1 = new HashSet<>();//用于MTU Debug 接收到的总数
    public static Set<Integer> DebugSet2 = new HashSet<>();//用于MTU Debug
    public static Set<Integer> DebugSet3 = new HashSet<>();//用于MTU Debug 接收到的总数
    public static Set<Integer> DebugSet4 = new HashSet<>();//用于MTU Debug 接收到的总数
    public static Set<Integer> DebugSet5 = new HashSet<>();//用于MTU Debug 接收到的总数



    /**
     * 接收的时间
     *
     * @param message the message
     */
    public void receiveMessage(AbstractMessageTask message) {
        // 忽略接收时进入输入队列的拥塞情况
        // TODO slice MTU
        // int SliceNum = (int)Math.ceil((double) length / MTU);
        // 1接收延迟
        // DEBUGGER_TEXT_FILE.println("NODEID:" + this.getNodeID()+"selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
        int length = message.getLength();
        int ReceptionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);// 不存在撞车collision
        if(message.FragmentFlag == true){
            length = message.FragmentSize;

            if(message.sendNode.identify() == "End"){// 终端汇聚数据
                ReceptionDelay = EndMTUTransmissionDelay;
            }else{// 网络设备汇聚数据
                ReceptionDelay = NetDevMTUTransmissionDelay;
            }
        }
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            int ScheduledTime = messageScheduled.get(((PBFTVoteBlockTask) message).getPhase()).get(message.getFrom().getNodeID()).get(message.getTo().getNodeID()).
                    get(this.nodeID);
            if(ScheduledTime < (getCurrentTime()%PBFTBLOCKINTERVAL)){
                System.out.println("Warn Time-OverTime scheduledTime:" + ScheduledTime + "\tCurrentTime:" + getCurrentTime());
                // AddOverTimeTimes() ;
            }
            System.out.println("NODEID:" + this.nodeID + "Receive PBFTVoteBlockTask at" + ScheduledTime + "CurrentTime Is" + getCurrentTime()%PBFTBLOCKINTERVAL);
        }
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
            MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).StartQueueTime.Probability = 1;
            MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).StartQueueTime.LastTime = getCurrentTime();
            MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).StartQueueTime.FinalTime = getCurrentTime();
        }
        // 输入队列延迟
        // Process
        message.EnInputTime = getCurrentTime();
        if(QUEUENETDEVMODE == "PRIVATE"){
            int QueueIndex = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(message.sendNode.getNodeID());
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
        else if(QUEUENETDEVMODE == "SINGLE"){
            if(InputProcessStatus ==false && inputPortLogicQueue.isEmpty()){
                setInputProcessStatus(true);// 该布尔值确定了处理数据包的链式过程，如果为真则正在处理于是进入排队池等待，处理完成的触发器
                if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message EnInputQueue:"+ message + "CurrentTime:" + getCurrentTime());
                processMessage(message);
                // TODO 忘记意义了
                // if(scheduleMessage()!=null){
                //     System.out.println("Error");
                // }
            }
            // Queue
            else{
                //congestion
                if(ENABLE_INPUTPORT_CONGESTION && inputPortLogicQueue.size() >= PORTQUEUELENGTHLIMIT){
                    if(ENABLE_CONGESTION_WARNING)DEBUGGER_TEXT_FILE.println("WARNING CONGESTION message:"+ message);
                    reTransmission(message);
                }
                else{
                    inputPortLogicQueue.add(message);
                    if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message EnInputQueue:"+ message + "CurrentTime:" + getCurrentTime());

                }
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
    // TODO 已验证代码 待稳定////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    /**
     * scheduledMessage message.处理时间
     *
     * @param message the message
     */
    public void processMessage(AbstractMessageTask message) {
        if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message DeInputQueue:"+ message + "CurrentTime:" + getCurrentTime());
        // 代码1 该代码有高概率冒险
        int ProcessNum = 0;
        int ServerIndex = 1;
        int delay = 0;
        while(ProcessNum == 0){
            while(ServerIndex <= NETDEVPROCESSTHREAD){
                double r = Math.random();
                int randomProcessNum = 0;//本次处理的量
                double SumProbability = poissonProbability(Lambda,0,1);
                while(r > SumProbability){
                    ProcessNum ++;
                    randomProcessNum++;
                    SumProbability += poissonProbability(Lambda,randomProcessNum,1);
                }
                ServerIndex ++ ;
            }
            ServerIndex = 1;
            delay ++;
        }
        // 最后一次要链式处理，以关闭出队轮询

        AbstractMessageTask Lastmessage = message;
        while(ProcessNum > 0) {
            AbstractMessageTask processMessage = scheduleMessage();// 下一个处理的数据包
            if(processMessage==null){
                break;
            }else{
                en_Output_QueueMessage(Lastmessage);
                Lastmessage = processMessage;
                if(Lastmessage.from.getNodeID()==1 && Lastmessage.to.getNodeID()==2){
                    DebugSet1.add(Lastmessage.FragmentNo);
                }
                // if(Lastmessage.getFrom().getNodeID() == 1 && Lastmessage.getTo().getNodeID() == 2)
                //     System.out.println("Input From: " + Lastmessage.getFrom().getNodeID() + " To: " + Lastmessage.getTo().getNodeID() + "No:" + Lastmessage.FragmentNo);
            }
            ProcessNum --;
        }
        putTask(new Scheduled_NetDev_ProcessTask(this, delay, getCurrentTime()+delay, Lastmessage));


        //代码2 该代码有低概率冒险
        // double r = Math.random();
        // double aPoissonProbability = poissonProbability(Lambda,1,1);
        // int delay = 1;
        // // 空处理
        // while(r < poissonProbability(Lambda,0,1)){
        //     r = Math.random();
        //     delay ++;
        // }
        // // 第一次处理要链式处理，以关闭出队轮询
        // putTask(new Scheduled_NetDev_ProcessTask(this, delay, getCurrentTime()+delay, message));
        // // 第二次处理不要链式处理
        // int randomProcessNum = 2;//本次处理的量
        // double SumProbability = poissonProbability(Lambda,0,1) + poissonProbability(Lambda,1,1) +
        //         poissonProbability(Lambda,2,1);
        // if(SumProbability>0 && SumProbability<= 1.0) {
        //     while(r > SumProbability){
        //         AbstractMessageTask scheduleMessage = scheduleMessage();// 下一个处理的数据包
        //         if(scheduleMessage==null){
        //             break;
        //         }else{
        //             en_Output_QueueMessage(scheduleMessage);
        //             randomProcessNum++;
        //             SumProbability += poissonProbability(Lambda,randomProcessNum,1);
        //         }
        //     }
        // }
        // else {
        //     System.out.println("Error Setting");
        // }

    }
    // TODO 待验证代码////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    public void doScheduledNetDevProcessTask(AbstractScheduledTask task){
        en_Output_QueueMessage(((Scheduled_NetDev_ProcessTask) task).messageTask);
        AbstractMessageTask scheduleMessage = scheduleMessage();// 下一个处理的数据包

        if(scheduleMessage==null){
            setInputProcessStatus(false);
        }
        else{
            processMessage(scheduleMessage);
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
            MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).EndQueueTime.Probability = 1;
            MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).EndQueueTime.FinalTime = getCurrentTime();
            MESSAGEQUEUETIME.get(((PBFTVoteTask)message).getPhase()).get(message.from.nodeID).get(message.to.nodeID).get(this.nodeID).EndQueueTime.LastTime = getCurrentTime();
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
        // 离开输出队列
        Pre_enOutputQueueMessage(message);
        if(QUEUENETDEVMODE == "PRIVATE"){
            putTask(new Scheduled_NetDev_de_Output_QueueTask(this, 0, getCurrentTime(), message));
        }
        else if(QUEUENETDEVMODE == "SINGLE"){
            if(OutputProcessStatus == false && outputPortLogicQueue.isEmpty()){
                setOutputProcessStatus(true);// 该布尔值确定了处理数据包的链式过程，如果为真则正在处理于是进入排队池等待，处理完成的触发器
                if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message EnInputQueue:"+ message + "CurrentTime:" + getCurrentTime());
                deOutputQueue(message);
                // TODO 忘记意义了
                // if(scheduleMessage()!=null){
                //     System.out.println("Error");
                // }
            }
            // Queue
            else{
                outputPortLogicQueue.add(message);
            }
        }
    }
    public void deOutputQueue(AbstractMessageTask message){
        if(ENABLE_HOP_MEASURE)DEBUGGER_TEXT_FILE.println("message deOutputQueue:"+ message + "CurrentTime:" + getCurrentTime());
        // 第一次处理要链式处理，以关闭出队轮询
        int length = message.getLength();
        int TransmissionDelay = (int) Math.round((double) length / BandWidth * TIMECONSTANT + 1);
        long scheduledTime = getCurrentTime() + TransmissionDelay;
        putTask((new Scheduled_NetDev_de_Output_QueueTask(this, TransmissionDelay, scheduledTime, message)));
    }
    public void doScheduledNetDevdeOutputQueueTask(AbstractScheduledTask task){
        AbstractMessageTask message = ((Scheduled_NetDev_de_Output_QueueTask) task).messageTask;
        if(ENABLE_DEBBUGER_LOG)if(message.from.getNodeID()==2&&message.to.getNodeID()==1) {
            DEBUGGER_TEXT_FILE.println("selfNode:" + message.getSelfNode().getNodeID() + "next ID:" + (next[message.getSelfNode().getNodeID() - 1][message.to.getNodeID() - 1]+1));
        }
        int length = message.getLength();

        // 传输时延
        super.sendMessage(message);
        AbstractMessageTask scheduleMessage = outputPortLogicQueue.poll();// 下一个处理的数据包
        if(scheduleMessage==null){
            setOutputProcessStatus(false);
        }
        else{
            deOutputQueue(scheduleMessage);
        }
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
            // enOutputQueueMessage(((Scheduled_NetDev_ProcessTask) task).messageTask);
            // AbstractMessageTask scheduleMessage = scheduleMessage(null);
            // if(scheduleMessage==null){
            //     setProcessStatus(false);
            // }
            // else{
            //     processMessage(scheduleMessage);
            // }
            return;
        }

        //* deOutputQueue();
        // 输出队列出队
        if(task instanceof Scheduled_NetDev_de_Output_QueueTask){
            doScheduledNetDevdeOutputQueueTask(task);
            return;
        }
    }

    // * 超时重传
    public void reTransmission(AbstractMessageTask message){
        message.ReSetSelfNode();
        putScheduledMesTask(message, (int)(message.StartTime + RTT));
        message.goToNextRouteNode();
        message.retransmitFlag = true;
        message.StartTime = message.StartTime + RTT;
        if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("reTransmission:" + message.StartTime);
        addSimulatedResendMesTimes();
    }

}


