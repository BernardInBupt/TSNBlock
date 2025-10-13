package TSNBlock.node.node;

import TSNBlock.node.routing.AbstractRoutingTable;
import TSNBlock.node.routing.NetDevCoreTable;
import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.PBFTVoteBlockTask;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static TSNBlock.node.node.End.messageScheduled;
import static TSNBlock.node.task.AbstractMessageTask.getNextRouteNodeID;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.simulator.Timer.*;

public abstract class NetDev extends Node {
    protected final Queue<AbstractMessageTask>[] inputPortQueue;
    protected final Queue<AbstractMessageTask>[] outputPortQueue;
    protected final Map<Integer, Long> NetDevAvailableTransmissionTime = new HashMap<>();
    protected final Set<Integer> SerialStatus = new HashSet<>();// 序列化状态 安排序列化置入，完成后发生移除PortID。

    public NetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
        this.SpareInterfaces = IntStream.rangeClosed(1, PORTQUEUESIZE)
                .boxed()
                .collect(Collectors.toCollection(LinkedList::new));

        try {
            super.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    NetDev.class).newInstance(this);
            this.setNumConnection(numConnection);
        } catch (Exception e) {
            e.printStackTrace();
        }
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
            NetDevAvailableTransmissionTime.put(i, 0L);
        }
        outputPortQueue = tempOutputPortQueue;
    }
    /**
     * 标识类
     */
    public String identify() {
        return "NetDev";
    }

    /**
     * 重置回起始状态,不改组网络
     */
    public void reset(){
        super.reset();
    }

    public void sendMessage(AbstractMessageTask message) {
        int nextNodeID = getNextRouteNodeID(this.nodeID, message.to.nodeID);
        int TransmissionDelay = (int) ((double)message.getLength()/BANDWIDTH);
        if(message.FragmentFlag == true){
            if(NODE_MAP.get(nextNodeID).identify() == "End"){// 终端汇聚数据
                TransmissionDelay = EndMTUTransmissionDelay;
            }else{// 网络设备汇聚数据
                TransmissionDelay = NetDevMTUTransmissionDelay;
            }
        }
        long ScheduleTime = getCurrentTime();
        int PortID = ((NetDevCoreTable)this.routingTable).nodeMacPortMap.get(nextNodeID).get(1).InterfaceOut;
        SerialStatus.remove(PortID);
        System.out.println("Sending PortID:" + PortID + " At " + getCurrentTime());
        if(NetDevAvailableTransmissionTime.get(PortID) > ScheduleTime){
            ScheduleTime = NetDevAvailableTransmissionTime.get(PortID);
            NetDevAvailableTransmissionTime.put(PortID, NetDevAvailableTransmissionTime.get(PortID) + TransmissionDelay);
        }else{
            NetDevAvailableTransmissionTime.put(PortID, ScheduleTime  + TransmissionDelay);
        }
       // if(message.from.getNodeID()==2 && message.to.getNodeID()==1){
       //     System.out.println("Forwarding: "+ this.getNodeID() +" No:" + message.FragmentNo);
       // }
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            if(message.FragmentNo == message.TotalFragment){
                int scheduletime = messageScheduled.get(((PBFTVoteBlockTask) message).getPhase()).get(message.getFrom().getNodeID()).get(message.getTo().getNodeID()).
                        get(this.nodeID);
                HOPMEASURE_TEXT_FILE.println(this.nodeID + "NODEID,Phase:"+ ((PBFTVoteBlockTask) message).getPhase()+ " From:" +message.getFrom().getNodeID()+" To:"+ message.getTo().getNodeID() + "Send  CurrentTime Is" + getCurrentTime() + " Schedule:" + scheduletime);
            }else{
                HOPMEASURE_TEXT_FILE.println(this.nodeID + "NODEID,Phase:"+ ((PBFTVoteBlockTask) message).getPhase()+ " From:" +message.getFrom().getNodeID()+" To:"+ message.getTo().getNodeID() + "Send  CurrentTime Is" + getCurrentTime() + " No:" + message.FragmentNo);
            }
        }
        message.goToNextRouteNode();// 转发
        // if(((PBFTVoteBlockTask) message).getPhase() == 3){
        //     BLOCK_CONSENSUS_TEXT_FILE.println("ToNode："+((PBFTVoteBlockTask) message).getTo().getNodeID()+" 转发时间："+getCurrentTime()%PBFTBLOCKINTERVAL+" 传播时间："+((PBFTVoteBlockTask) message).experienceDuration(false));
        // }
        putScheduledMesTask(message, ScheduleTime, TransmissionDelay);// 第N个分片
        // System.out.println(this.nodeID + "NODEID Send,Phase:"+ ((PBFTVoteBlockTask) message).getPhase()+ " From:" +message.getFrom().getNodeID()+" To:"+ message.getTo().getNodeID() + " Arrived Time:" + (getCurrentTime()+Duration));
        // if(message.getFrom().getNodeID() == 1 && message.getTo().getNodeID() == 2)
            // System.out.println("Send From: " + message.getFrom().getNodeID() + " To: " + message.getTo().getNodeID() + "No:" + message.FragmentNo + "Time:" + (getCurrentTime()+Duration));
    }
}