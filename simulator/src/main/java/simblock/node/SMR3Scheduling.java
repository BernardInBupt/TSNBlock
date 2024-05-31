package simblock.node;

import simblock.node.node.End;
import simblock.node.node.NetDev;

import java.util.*;

import static simblock.node.node.Node.NODE_MAP;
import static simblock.node.routing.AbstractRoutingTable.*;
import static simblock.settings.SimulationConfiguration.*;
import static simblock.simulator.Simulator.SIMULATED_ENDS;
import static simblock.simulator.Simulator.SIMULATED_NET_DEVS;

//https://blog.csdn.net/weixin_51326478/article/details/134130795 java常见的8种数据结构
public class SMR3Scheduling {
    private static final int MaxDelay = INF;   //
    private static final int PROPGATIONJITTER = 2 * CYCLE; //
    private static final int PROCESSCYCLE = NETDEVPROCESSDURATION;
    private static final int LIMIT = CYCLE/NETDEVPROCESSDURATION;
    private static final int RESERVED_BANDWIDTH = BANDWIDTH;//125*1024*1024;

    // 将transmissionDelay转化为const
    private static int transmsionDelayPP = (int)(Math.ceil((double)1000*dataSizePP/RESERVED_BANDWIDTH));
    private static int transmsionDelayP = (int)(Math.ceil((double)1000*dataSizeP/RESERVED_BANDWIDTH));
    private static int transmsionDelayC = (int)(Math.ceil((double)1000*dataSizeC/RESERVED_BANDWIDTH));

    private static final int processInterval = 0;
    private static final int startTime = 0;



    private static Map<Integer, Map<Integer, Integer>> NetDevCapacity = new HashMap<Integer, Map<Integer, Integer>>();
    private static Map<Integer, Map<Integer, Integer>> NetDevProcessCapacity = new HashMap<Integer, Map<Integer, Integer>>();
    private static final Map<Integer,Integer> VoteCountP = new HashMap<>();//
    private static final Map<Integer,Integer> VoteCountC = new HashMap<>();//
    private static final PriorityQueue<ScheduledRequest> ScheduledRequestQueue = new PriorityQueue<>();

    public static class Request implements Comparable<Request> { //Request
        public int dataSize;
        public int startTime;
        public int completeTime;
        public int delay;
        public ScheduledRequest scheduledRequest;
        public Request(int dataSize, int startTime, Integer endTime, int delay, ScheduledRequest scheduledRequest) {
            this.dataSize = dataSize;
            this.startTime = startTime;
            this.completeTime = endTime;
            this.delay = delay;
            this.scheduledRequest = scheduledRequest;
        }
        // 值作为接收者 值语义
        public int GetRequestLength(){
            return (int) (this.completeTime -this.startTime);
        }

        public String toString() {
            return "Request{" +
                    "dataSize=" + dataSize +
                    ", startTime='" + startTime + '\''  +
                    ", completeTime='" + completeTime + '\'' +
                    '}';
        }
        /**
         * Compares the two Block Height.
         */
        @Override
        public int compareTo(Request o) {
            return (this.startTime - o.startTime);
        }
    }

    public static class ScheduledRequest implements Comparable<ScheduledRequest> { //Request
        public End from;
        public End to;
        public int phase;
        public int schduledTime;
        public ScheduledRequest(End from, End to, int phase, Integer schduledTime) {
            this.from = from;
            this.to = to;
            this.phase = phase;
            this.schduledTime = schduledTime;

        }
        public String toString() {
            return "Request{" +
                    "from=" + from +
                    ", to='" + to + '\''  +
                    ", phase='" + phase + '\''  +
                    ", schduledTime='" + schduledTime + '\'' +
                    '}';
        }
        /**
         * Compares the two Block Height.
         */
        @Override
        public int compareTo(ScheduledRequest o) {
            return this.schduledTime - o.schduledTime;
        }
    }

