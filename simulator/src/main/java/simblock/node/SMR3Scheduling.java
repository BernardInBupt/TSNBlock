package simblock.node;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.LinkedList;

import static simblock.node.routing.AbstractRoutingTable.distanceGraph;

//https://blog.csdn.net/weixin_51326478/article/details/134130795 java常见的8种数据结构
public class SMR3Scheduling {


    public static final int MaxSize = 200; //>3NODE+1

    public static final int MaxDelay = 1000000;   //
    public static final int CYCLE = 5; //
    public static final int propgationJitter = 2*CYCLE; //
    public static final int LIMIT = 20;

    public static final int dataSizePP = 10*1024;//10KB
    public static final int dataSizeP = 10*1024;
    public static final int dataSizeC = 100*1024;
    public static final int RESERVED_BANDWIDTH = 125*1024*1024;

    // 将transmissionDelay转化为const
    public static int transmsionDelayPP = (int)(Math.ceil((double)1000*dataSizePP/RESERVED_BANDWIDTH));
    public static int transmsionDelayP = (int)(Math.ceil((double)1000*dataSizeP/RESERVED_BANDWIDTH));
    public static int transmsionDelayC = (int)(Math.ceil((double)1000*dataSizeC/RESERVED_BANDWIDTH));

    public static final int processInterval = 0;
    public static final int startTime = 0;



    public static Map<Integer, Map<Long,Integer>> NetDevCapacity = new HashMap<Integer, Map<Long,Integer>>();
    public static class Region { //accommodating regions
        public int bandWidth;
        public long startTime;
        public long endTime;
        public Region(int bandWidth, long startTime, long endTime) {
            this.bandWidth = bandWidth;
            this.startTime = startTime;
            this.endTime = endTime;
        }
        public String toString() {
            return "Region{" +
                    "bandWidth=" + bandWidth +
                    ", startTime='" + startTime + '\''  +
                    ", endTime='" + endTime + '\'' +
                    '}';
        }

    }
    public static class Request implements Comparable<Request> { //Request
        public int dataSize;
        //MaxBW int
        public long startTime;
        public long completeTime;
        public long delay;
        public Request(int dataSize, long startTime, long endTime, int delay) {
            this.dataSize = dataSize;
            this.startTime = startTime;
            this.completeTime = endTime;
            this.delay = delay;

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
            return (int) (this.startTime - o.startTime);
        }
    }
    // 节点类
    static class Node<T> {
        T Value;
        Node<T> prev;
        Node<T> next;

        public Node(T data) {
            this.Value = data;
            this.prev = null;
            this.next = null;
        }
    }

    // 双向链表类
    public static class DoublyLinkedList<T> {
        private Node<T> head; // 链表的头节点
        private Node<T> tail; // 链表的尾节点
        private int size;     // 链表的大小

        public DoublyLinkedList() {
            head = null;
            tail = null;
            size = 0;
        }

        // 添加元素到链表尾部
        public void Append(T data) {
            Node<T> newNode = new Node<>(data);
            if (size == 0) {
                head = newNode;
                tail = newNode;
            } else {
                tail.next = newNode;
                newNode.prev = tail;
                tail = newNode;
            }
            size++;
        }

        // 在链表头部添加元素
        public void Headjoin(T data) {
            Node<T> newNode = new Node<>(data);
            if (size == 0) {
                head = newNode;
                tail = newNode;
            } else {
                head.prev = newNode;
                newNode.next = head;
                head = newNode;
            }
            size++;
        }

        // 删除元素
        public void delete(Node<T> data) {
            Node<T> current = head;
            while (current != null) {
                if (current.Value.equals(data)) {
                    if (current.prev == null) { // 删除的是头节点
                        head = current.next;
                    }
                    if (current.next == null) { // 删除的是尾节点
                        tail = current.prev;
                    }
                    if (current.prev != null) {
                        current.prev.next = current.next;
                    }
                    if (current.next != null) {
                        current.next.prev = current.prev;
                    }
                    size--;
                    return;
                }
                current = current.next;
            }
            System.out.println("Element not found in the list.");
        }

        // 获取链表大小
        public int size() {
            return size;
        }

        //插入到指定下标后
        public void InsterAfter(Node<T> prevNode ,T va){
            Node<T> node = new Node<T>(va);
            if(prevNode.next==null) {
                prevNode.next=node;
                node.prev=prevNode;
            }else {
                //获取指定下标的后一个node
                Node<T> nextNode =prevNode.next;

                //将要插入的元素和指定下标的下一个元素，做好对应关系
                nextNode.prev = node;
                node.next = nextNode;

                //将要插入的元素和指定下标的元素，做好对应关系
                prevNode.next = node;
                node.prev = prevNode;
            }
            this.size+=1;
        }

