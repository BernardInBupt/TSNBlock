package simblock.node.node;

import simblock.node.routing.AbstractRoutingTable;
import simblock.node.task.AbstractMessageTask;
import simblock.node.task.PBFTVoteBlockTask;

import static simblock.node.node.BENetDev.*;
import static simblock.node.node.End.messageScheduled;
import static simblock.node.task.AbstractMessageTask.getNextRouteNodeID;
import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Timer.getCurrentTime;
import static simblock.simulator.Timer.putTask;

public abstract class NetDev extends Node {
    public NetDev(int nodeID, int regionID, String routingTableName, int numConnection) {
        super(nodeID, regionID, routingTableName, numConnection);
        try {
            super.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    NetDev.class).newInstance(this);
            this.setNumConnection(numConnection);
        } catch (Exception e) {
            e.printStackTrace();
        }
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

        int TransmissionDelay = (int) ((double)message.getLength()/BANDWIDTH);
        if(message.FragmentFlag == true){
            if(NODE_MAP.get(getNextRouteNodeID(this.nodeID, message.to.nodeID)).identify() == "End"){// 终端汇聚数据
                TransmissionDelay = EndMTUTransmissionDelay;
            }else{// 网络设备汇聚数据
                TransmissionDelay = NetDevMTUTransmissionDelay;
            }
        }
//        if(message.from.getNodeID()==2 && message.to.getNodeID()==1){
//            System.out.println("Forwarding: "+ this.getNodeID() +" No:" + message.FragmentNo);
//        }
        if(ENABLE_HOP_MEASURE&&MESSAGESCHEDULEDMODE)if(message instanceof PBFTVoteBlockTask){
            int ScheduleTime = messageScheduled.get(((PBFTVoteBlockTask) message).getPhase()).get(message.getFrom().getNodeID()).get(message.getTo().getNodeID()).
                    get(this.nodeID);
            System.out.println(this.nodeID + "NODEID Send,Phase:"+ ((PBFTVoteBlockTask) message).getPhase()+ " From:" +message.getFrom().getNodeID()+" To:"+ message.getTo().getNodeID() + " CurrentTime Is" + getCurrentTime());
        }
        message.goToNextRouteNode();
        int Duration = (message.experienceDuration(false) + TransmissionDelay);
        // System.out.println(this.nodeID + "NODEID Send,Phase:"+ ((PBFTVoteBlockTask) message).getPhase()+ " From:" +message.getFrom().getNodeID()+" To:"+ message.getTo().getNodeID() + " Arrived Time:" + (getCurrentTime()+Duration));
        putTask(message, Duration);
        if(message.from.getNodeID()==1 && message.to.getNodeID()==2){
            DebugSet4.add(message.FragmentNo);
        }
        // if(message.getFrom().getNodeID() == 1 && message.getTo().getNodeID() == 2)
            // System.out.println("Send From: " + message.getFrom().getNodeID() + " To: " + message.getTo().getNodeID() + "No:" + message.FragmentNo + "Time:" + (getCurrentTime()+Duration));
    }
}