    public static void main(int MAXTIME) {
        for(NetDev dev:SIMULATED_NET_DEVS){
            NetDevCapacity.put(dev.getNodeID(),new HashMap<>());
            NetDevProcessCapacity.put(dev.getNodeID(),new HashMap<>());
        }
        for(End end:SIMULATED_ENDS){
            VoteCountP.put(end.getNodeID() ,0);
            VoteCountC.put(end.getNodeID() ,0);
        }
        // TODO startTime和Completion还是有问题。
        // Request的startTime和Completion
        //      1.最早时机加上抖动：最早时机是收获2/3选票的时刻。
        //      2.2/3以上的选票没有：最早时机是收获2/3选票的时刻。

        DeterminePBFTRequest(MAXTIME);
    }
    public static int getCycle(int Time){
        return Time/CYCLE + 1;

    }
    public static int getProcessCycle(int Time){
        return Time/PROCESSCYCLE + 1;

    }

    // TODO 优化N方的遍历方法
    public static void DeterminePBFTRequest(int MAXTIME) {
        int L = 0;
        PriorityQueue<Request> ppRequestQueue = new PriorityQueue<>();
        PriorityQueue<Request> pRequestQueue = new PriorityQueue<>();
        PriorityQueue<Request> cRequestQueue = new PriorityQueue<>();

        for(int j = 1; j < NUM_OF_NODES; j++) {
            ppRequestQueue.add(new Request(dataSizePP,startTime + 0, -1, distanceGraph[L][j],
                    new ScheduledRequest(((End) NODE_MAP.get(L+1)),((End) NODE_MAP.get(j+1)),1,-1)));
        }
        DeterminePhase(ppRequestQueue, pRequestQueue, MAXTIME, 1);
        DeterminePhase(pRequestQueue, cRequestQueue, MAXTIME, 2);
        DeterminePhase(cRequestQueue, null, MAXTIME, 3);
        // for (ScheduledRequest r: ScheduledRequestQueue) {
        //     System.out.println(r);
        // }
        while(!ScheduledRequestQueue.isEmpty()) {
            System.out.println(ScheduledRequestQueue.remove());
        }

        System.out.println("DeterminePBFTRequest Finished");


        // int[][] startDij2 = new int[NODE][NODE];
        // int[][] finishedDij2 = new int[NODE][NODE];
        //
        // for(int i = 0; i < NODE; i++) {
        //     for(int j = 0; j < NODE; j++) {
        //         if(i==L){
        //             finishedDij2[i][j] = MaxDelay;
        //             startDij2[i][j] = MaxDelay;
        //         }else{
        //             if (i==j){
        //                 startDij2[i][j] = MaxDelay;
        //                 finishedDij2[i][j] = MaxDelay;
        //             }else{
        //                 startDij2[i][j] = transmsionDelayPP + finishedDij1[L][i];
        //                 finishedDij2[i][j] = startDij2[i][j] + distanceGraph[i][j];
        //             }
        //         }
        //     }
        // }
        //
        //
        // int[][] startDij3 = new int[NODE][NODE];
        // int[][] finishedDij3 = new int[NODE][NODE];
        // for(int i = 0; i < NODE; i++) {
        //     int value23 = find23(finishedDij2,i);
        //     for(int j = 0; j < NODE; j++) {
        //         if (i==j){
        //             finishedDij3[i][j] = MaxDelay;
        //             startDij3[i][j] = MaxDelay;
        //         }else{
        //             startDij3[i][j] =  transmsionDelayP + value23;
        //             finishedDij3[i][j] = startDij3[i][j] + distanceGraph[i][j]  + transmsionDelayC;
        //         }
        //     }
        // }
        // Dij2 = finishedDij2;
        // Dij3 = finishedDij3;
        //
        //
        //
        // // **找出调度包，依次生成待调度Request队列
        // while (true){
        //     int[] result = findMin(startDij1, startDij2, startDij3);
        //     int selI = result[0];
        //     int selJ = result[1];
        //     int Round = result[2];
        //     if (selI==0&&selJ==0&&Round==0) {
        //         break;
        //     }
        //     // 能最早发送时间和必须完成的时间
        //     System.out.printf("选中包是 %d,%d 位于第%d轮\n", selI, selJ, Round);
        //     switch (Round) {//endTime可以保证
        //         case 1:
        //             RequestQueue.add(new Request(dataSizePP,startTime + startDij1[selI][selJ], startTime + finishedDij1[selI][selJ], distanceGraph[selI][selJ]));
        //             startDij1[selI][selJ]=MaxDelay;
        //             break;
        //         case 2:
        //             RequestQueue.add(new Request(dataSizeP,startTime + startDij2[selI][selJ], startTime + finishedDij2[selI][selJ], distanceGraph[selI][selJ]));
        //             startDij2[selI][selJ]=MaxDelay;
        //             break;
        //         case 3:
        //             RequestQueue.add(new Request(dataSizeC,startTime + startDij3[selI][selJ] + processInterval, startTime + finishedDij3[selI][selJ], distanceGraph[selI][selJ]));
        //             startDij3[selI][selJ]=MaxDelay;
        //             break;
        //     }
        // }
        //
        // System.out.println(distanceGraph);
        // System.out.println("ToTransmitCount" + ToTransmitCount);
    }
    public static void DeterminePhase(PriorityQueue<Request> PhaseQueue, PriorityQueue<Request> NextPhaseQueue, int MAXTIME,int phase){
        Set<Integer> occupation = new HashSet<>();
        for(Request r : PhaseQueue) {
            occupation.clear();
            int time_shift = 0;
            int theCycleProcess;
            int nextNextDevID = r.scheduledRequest.from.getNodeID();
            int prevNextDevID = r.scheduledRequest.from.getNodeID();
            int preDDL = 0;
            int ToleranceQueueLen = 5;
            nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
            preDDL = (MAKEVOTEPROCESSDURATION + r.startTime + time_shift + distanceGraph[prevNextDevID -1][nextNextDevID -1] + (r.dataSize / RESERVED_BANDWIDTH));
            theCycleProcess = getProcessCycle(preDDL);
            while (time_shift < MAXTIME){
                if (NODE_MAP.get(nextNextDevID).identify()!="End"){//未安排完成，继续安排
                    if(!NetDevProcessCapacity.get(nextNextDevID).containsKey(theCycleProcess)){//下一节点有空闲带宽资源，安排
                        NetDevProcessCapacity.get(nextNextDevID).put(theCycleProcess, 0);
                        occupation.add(theCycleProcess);
                        prevNextDevID = nextNextDevID;
                        nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
                        preDDL = preDDL + distanceGraph[prevNextDevID -1][nextNextDevID -1] + (r.dataSize / RESERVED_BANDWIDTH);
                        theCycleProcess = getProcessCycle(preDDL);
                    }else if(NetDevProcessCapacity.get(nextNextDevID).get(theCycleProcess)<=ToleranceQueueLen&&checkQueueAvailable(nextNextDevID, theCycleProcess)){
                        int queueNum = NetDevProcessCapacity.get(nextNextDevID).get(theCycleProcess);
                        int queueCycleShift = 0;
                        while(queueNum >= 0){
                            if(NetDevProcessCapacity.get(nextNextDevID).containsKey(theCycleProcess + queueCycleShift)){
                                NetDevProcessCapacity.get(nextNextDevID).put(theCycleProcess + queueCycleShift, NetDevProcessCapacity.get(nextNextDevID).get(theCycleProcess + queueCycleShift) + 1);
                            }
                            else{
                                NetDevProcessCapacity.get(nextNextDevID).put(theCycleProcess + queueCycleShift, 0);
                            }
                            occupation.add(theCycleProcess + queueCycleShift);
                            queueNum--;
                            queueCycleShift++;
                        }
                        prevNextDevID = nextNextDevID;
                        nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
                        preDDL = preDDL + distanceGraph[prevNextDevID -1][nextNextDevID -1] + (r.dataSize / RESERVED_BANDWIDTH);
                        theCycleProcess = getProcessCycle(preDDL);
                    }else{//下一节点没有资源，增加偏移，重新安排
                        time_shift += PROCESSCYCLE;
                        prevNextDevID = r.scheduledRequest.from.getNodeID();
                        nextNextDevID = next[prevNextDevID - 1][r.scheduledRequest.to.getNodeID() - 1] + 1;
                        preDDL = (MAKEVOTEPROCESSDURATION + r.startTime + time_shift + distanceGraph[prevNextDevID -1][nextNextDevID -1] + (r.dataSize / RESERVED_BANDWIDTH));
                        theCycleProcess = getProcessCycle(preDDL);
                        for (Integer occupiedCycle : occupation) {
                            if(NetDevProcessCapacity.get(nextNextDevID).get(occupiedCycle)==0){
                                NetDevProcessCapacity.get(nextNextDevID).remove(occupiedCycle);
                            }
                            else{
                                NetDevProcessCapacity.get(nextNextDevID).put(occupiedCycle, NetDevProcessCapacity.get(nextNextDevID).get(occupiedCycle) - 1);
                            }
                        }
                        occupation.clear();
                    }
                }
                else{//安排完成
                    r.scheduledRequest.schduledTime = r.startTime + time_shift;
                    ScheduledRequestQueue.add(r.scheduledRequest);
                    r.completeTime = MAKEVOTEPROCESSDURATION + r.startTime + time_shift + r.delay + 2 * CYCLE;//TODO 是否CYCLE化
                    if(phase == 1){
                        for(End neighbor:r.scheduledRequest.to.getPeers()){
                            NextPhaseQueue.add(new Request(dataSizeP,r.completeTime, -1, distanceGraph_Node(r.scheduledRequest.to, neighbor),
                                    new ScheduledRequest((r.scheduledRequest.to), neighbor, 2, -1)));
                        }
                    }else if(phase == 2){
                        VoteCountP.put(r.scheduledRequest.to.getNodeID(), VoteCountP.get(r.scheduledRequest.to.getNodeID())+1 );
                        if(VoteCountP.get(r.scheduledRequest.to.getNodeID()) == ((int)Math.ceil((NUM_OF_NODES/3.0)*2))){
                            for(End neighbor:r.scheduledRequest.to.getPeers()){
                                NextPhaseQueue.add(new Request(dataSizeC,r.completeTime, -1, distanceGraph_Node(r.scheduledRequest.to, neighbor),
                                        new ScheduledRequest((r.scheduledRequest.to), neighbor, 3, -1)));
                            }
                        }
                    }else if(phase == 3){
                        VoteCountC.put(r.scheduledRequest.to.getNodeID(), VoteCountC.get(r.scheduledRequest.to.getNodeID())+1 );
                        if(VoteCountC.get(r.scheduledRequest.to.getNodeID()) == ((int)Math.ceil((NUM_OF_NODES/3.0)*2))){
                            System.out.println("consensus Time Predicted:" + r.completeTime);
                        }
                    }
                    break;
                }
                if(time_shift > (0.5 * CYCLE) && ToleranceQueueLen==5){
                    time_shift = 0;
                    ToleranceQueueLen = 10;
                    System.out.println("Warn time_shift overflow");
                }
                if(time_shift > (1.0 * CYCLE) && ToleranceQueueLen==10){
                    time_shift = 0;
                    ToleranceQueueLen = 15;
                    System.out.println("WARN time_shift overflow");
                }
                if(time_shift > (2.0 * CYCLE) && ToleranceQueueLen==10){
                    System.out.println("ERROR time_shift overflow");
                }
            }
            if(time_shift > MAXTIME){
                System.out.println("Error time_shift Out of Limit");
            }
        }
    }
    public static boolean checkQueueAvailable(int nextNextDevID, int theCycleProcess){
        int queueNum = NetDevProcessCapacity.get(nextNextDevID).get(theCycleProcess);
        int queueCycleShift = 0;
        while(queueNum >= 0){
            if(NetDevProcessCapacity.get(nextNextDevID).containsKey(theCycleProcess + queueCycleShift)){
                if(!(NetDevProcessCapacity.get(nextNextDevID).get(theCycleProcess + queueCycleShift) <= PORTQUEUELENGTHLIMIT)){
                    return false;
                }
            }
            queueNum--;
            queueCycleShift++;
        }
        return true;
    }
    public static int[] findMin(int[][] Dij1, int[][] Dij2, int[][] Dij3){
        int[] result = {0,0,0};

        int selI = 0;
        int selJ = 0;
        int Round = 0;
        int MinDelay = MaxDelay;
        int NODE = distanceGraph[0].length;

        for(int i = 0; i < NODE; i++) {
            for(int j = 0; j < NODE; j++) {
                if (Dij1[i][j] < MaxDelay && (Dij1[i][j]<MinDelay)){//当前值合法，且当前值更小
                    MinDelay = Dij1[i][j];
                    selI = i;
                    selJ = j;
                    Round = 1;
                }
            }
        }

        for(int i = 0; i < NODE; i++) {
            for(int j = 0; j < NODE; j++) {
                if (Dij2[i][j] < MaxDelay && (Dij2[i][j]<MinDelay)){
                    MinDelay = Dij2[i][j];
                    selI = i;
                    selJ = j;
                    Round = 2;
                }
            }
        }

        for(int i = 0; i < NODE; i++) {
            for(int j = 0; j < NODE; j++) {
                if (Dij3[i][j] < MaxDelay && (Dij3[i][j]<MinDelay)){
                    MinDelay = Dij3[i][j];
                    selI = i;
                    selJ = j;
                    Round = 3;
                }
            }
        }
        result[0]=selI;
        result[1]=selJ;
        result[2]=Round;

        return result;

    }
    public static int find23(int[][] distanceGraph, int selJ){
        int NODE = distanceGraph[0].length;
        int[][] tempDij = transpose(distanceGraph);
        int[] sortNumbers = tempDij[selJ];

        Arrays.sort(sortNumbers);
        //fmt.Println(sortNumbers)

        return sortNumbers[(int) Math.floor((double)NODE/3*2)]; //Indeed (NODE/3*2)+1

    }
    // creating a function to find transpose
    public static int[][] transpose(int[][] originalArray){
        int NODE = distanceGraph[0].length;
        int[][] transposedArray = new int[NODE][NODE];

        // 遍历原数组并赋值给转置数组
        for (int i = 0; i < NODE; i++) {
            for (int j = 0; j < NODE; j++) {
                transposedArray[j][i] = originalArray[i][j];
            }
        }
        return transposedArray;
    }
}
// public static long checkOneAndScheduled(Request currRequest){
//     // currRegion.Value.endTime - (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay) > currRequest.startTime
//     int scheduledCycle = getCycle((currRequest.startTime + (currRequest.dataSize / RESERVED_BANDWIDTH + PROPGATIONJITTER + currRequest.delay)));
//     if(NetDevCapacity.get(1).containsKey(scheduledCycle)){
//         if(NetDevCapacity.get(1).get(scheduledCycle)<LIMIT){
//             NetDevCapacity.get(1).put(scheduledCycle, NetDevCapacity.get(1).get(scheduledCycle)+1);
//             return scheduledCycle*CYCLE;
//         }else{
//             System.out.println("NetDevCapacity.get(1).get(scheduledCycle)>LIMIT");
//             return -1;
//         }
//     }
//     else {
//         NetDevCapacity.get(1).put(scheduledCycle,1);
//         return scheduledCycle*CYCLE;
//     }
// }