        //遍历链表
        public void Traverse() {
            Node<T> curr = this.head;
            while(curr != null) {
                System.out.println(curr.Value.toString());
                curr = curr.next;
            }
            System.out.println();
        }
    }

    public static void main(String[] args) {

        NetDevCapacity.put(1,new HashMap<>());

        // RequestQueue Initialize
        DoublyLinkedList<Region> BAGList = new DoublyLinkedList<>();
        Region theRegion = new Region(RESERVED_BANDWIDTH,0,MaxDelay);
        BAGList.Append(theRegion);
        Queue<Request> RequestQueue = new LinkedList<>();
        // TODO startTime和Completion还是有问题。
        // RequestQueue Generate
        // Request的startTime和Completion
        //      1.最早时机加上抖动：最早时机是收获2/3选票的时刻。
        //      2.2/3以上的选票没有：最早时机是收获2/3选票的时刻。

        DeterminePBFTRequest(RequestQueue);
        for(Request r : RequestQueue) {
            System.out.println("Request:" + r.toString());
        }
        while(RequestQueue.isEmpty()==false) {
            Request currRequest = RequestQueue.peek();
            Node<Region> currRegion = BAGList.head;//Region
            checkOneAndScheduled(currRequest);
//            boolean allocationFlag = false;
//            while (currRegion != null) {
//                if ((currRegion.Value.endTime - (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay) > currRequest.startTime&&//在指定时间后，可以合法发送
//                        currRegion.Value.endTime - currRegion.Value.startTime > (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay))//合法时间足够
//                        &&currRegion.Value.startTime + (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay) < currRequest.completeTime)//时间够用，来得及发送完
//                {
//                    allocationFlag = true;
//                    break;
//                }
//                currRegion = currRegion.next;
//            }
//            if (allocationFlag == false) {
//                RequestQueue.remove();
//                System.out.print("ERROR\n");
//                BAGList.Traverse();
//                System.out.println("Request:" + currRequest.toString());
//                System.out.print("出现无法分配的数据包\n");
//            } else {
//                if(currRegion.Value.startTime >= currRequest.startTime && currRegion.Value.endTime - (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay) > currRegion.Value.startTime){//
//                    currRegion.Value.startTime = currRegion.Value.startTime + (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay);
//                    if (currRegion.Value.startTime == currRegion.Value.endTime) {//尾不重合创建
//                        BAGList.delete(currRegion);
//                    }
//                }else if(currRegion.Value.endTime - (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay) > currRequest.startTime){
//                    if (currRequest.startTime + (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay) != currRegion.Value.endTime) {//尾不重合创建
//                        BAGList.InsterAfter(currRegion, new Region(RESERVED_BANDWIDTH, currRequest.startTime + (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay), currRegion.Value.endTime));
//                    }
//                    currRegion.Value.endTime = currRequest.startTime;
//                }
//                else {
//                    System.out.println("Eorrrrrrrrrrrrrrrrrrr");
//                }
//                BAGList.Traverse();
                RequestQueue.remove();
                System.out.println("Request:" + currRequest.toString());
//            }
        }
        for(Request r : RequestQueue) {
            System.out.println("Request:" + r.toString());
        }
        BAGList.Traverse();
    }
    public static long getCycle(long Time){
        return Time/CYCLE + 1;

    }
    public static long checkOneAndScheduled(Request currRequest){
        // currRegion.Value.endTime - (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay) > currRequest.startTime
        long scheduledCycle = getCycle(currRequest.startTime + (currRequest.dataSize / RESERVED_BANDWIDTH + propgationJitter + currRequest.delay));
        if(NetDevCapacity.get(1).containsKey(scheduledCycle)){
            if(NetDevCapacity.get(1).get(scheduledCycle)<LIMIT){
                NetDevCapacity.get(1).put(scheduledCycle, NetDevCapacity.get(1).get(scheduledCycle)+1);
                return scheduledCycle*CYCLE;
            }else{
                System.out.println("NetDevCapacity.get(1).get(scheduledCycle)>LIMIT");
                return -1;
            }
        }
        else {
            NetDevCapacity.get(1).put(scheduledCycle,1);
            return scheduledCycle*CYCLE;
        }
    }
    // TODO 优化N方的遍历方法
    public static void DeterminePBFTRequest(Queue<Request> RequestQueue) {
        int NODE = distanceGraph[0].length;
        int[][]  Dij2 = new int[NODE][NODE];
        int[][]  Dij3 = new int[NODE][NODE];
        int[][] submitSeq =  new int[NODE][2];
        boolean[][] roundActive = new boolean[NODE][2];
        int[] ToTransmitCount = new int[NODE];
        Request currRequest = null;
        // **生成三阶段缓存矩阵
        final int L = 0;//Leader
        int[][] startDij1 = new int[NODE][NODE];
        int[][] finishedDij1 = new int[NODE][NODE];
        int[][] completeDij1 = new int[NODE][NODE];
        for(int i = 0; i < NODE; i++) {
            for(int j = 0; j < NODE; j++) {
                finishedDij1[i][j] = MaxDelay;
                startDij1[i][j]  = MaxDelay;
                completeDij1[i][j] = MaxDelay;
            }
        }
        for(int j = 0; j < NODE; j++) {
            finishedDij1[L][j] = distanceGraph[L][j];
            startDij1[L][j]  = 0;
            currRequest = new Request(dataSizePP,startTime + startDij1[L][j], startTime + finishedDij1[L][j], distanceGraph[L][j]);
            // completeDij1[L][j] = checkOneAndScheduled(currRequest);
            currRequest = null;
        }

        finishedDij1[L][L] = MaxDelay;
        startDij1[L][L]  = MaxDelay;
        completeDij1[L][L] = MaxDelay;


        int[][] startDij2 = new int[NODE][NODE];
        int[][] finishedDij2 = new int[NODE][NODE];

        for(int i = 0; i < NODE; i++) {
            for(int j = 0; j < NODE; j++) {
                if(i==L){
                    finishedDij2[i][j] = MaxDelay;
                    startDij2[i][j] = MaxDelay;
                }else{
                    if (i==j){
                        startDij2[i][j] = MaxDelay;
                        finishedDij2[i][j] = MaxDelay;
                    }else{
                        startDij2[i][j] = transmsionDelayPP + finishedDij1[L][i];
                        finishedDij2[i][j] = startDij2[i][j] + distanceGraph[i][j];
                    }
                }
            }
        }


        int[][] startDij3 = new int[NODE][NODE];
        int[][] finishedDij3 = new int[NODE][NODE];
        for(int i = 0; i < NODE; i++) {
            int value23 = find23(finishedDij2,i);
            for(int j = 0; j < NODE; j++) {
                if (i==j){
                    finishedDij3[i][j] = MaxDelay;
                    startDij3[i][j] = MaxDelay;
                }else{
                    startDij3[i][j] =  transmsionDelayP + value23;
                    finishedDij3[i][j] = startDij3[i][j] + distanceGraph[i][j]  + transmsionDelayC;
                }
            }
        }

        Dij2 = finishedDij2;
        Dij3 = finishedDij3;



        // **找出调度包，依次生成待调度Request队列
        while (true){
            int[] result = findMin(startDij1, startDij2, startDij3);
            int selI = result[0];
            int selJ = result[1];
            int Round = result[2];
            if (selI==0&&selJ==0&&Round==0) {
                break;
            }
            // 能最早发送时间和必须完成的时间
            System.out.printf("选中包是 %d,%d 位于第%d轮\n", selI, selJ, Round);
            switch (Round) {//endTime可以保证
                case 1:
                    RequestQueue.add(new Request(dataSizePP,startTime + startDij1[selI][selJ], startTime + finishedDij1[selI][selJ], distanceGraph[selI][selJ]));
                    startDij1[selI][selJ]=MaxDelay;
                    break;
                case 2:
                    RequestQueue.add(new Request(dataSizeP,startTime + startDij2[selI][selJ], startTime + finishedDij2[selI][selJ], distanceGraph[selI][selJ]));
                    startDij2[selI][selJ]=MaxDelay;
                    break;
                case 3:
                    RequestQueue.add(new Request(dataSizeC,startTime + startDij3[selI][selJ] + processInterval, startTime + finishedDij3[selI][selJ], distanceGraph[selI][selJ]));
                    startDij3[selI][selJ]=MaxDelay;
                    break;
            }
        }

        System.out.println(distanceGraph);
        System.out.println("ToTransmitCount" + ToTransmitCount);
    }
//    // TODO 优化N方的遍历方法
//    public static void DeterminePBFTRequest(Queue<Request> RequestQueue) {
//        int[] ToTransmitCount = new int[NODE];
//        //for index, value := range distanceGraph {
//        //	fmt.Println(index, value)
//        //}
//
//        // **生成三阶段缓存矩阵
//        final int L = 0;//Leader
//        int[][] startDij1 = new int[NODE][NODE];
//        int[][] finishedDij1 = new int[NODE][NODE];
//        int[][] completeDij1 = new int[NODE][NODE];
//
//        for(int i = 0; i < NODE; i++) {
//            for(int j = 0; j < NODE; j++) {
//                finishedDij1[i][j] = MaxDelay;
//                startDij1[i][j]  = MaxDelay;
//                completeDij1[i][j] = MaxDelay;
//            }
//        }
//        for(int j = 0; j < NODE; j++) {
//            finishedDij1[L][j] = distanceGraph[L][j];
//            startDij1[L][j]  = 0;
//            completeDij1[L][j] = finishedDij1[L][j];
//        }
//
//        finishedDij1[L][L] = MaxDelay;
//        startDij1[L][L]  = MaxDelay;
//        completeDij1[L][L] = MaxDelay;
//
//
//        int[][] startDij2 = new int[NODE][NODE];
//        int[][] finishedDij2 = new int[NODE][NODE];
//
//        for(int i = 0; i < NODE; i++) {
//            for(int j = 0; j < NODE; j++) {
//                if(i==L){
//                    finishedDij2[i][j] = MaxDelay;
//                    startDij2[i][j] = MaxDelay;
//                }else{
//                    if (i==j){
//                        startDij2[i][j] = MaxDelay;
//                        finishedDij2[i][j] = MaxDelay;
//                    }else{
//                        startDij2[i][j] = transmsionDelayPP + finishedDij1[L][i];
//                        finishedDij2[i][j] = startDij2[i][j] + distanceGraph[i][j];
//                    }
//                }
//            }
//        }
//
//
//        int[][] startDij3 = new int[NODE][NODE];
//        int[][] finishedDij3 = new int[NODE][NODE];
//        for(int i = 0; i < NODE; i++) {
//            int value23 = find23(finishedDij2,i);
//            for(int j = 0; j < NODE; j++) {
//                if (i==j){
//                    finishedDij3[i][j] = MaxDelay;
//                    startDij3[i][j] = MaxDelay;
//                }else{
//                    startDij3[i][j] =  transmsionDelayP + value23;
//                    finishedDij3[i][j] = startDij3[i][j] + distanceGraph[i][j]  + transmsionDelayC;
//                }
//            }
//        }
//
//        Dij2 = finishedDij2;
//        Dij3 = finishedDij3;
//
//
//
//        // **找出调度包，依次生成待调度Request队列
//        while (true){
//            int[] result = findMin(startDij1, startDij2, startDij3);
//            int selI = result[0];
//            int selJ = result[1];
//            int Round = result[2];
//            if (selI==0&&selJ==0&&Round==0) {
//                break;
//            }
//            // 能最早发送时间和必须完成的时间
//            System.out.printf("选中包是 %d,%d 位于第%d轮\n", selI, selJ, Round);
//            switch (Round) {//endTime可以保证
//                case 1:
//                    RequestQueue.add(new Request(dataSizePP,startTime + startDij1[selI][selJ], startTime + finishedDij1[selI][selJ], distanceGraph[selI][selJ]));
//                    startDij1[selI][selJ]=MaxDelay;
//                    break;
//                case 2:
//                    RequestQueue.add(new Request(dataSizeP,startTime + startDij2[selI][selJ], startTime + finishedDij2[selI][selJ], distanceGraph[selI][selJ]));
//                    startDij2[selI][selJ]=MaxDelay;
//                    break;
//                case 3:
//                    RequestQueue.add(new Request(dataSizeC,startTime + startDij3[selI][selJ] + processInterval, startTime + finishedDij3[selI][selJ], distanceGraph[selI][selJ]));
//                    startDij3[selI][selJ]=MaxDelay;
//                    break;
//            }
//        }
//
//        System.out.println(distanceGraph);
//        System.out.println("ToTransmitCount" + ToTransmitCount);
//    }
    public static int[] findMinPhaseOne(int[][] Dij1){
        int[] result = {0,0,0};

        int selI = 0;
        int selJ = 0;
        int Round = 0;
        int MinDelay = MaxDelay;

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

        result[0]=selI;
        result[1]=selJ;
        result[2]=Round;

        return result;

    }
    public static int[] findMin(int[][] Dij1, int[][] Dij2, int[][] Dij3){
        int[] result = {0,0,0};

        int selI = 0;
        int selJ = 0;
        int Round = 0;
        int MinDelay = MaxDelay;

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
        int[][] tempDij = transpose(distanceGraph);
        int[] sortNumbers = tempDij[selJ];

        Arrays.sort(sortNumbers);
        //fmt.Println(sortNumbers)

        return sortNumbers[(int) Math.floor((double)NODE/3*2)]; //Indeed (NODE/3*2)+1

    }
    // creating a function to find transpose
    public static int[][] transpose(int[][] originalArray){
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