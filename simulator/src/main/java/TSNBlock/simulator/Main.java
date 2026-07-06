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
// 30节点稳定版本1.6·0 TODO只有局域网用Qch域
package TSNBlock.simulator;
import TSNBlock.math.RealTimeCwndChart;
import TSNBlock.math.RealTimeLossLineChart;
import com.yourcompany.rl.RLEnvironmentServer;
import TSNBlock.math.ExponentialProbablility;
import TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue;
import TSNBlock.node.node.*;
import TSNBlock.node.structure.Block;
import TSNBlock.node.structure.PoW_GHOSTBlock;
import TSNBlock.node.task.AbstractMintingTask;
import TSNBlock.network.protocol.MPLS.NetDevPair;
import TSNBlock.network.protocol.MPLS.LSP;
import TSNBlock.node.structure.QueueTime;
import javax.swing.*;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.*;
import static TSNBlock.network.protocol.MPLS.*;
import static TSNBlock.node.node.DNNetDev.ConsumeTime;
import static TSNBlock.node.node.ElectEnd.*;
import static TSNBlock.node.node.End.messageScheduled;
import static TSNBlock.node.node.Node.NODE_MAP;
import static TSNBlock.node.routing.AbstractRoutingTable.*;
import static TSNBlock.node.task.Scheduled_End_RTT_ReTrans_Detect.*;
import static TSNBlock.settings.NetworkConfiguration.*;
import static TSNBlock.settings.SimulationConfiguration.*;
import static TSNBlock.settings.BlockConfiguration.genesisSizeConf;
import static TSNBlock.simulator.Network.*;
import static TSNBlock.simulator.Simulator.*;
import static TSNBlock.simulator.Timer.*;
import org.openjdk.jol.info.GraphLayout;
import org.reflections.Reflections;
import org.reflections.scanners.Scanners;



/**
 * The type Main represents the entry point.
 */
public class Main {
    /**
     * The constant to be used as the simulation seed.
     */
    public static Random random = new Random();
    public static Map<Integer,Map<Integer, Map<Integer, Map<Integer, QueueTime>>>> MESSAGEQUEUETIME = new HashMap<>();// 仿真的排队时间

    /**
     * The initial simulation time.
     */
    public static long simulationTime = 0;

    // 中断次数
    public static long RSTTimes = 0;//RSTTimes = BusyTimes + SpareLinkTimes
    // 无响应应答次数 for PoW
    public static long BusyTimes = 0;
    // 多余连接
    public static long SpareLinkTimes = 0;
    // 正在回传的中断
    public static long DelaySuccessRelayDenyTimes = 0;
    public static Map<Integer,Map<Integer,Set<Integer>>> DebugSetMap = new HashMap<>();//用于MTU Debug 接收到的总数
    /**
     * Whether you use GHOST protocol
     */
    public static final boolean GHOST_USE_MODE = ALGO=="TSNBlock.node.consensus.ProofOfWorkEth"?true:false;
    /**
     * GENESIS SIZE
     */
    public static final long GENESIS_SIZE = genesisSizeConf.get(ALGO);
    /**
     * The initial simulation time.
     */
    public static long simulationStamp = 0;

    /**
     * The initial simulation time.
     */
    public static final long TotalSimulationEpoch = 2;
    /**
     * The initial simulation time.
     */
    public static long SimulationEpoch = 1;
    /**
     * Path to config file.
     */
    public static URI CONF_FILE_URI;
    /**
     * Output path.
     */
    public static URI OUT_FILE_URI;
    //https://www.yiibai.com/java/lang/classloader_getsystemresource.html
    static {
        try {
            OUT_FILE_URI = new URI("file:"+Thread.currentThread().getContextClassLoader().getResource("").getPath()+"/output");// 只需要改好这个路径，就能得到设定的输出
        } catch (URISyntaxException e) {
            e.printStackTrace();
        }
    }

    /**
     * The output writer.
     */
    public static PrintWriter OUT_JSON_FILE;
    public static PrintWriter DEBUGGER_TEXT_FILE;

    /**
     * The constant STATIC_JSON_FILE.
     */
    public static PrintWriter STATIC_JSON_FILE;

    /**
     * The constant AGENT_TEXT_FILE for RL agent output.
     */
    public static PrintWriter AGENT_TEXT_FILE;

    /**
     * The constant CUSTOM_TEXT_FILE.
     */
    public static PrintWriter CUSTOM_TEXT_FILE;

    /**
     * The constant PROPAGATION_TEXT_FILE.
     */
    public static PrintWriter PROPAGATION_TEXT_FILE;

    /**
    * The constant REWARD_TEXT_FILE.
    */
    public static PrintWriter REWARD_TEXT_FILE;
    /**
     * The constant BLOCK_TEXT_FILE.
     */
    public static PrintWriter BLOCK_TEXT_FILE;
    /**
     * The constant ROUTING_TEXT_FILE.路由邻接表
     */
    public static PrintWriter ROUTING_TEXT_FILE;
    /**
     * 节点的共识时间分布
     */
    public static PrintWriter NODE_CONSENSUS_TEXT_FILE;
    /**
     * 共识时间分布
     */
    public static PrintWriter BLOCK_CONSENSUS_TEXT_FILE;
    /**
     * 重传信息
     */
    public static PrintWriter RETRANSMISSION_TEXT_FILE;
    /**
     * 调度信息
     */
    public static PrintWriter CONSENSUS_PRE_TEXT_FILE = null;
	public static final long STARTTIME = System.currentTimeMillis();


    // Initial block height, we stop at END_BLOCK_HEIGHT
    public static int currentBlockHeight = 1;
    public static boolean IsMaxChain = false;
    public static final ExponentialProbablility ExponentialGenerator = new ExponentialProbablility();
    /**
     * How much is The unclePayment.
     *
     */
    public static float unclePaymentMult(int generationGap) {
      if(8>generationGap&&generationGap>0)
        return (float) ((float)(8.0-generationGap)/8.0);// 7 No Pay
      else
        return 0;
    }

    public static void OutFileInitial(boolean BitcoinMode){
        /*
          OUT FILE Initialization
         */
        try {
            ROUTING_TEXT_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ROUTING%d.txt",SimulationEpoch))))));
            DEBUGGER_TEXT_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./DEBUGGER%d.txt",SimulationEpoch))))));
             /*
              BitcoinMode
             */
            if(BitcoinMode){
                REWARD_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./reward%d.txt",SimulationEpoch))))));
                CUSTOM_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./custom%d.txt",SimulationEpoch))))));
                PROPAGATION_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./propagation%d.txt",SimulationEpoch))))));
                BLOCK_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./block%d.txt",SimulationEpoch))))));
            }
            /*
              PBFTMode
             */
            else{
                NODE_CONSENSUS_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./NodeConsensus%d.txt",SimulationEpoch))))));
                BLOCK_CONSENSUS_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./BlockConsensus%d.txt",SimulationEpoch))))));
                RETRANSMISSION_TEXT_FILE = new PrintWriter(
                        new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./Retransmission%d.txt",SimulationEpoch))))));
                if(MESSAGESCHEDULEDMODE){
                    CONSENSUS_PRE_TEXT_FILE = new PrintWriter(
                            new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ConsensusPRE%d.txt",SimulationEpoch))))));
                }
            }
            OUT_JSON_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./output%d.json",SimulationEpoch))))));
            STATIC_JSON_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./static%d.json",SimulationEpoch))))));
            AGENT_TEXT_FILE = new PrintWriter(
                    new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./Agent%d.txt",SimulationEpoch))))));
        } catch (IOException e) {
            e.printStackTrace();
        }
        printNetProtocolSetting();
		ROUTING_TEXT_FILE_FLAG = true;
		DEBUGGER_TEXT_FILE_FLAG = true;
		NODE_CONSENSUS_TEXT_FILE_FLAG = true;
		BLOCK_CONSENSUS_TEXT_FILE_FLAG = true;
		RETRANSMISSION_TEXT_FILE_FLAG = true;
		CONSENSUS_PRE_TEXT_FILE_FLAG = true;
		OUT_JSON_FILE_FLAG = true;
		STATIC_JSON_FILE_FLAG = true;
		AGENT_TEXT_FILE_FLAG = true;
    }

	public static void OutFileInitialOne(){
		try {
			ROUTING_TEXT_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ROUTING%d.txt",SimulationEpoch))))));
			DEBUGGER_TEXT_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./DEBUGGER%d.txt",SimulationEpoch))))));
			BLOCK_CONSENSUS_TEXT_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./BlockConsensus%d.txt",SimulationEpoch))))));
			CONSENSUS_PRE_TEXT_FILE = new PrintWriter(
						new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./ConsensusPRE%d.txt",SimulationEpoch))))));
			STATIC_JSON_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./static%d.json",SimulationEpoch))))));
		} catch (IOException e) {
			e.printStackTrace();
		}
		printNetProtocolSetting();
		ROUTING_TEXT_FILE_FLAG = true;
		DEBUGGER_TEXT_FILE_FLAG = true;
		NODE_CONSENSUS_TEXT_FILE_FLAG = false;
		BLOCK_CONSENSUS_TEXT_FILE_FLAG = true;
		RETRANSMISSION_TEXT_FILE_FLAG = false;
		CONSENSUS_PRE_TEXT_FILE_FLAG = true;
		OUT_JSON_FILE_FLAG = false;
		STATIC_JSON_FILE_FLAG = true;
		AGENT_TEXT_FILE_FLAG = false;
	}
	public static void OutFileInitialTwo(){
		OutFileInitialOne();
	}
	public static void OutFileInitialThree(){
		OutFileInitialOne();
		try {
			RETRANSMISSION_TEXT_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve("./Retransmission.csv")))));
		} catch (IOException e) {
			throw new RuntimeException(e);
		}

	}
	/**
	 * The constant ROUTING_TEXT_FILE.路由邻接表
	 */
	public static PrintWriter SIMULATED_ANNEALING_FILE;
	public static void OutFileInitialFour(){
		OutFileInitialOne();
		try {
			SIMULATED_ANNEALING_FILE = new PrintWriter(
					new BufferedWriter(new FileWriter(new File(OUT_FILE_URI.resolve("./SIMULATED_ANNEALING.csv")))));
		} catch (IOException e) {
			e.printStackTrace();
		}
	}



    /**
     * The entry point.
     */
    public static void main(String[] args) throws IOException, InterruptedException {
        ExperimentZero();
		// ExperimentOne(50);
		// ExperimentTwo(50);
		// PackageMemoryScanner.scanPackageMemory("TSNBlock");
		// ExperimentThree(50);
		// ExperimentFour(30);

	}
	// 时间太久
	public class PackageMemoryScanner {

		/**
		 * 自动扫描指定包名下所有类的静态内存
		 */
		public static void scanPackageMemory(String packageName) {
			// 1. 使用 Reflections 扫描包下所有的类
			Reflections reflections = new Reflections(packageName, Scanners.SubTypes.filterResultsBy(s -> true));
			Set<Class<?>> classes = reflections.getSubTypesOf(Object.class);

			// 加上包内的接口、枚举等可能存在的类
			// 注意：Reflections 有时需要根据实际情况调整扫描器

			List<MemoryInfo> report = new ArrayList<>();
			long totalSize = 0;

			System.out.println("正在扫描包: " + packageName + " (共发现 " + classes.size() + " 个类)...");

			for (Class<?> clazz : classes) {
				try {
					Field[] fields = clazz.getDeclaredFields();
					for (Field field : fields) {
						if (Modifier.isStatic(field.getModifiers())) {
							field.setAccessible(true);
							Object value = field.get(null);

							if (value != null && !isPrimitiveOrWrapper(value)) {
								long size = GraphLayout.parseInstance(value).totalSize();
								if (size > 0) {
									report.add(new MemoryInfo(clazz.getSimpleName() + "." + field.getName(), size, value.getClass().getSimpleName()));
									totalSize += size;
								}
							}
						}
					}
				} catch (Throwable e) {
					// 忽略无法访问或加载失败的类
				}
			}

			// 排序并打印
			report.sort(Comparator.comparingLong(MemoryInfo::getSize).reversed());

			System.out.println("\n========== 包 [" + packageName + "] 内存深度扫描报告 ==========");
			for (MemoryInfo info : report) {
				// 只打印占用超过 1KB 的，防止刷屏
				if (info.size > 1024) {
					System.out.printf("变量: %-40s | 类型: %-15s | 占用: %,d bytes%n",
							info.name, info.type, info.size);
				}
			}
			System.out.println("-------------------------------------------------------");
			System.out.printf("该包下所有静态变量总计占用: %,d bytes (约 %.2f MB)%n",
					totalSize, totalSize / (1024.0 * 1024.0));
			System.out.println("=======================================================\n");
		}

		private static boolean isPrimitiveOrWrapper(Object obj) {
			return obj instanceof Number || obj instanceof Boolean || obj instanceof Character || obj instanceof String;
		}

		private static class MemoryInfo {
			String name; long size; String type;
			MemoryInfo(String name, long size, String type) { this.name = name; this.size = size; this.type = type; }
			public long getSize() { return size; }
		}
	}


    public static void PropagationMain() {
            switch (ALGO){
                case "TSNBlock.node.consensus.ProofOfWork":((MiningEnd) getSimulatedEnds().get(0)).genesisBlock();break;
                case "TSNBlock.node.consensus.ProofOfWorkEth":((MiningEnd) getSimulatedEnds().get(0)).genesisBlock();break;
                case "TSNBlock.node.consensus.PBFT":
                case "TSNBlock.node.consensus.HotStuff":
                    ((ElectEnd) getSimulatedEnds().get(0)).genesisBlock();
                    break;
            }
            // Iterate over tasks and handler
            try {
                while (getTask() != null) {
                    if (getTask() instanceof AbstractMintingTask) {
                        AbstractMintingTask task = (AbstractMintingTask) getTask();
                        if (task.getParent().getHeight() == currentBlockHeight) {
                            currentBlockHeight++;
                        }
                        if (currentBlockHeight % 3000 == 0) {
                            DEBUGGER_TEXT_FILE.println("currentBlockHeight:" + currentBlockHeight);
                        }
                        if (currentBlockHeight > END_BLOCK_HEIGHT) {
                            break;
                        }
                        // |Log| every 100 OnChainBlock and at the second block
                        // TODO use constants here

                        IsMaxChain = ((task.getParent().getHeight() + 1) == currentBlockHeight);
                        if (HEIGHTEVERYNODE) {
							System.out.println(IsMaxChain + "\tNowHeight:" + (task.getParent().getHeight() + 1) + "\tcurrentBlockHeight:" + currentBlockHeight + "\tParentBlock:" + task.getParent().getId());
                        }
                    }
                    // Execute task
                    runTask();
                }
            } catch (OutOfMemoryError e) {// 内存不足
                DEBUGGER_TEXT_FILE.println("OutOfMemoryError...");
                e.printStackTrace();
            }
        };





    /**
     * Construct network with the provided number of nodes.
     * 建立交换网络
     * @param numNodes the num nodes
     */
    private static ElectEnd createElectEnd(int nodeID, int numConnection, int regionID, boolean candidateFlag) {
        // BFT 类算法统一从这里实例化终端节点，避免构网逻辑散落 PBFT/HotStuff 分支。
        if (ALGO.equals("TSNBlock.node.consensus.PBFT")) {
            return new PBFTEnd(nodeID, numConnection, regionID, TABLE, ALGO, candidateFlag);
        }
        if (ALGO.equals("TSNBlock.node.consensus.HotStuff")) {
            // 第一版 HotStuff 不复用 PBFT 的 phase 调度表，启动时直接 fail-fast。
            if (MESSAGESCHEDULEDMODE) {
                throw new IllegalStateException("HotStuff first version does not support MESSAGESCHEDULEDMODE");
            }
            return new HotStuffEnd(nodeID, numConnection, regionID, TABLE, ALGO, candidateFlag);
        }
        throw new IllegalStateException("Unsupported elect-node consensus algorithm: " + ALGO);
    }

    public static void constructConsensusNetworkWithAllNodes(int numNodes) {

        // Random distribution of nodes per region
        List<Integer> regionSizeList = generateRegions(REGIONSIZE_DISTRIBUTION, numNodes, true);
        // regionSizeList.clear();
        // regionSizeList.add(10);
        // regionSizeList.add(4);
        // regionSizeList.add(3);
        // regionSizeList.add(3);
        //#随机连接
        int regionID = 1;
        NetDev newNetDev = null;
        try {
            newNetDev = (NetDev) Class.forName(DNNETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                            numNodes + regionID, regionID , DNNETDEVTABLE, regionSizeList.get(0));
            print_rout_add(newNetDev, regionID);
        } catch (Exception e) {
            e.printStackTrace();
        }
        addHop(newNetDev);
        // TODO改成遍历regionSizeList
        for (int id = 1; id <= numNodes; id++) {
            // Each node
            boolean CandidateFlag = false;// 是否为候选节点
            if(id<=NUM_OF_CANDIDATE) { // 设置数的候选节点
                CandidateFlag = true;
            }
            // createElectEnd 根据 ALGO 返回 PBFTEnd 或 HotStuffEnd，上层只依赖 ElectEnd 抽象。
            ElectEnd end = createElectEnd(id, numNodes-1 , regionID, CandidateFlag);
            regionSizeList.set(0, regionSizeList.get(0)-1);

            // Add the node to the list of simulated nodes
            addEnd(end);
            if(newNetDev.getRegionID()==1){// 候选节点LAN
                newNetDev.buildLink(end, 0, EndMTUTransmissionDelay);
            }else{
                if(newNetDev.getNumConnection()==1){// 园区外网
                    newNetDev.buildLink(end, (int) (TERMINAL_DELAYBASELEVEL + generateLinkDelay(LINKDELAY_DISTRIBUTION) * TIMECONSTANT * DELAYCOEFFICIENT), EndMTUTransmissionDelay);
                }else {// 园区内网
                    newNetDev.buildLink(end, 1, EndMTUTransmissionDelay);
                }
            }
            newNetDev.buildLink( end, (int) (TERMINAL_DELAYBASELEVEL + generateLinkDelay(LINKDELAY_DISTRIBUTION) * TIMECONSTANT * DELAYCOEFFICIENT), EndMTUTransmissionDelay);
            print_rout_add(end, regionID);
            if(regionSizeList.get(0)<=0){// 下一个区域Region
                regionSizeList.remove(0);
                if(!regionSizeList.isEmpty()){
                    regionID++;
                    try {
                        newNetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                                int.class, int.class, String.class, int.class).newInstance(
                                numNodes + regionID, regionID , BENETDEVTABLE, regionSizeList.get(0));
                        print_rout_add(newNetDev, regionID);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                    // for (NetDev netDev : getSimulatedHops()) {
                    //     newNetDev.buildConnection(netDev, (int) (generateLinkDelay(NETDEV_LINKDELAY_DISTRIBUTION) * TIMECONSTANT * DELAYCOEFFICIENT * NETDELAYCOEFFICIENT));
                    // }
                    addHop(newNetDev);
                }
                else {// 完成节点生成
                    DEBUGGER_TEXT_FILE.println("NodeID:"+id+" RegionID:"+regionID+" RegionSize:"+getSimulatedHops().size()+" NodeNum:"+getSimulatedNodes().size());
                }
            }
        }

        if(Network_Topology == "MPLS"){
            MPLS_Net_init(numNodes, regionID);
        }else if (Network_Topology == "Dense"){
            Dense_Net_init();
        }
        ROUTING_TEXT_FILE.println("{");
        ROUTING_TEXT_FILE.print("\"kind\":\"END\"");
        ROUTING_TEXT_FILE.println("}]");
        ROUTING_TEXT_FILE.println("}");
        // addlink时赋值MacMap
        initRoutingTable();
        // initial peers
        for (End AEnd : getSimulatedEnds()) {
            for (End BEnd : getSimulatedEnds()) {
                AEnd.buildContact(BEnd);
            }
        }

        ROUTING_TEXT_FILE.flush();
        // 初始化排队时间Map
        messageScheduled_reset(messageScheduled);

    }

    public static void constructPBFTNetworkWithAllNodes(int numNodes) {
        constructConsensusNetworkWithAllNodes(numNodes);
    }


    /**
     * 重置仿真器，但不重置网络
     *
     */
    public static void HotResetSimulator(){
		// MESSAGEQUEUETIME_reset();
        for (Node node : NODE_MAP.values()) {
            if(Objects.equals(node.identify(), "End")){
                ((End)node).reset();
            }else if(Objects.equals(node.identify(), "NetDev")){
                ((NetDev)node).reset();
            }
            else {
                System.out.println("Error");
            }
        }
		SendedMessages.clear();
        resetTask();
        NodeConsensus.clear();
        BlockConsensus.clear();
        OverTimeTimes = 0;
        DNNetDev.MAXCQFQueueLength = 0;
        DNNetDev.MAXOutputQueueTime = 0;
        BENetDev.MAXInputQueueDelay = 0;
        resetSimulatedSendMesTimes();// 发送计数器
        resetSimulatedResendMesTimes();// 发送计数器
		messageScheduled_reset(messageScheduled);
		SendTimes = 0;//发送次数
		ReTransTimes = 0;//发送次数
		// System.gc();// 该行耗时过长
		MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
		MemoryUsage heapMemoryUsage;
		heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
		System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
		System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
		Runtime.getRuntime().gc();
		System.gc();
		heapMemoryUsage = memoryMXBean.getHeapMemoryUsage();
		System.out.println("  Used: " + heapMemoryUsage.getUsed() / 1024 / 1024 + " MB");
		System.out.println("  Committed: " + heapMemoryUsage.getCommitted() / 1024 / 1024 + " MB");
		int USED_MEMORY_MB = Math.toIntExact(heapMemoryUsage.getUsed() / 1024 / 1024);
		if(USED_MEMORY_MB>40000){
			Main.PackageMemoryScanner.scanPackageMemory("TSNBlock");
		}
    }
    /**
     * 重置仿真器环境并重置网络
     *
     */
    public static void ResetSimulator(){
		HotResetSimulator();
        clearNode();
        NetDevPairMap.clear();
		// System.gc();// 该行耗时过长
		// PackageMemoryScanner.scanPackageMemory("TSNBlock");

    }
    //* 分函数 *//
	/**
	 * 老实验，测试用的
	 *
	 */
	public static void ExperimentZero() throws InterruptedException {
		// Initial DebugSetMap
		DebugSetMap.put(1,new HashMap<Integer,Set<Integer>>());
		DebugSetMap.put(2,new HashMap<Integer,Set<Integer>>());
		DebugSetMap.put(3,new HashMap<Integer,Set<Integer>>());
		DebugSetMap.put(4,new HashMap<Integer,Set<Integer>>());
		DebugSetMap.put(5,new HashMap<Integer,Set<Integer>>());
		for(int i=1;i<=5;i++){
			for(int j=1;j<=NUM_OF_NODES;j++){
				DebugSetMap.get(i).put(j, new HashSet<>());
			}
		}

		int port = 50051; // 定义服务器监听端口
		RLEnvironmentServer server = null;
		OutFileInitial(BitcoinMode);// 是否采用非确定性共识，仿真生成的文件不一样
		boolean OnceFlag = true;// 一次性标签
		while(OnceFlag && NUM_OF_NODES<=100){// 从最小个节点数模拟到最大个节点数
			OnceFlag = false;// 只有一轮
			SimulationEpoch = 1;
			while(SimulationEpoch <= TotalSimulationEpoch){
				long start = System.currentTimeMillis();
				System.out.println("NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch + "  start,start timestamp:"+start);
				DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start,start timestamp:"+start);
				ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
				ROUTING_TEXT_FILE.println("{");
				ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");
				if(MESSAGESCHEDULEDMODE){
					CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
				}
				constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
				// Setup network
				// MESSAGEQUEUETIME_reset();// 初始化仿真排队时间Map
				// SERVER
				// server = new RLEnvironmentServer(port);
				// server.start();
				// sleep(3000);
				// File agentOutputFile = new File(OUT_FILE_URI.resolve(String.format("./Agent%d.txt", SimulationEpoch)).getPath());
				// ProcessBuilder trainProcessBuilder = new ProcessBuilder("python-rl-agent/venv/Scripts/python", "python-rl-agent/train_agent.py");
				// trainProcessBuilder.redirectOutput(agentOutputFile);
				// trainProcessBuilder.redirectError(agentOutputFile);
				// Process trainProcess = trainProcessBuilder.start();
				// server.blockUntilShutdown();
				// 完成训练会退出服务器
				long scheduleStart = System.currentTimeMillis();
				long End = System.currentTimeMillis();
				System.out.println("NodeNumber: " + NUM_OF_NODES + "The " + SimulationEpoch + " Epoch schedule finished,End timestamp:"+ End + " cost:" + (End-scheduleStart));
				// initNodeMap();
				//************************************//
				//-       PropagationMain主函数       -//
				//************************************//
				// 运行模拟退火算法
				if(QSIMULATEDANNEALINGMODE){
					RealTimeLossLineChart AnnealExample = new RealTimeLossLineChart();
					AnnealExample.setSize(800, 600);
					AnnealExample.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
					AnnealExample.setVisible(true);
					RealTimeCwndChart CWNDExample = new RealTimeCwndChart();
					CWNDExample.setSize(800, 600);
					CWNDExample.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
					CWNDExample.setVisible(true);
					AnnealExample.Annealing();
				}
				else{
					RealTimeCwndChart CWNDExample = new RealTimeCwndChart();
					CWNDExample.setSize(800, 600);
					CWNDExample.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
					CWNDExample.setVisible(true);
					if(MESSAGESCHEDULEDMODE){
						scheduleProcess(false);
					}
					PropagationMain();
				}


				//-       PoW统计值        汇总        -//
				if(BitcoinMode) {
					BitcoinLog(start, getCurrentTime());
				}
				//-       PBFT统计值        汇总       -//
				else if(PBFTMode){
					PBFTLog();
				}
				//For multiEpoch
				ResetSimulator();
				End = System.currentTimeMillis();
				System.out.println("NodeNumber: " + NUM_OF_NODES + "The " + SimulationEpoch + " Epoch finished,End timestamp:"+ End + " cost:" + (End-start));
				DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + " Epoch finished,End timestamp:"+ End + " cost:" + (End-start));
				SimulationEpoch ++;
			}
			NUM_OF_NODES ++;
			break;
		}
		DEBUGGER_TEXT_FILE.println("SimulationFinished");
		OUT_JSON_FILE.print("]");
		OUT_JSON_FILE.flush();
		NODE_CONSENSUS_TEXT_FILE.close();
		BLOCK_CONSENSUS_TEXT_FILE.close();
		RETRANSMISSION_TEXT_FILE.close();
		DEBUGGER_TEXT_FILE.close();
		ROUTING_TEXT_FILE.close();
		AGENT_TEXT_FILE.close();
		if(MESSAGESCHEDULEDMODE){
			CONSENSUS_PRE_TEXT_FILE.close();
		}
		if (server != null) {
			server.stop();
		}
	}
	/**
	 * 实验一 30个节点下 四种模式在相同网络下 共识时间的分布与预测时间对比
	 * 1000高度
	 *
	 * @param numNodes the num nodes const=30
	 */
	public static void ExperimentOne(int numNodes){
		END_BLOCK_HEIGHT = 1000;
		NUM_OF_NODES = numNodes;
		OutFileInitialOne();
		DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("{");
		ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");

		//************************************//
		//-       PropagationMain主函数       -//
		//************************************//
		// 运行模拟退火算法
		MESSAGESCHEDULEDMODE = false;
		SH_IteraTimeAssignMode = false;
		RPP = false;
		constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
		PropagationMain();// 蒙特卡洛实验
		PBFTLog();// 打印实验信息

		MESSAGESCHEDULEDMODE = true;
		SH_IteraTimeAssignMode = true;
		RPP = false;
		HotResetSimulator();// 不刷新网络实验
		CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		scheduleProcess(false);
		PropagationMain();// 蒙特卡洛实验
		PBFTLog();// 打印实验信息

		MESSAGESCHEDULEDMODE = true;
		SH_IteraTimeAssignMode = false;
		RPP = true;
		HotResetSimulator();// 不刷新网络实验
		CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		scheduleProcess(false);
		PropagationMain();// 蒙特卡洛实验
		PBFTLog();// 打印实验信息

		MESSAGESCHEDULEDMODE = true;
		SH_IteraTimeAssignMode = true;
		RPP = true;
		HotResetSimulator();// 不刷新网络实验
		CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		scheduleProcess(false);
		PropagationMain();// 蒙特卡洛实验
		PBFTLog();// 打印实验信息

		DEBUGGER_TEXT_FILE.println("SimulationFinished");
	}
	/**
	 * 实验二 随节点增加 有单跳调度比无单跳调度的RRP模式更能保持预测有效性
	 * 100高度
	 *
	 * @param EpochNodes 从10到该目标节点数
	 */
	public static void ExperimentTwo(int EpochNodes){
		END_BLOCK_HEIGHT = 100;
		OutFileInitialTwo();
		DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("{");
		ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");

		//************************************//
		//-       PropagationMain主函数       -//
		//************************************//
		for(int numNodes = 10;numNodes<=EpochNodes;numNodes++){
			NUM_OF_NODES = numNodes;
			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = false;
			RPP = true;
			constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息

			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = true;
			RPP = true;
			HotResetSimulator();// 不刷新网络实验
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息

			ResetSimulator();// 刷新网络实验
		}
		DEBUGGER_TEXT_FILE.println("SimulationFinished");
	}
	public static double Mode1ReTrans = 0;
	public static double Mode2ReTrans = 0;
	public static double Mode3ReTrans = 0;
	public static double Mode4ReTrans = 0;
	/**
	 * 实验三 随节点增加 四种模式的重传率对比
	 * 100高度
	 *
	 * @param EpochNodes 从10到该目标节点数
	 */
	public static void ExperimentThree(int EpochNodes){
		END_BLOCK_HEIGHT = 100;
		OutFileInitialThree();
		DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("{");
		ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");

		//************************************//
		//-       PropagationMain主函数       -//
		//************************************//
		RETRANSMISSION_TEXT_FILE.println("numNodes,Mode1,Mode2,Mode3,Mode4");
		for(int numNodes = 10;numNodes<=EpochNodes;numNodes++){
			NUM_OF_NODES = numNodes;
			RTO_RTTFactor = 4;
			MESSAGESCHEDULEDMODE = false;
			SH_IteraTimeAssignMode = false;
			RPP = false;
			constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息
			Mode1ReTrans = RetransRate();

			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = true;
			RPP = false;
			HotResetSimulator();// 不刷新网络实验
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息
			Mode2ReTrans = RetransRate();

			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = false;
			RPP = true;
			HotResetSimulator();// 不刷新网络实验
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息
			Mode3ReTrans = RetransRate();

			RTO_RTTFactor = 6;
			MESSAGESCHEDULEDMODE = true;
			SH_IteraTimeAssignMode = true;
			RPP = true;
			HotResetSimulator();// 不刷新网络实验
			CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
			scheduleProcess(false);
			PropagationMain();// 蒙特卡洛实验
			PBFTLog();// 打印实验信息
			Mode4ReTrans = RetransRate();

			RETRANSMISSION_TEXT_FILE.printf("%d,%.6f,%.6f,%.6f,%.6f%n", NUM_OF_NODES, Mode1ReTrans, Mode2ReTrans, Mode3ReTrans, Mode4ReTrans);
			RETRANSMISSION_TEXT_FILE.flush();

			ResetSimulator();// 刷新网络实验
		}
		DEBUGGER_TEXT_FILE.println("SimulationFinished");
	}
	/**
	 * 实验四 30个节点下 贪婪启发式解比模拟退火算法的效果整体更优
	 * 1000次迭代
	 *
	 * @param numNodes the num nodes
	 */
	public static void ExperimentFour(int numNodes){
		END_BLOCK_HEIGHT = 10;
		NUM_OF_NODES = numNodes;
		OutFileInitialFour();
		DEBUGGER_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		ROUTING_TEXT_FILE.println("{");
		ROUTING_TEXT_FILE.println("\"NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch +"\":[");

		//************************************//
		//-       PropagationMain主函数       -//
		//************************************//
		// 运行模拟退火算法
		MESSAGESCHEDULEDMODE = true;
		SH_IteraTimeAssignMode = true;
		RPP = true;
		QSIMULATEDANNEALINGMODE = true;
		constructPBFTNetworkWithAllNodes(NUM_OF_NODES);
		CONSENSUS_PRE_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES  + "Epoch: " + SimulationEpoch + "  start");
		RealTimeLossLineChart AnnealExample = new RealTimeLossLineChart();
		AnnealExample.setSize(800, 600);
		AnnealExample.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		// AnnealExample.setVisible(true);
		AnnealExample.Annealing();

		DEBUGGER_TEXT_FILE.println("SimulationFinished");
	}
    /**
     * Construct network with the provided number of nodes. PoW版本
     *
     * @param numNodes the num nodes
     */
    public static void constructPoWNetworkWithAllNodes(int numNodes) {

        // Random distribution of nodes per region
        double[] regionDistribution = getRegionDistribution();
        List<Integer> regionList = makeRandomListFollowDistribution(regionDistribution, false);

        // Random distribution of node degrees
        double[] degreeDistribution = getDegreeDistribution();
        List<Integer> degreeList = makeRandomListFollowDistribution(degreeDistribution, true);

        // List of nodes using compact block relay.
        List<Boolean> useCBRNodes = makeRandomList(CBR_USAGE_RATE);

        // List of churn nodes.
        List<Boolean> churnNodes = makeRandomList(CHURN_NODE_RATE);

        // List of churn nodes.
        List<Boolean> insistNodes = makeRandomList(INSIST_NODE_RATE);

        for (int id = 1; id <= numNodes; id++) {
            // Each node gets assigned a region, its degree, mining power, routing table and
            // consensus algorithm
            MiningEnd miningEnd = new MiningEnd(
                    id, degreeList.get(id - 1) + 1, regionList.get(id - 1), genMiningPower(), TABLE,
                    ALGO, useCBRNodes.get(id - 1), churnNodes.get(id - 1),insistNodes.get(id - 1)
            );
            // Add the node to the list of simulated nodes
            addEnd(miningEnd);

            OUT_JSON_FILE.print("{");
            OUT_JSON_FILE.print("\"kind\":\"add-node\",");
            OUT_JSON_FILE.print("\"content\":{");
            OUT_JSON_FILE.print("\"timestamp\":0,");
            OUT_JSON_FILE.print("\"node-id\":" + id + ",");
            OUT_JSON_FILE.print("\"region-id\":" + regionList.get(id - 1));
            OUT_JSON_FILE.print("}");
            OUT_JSON_FILE.print("},");
            OUT_JSON_FILE.flush();

        }

        // SimplexLink newly generated nodes
        for (End end : getSimulatedEnds()) {
            end.joinConsensus();
        }

        // Designates a random node (nodes in list are randomized) to mint the genesis block
    }
    // 仿真的排队时间重置
    public static void MESSAGEQUEUETIME_reset() {
        MESSAGEQUEUETIME.clear();
        MESSAGEQUEUETIME_init();
    }
    /**
     * 调度过程 OUTPUT:初始化messageScheduled
     *
     */
    public static void scheduleProcess(boolean StableFlag){
		long startSchduTime = System.currentTimeMillis();
		if(StableFlag){// 是否使用文档版本的调度
			// SMR3SchedulingStable.ScheduleMain((int) PBFTBLOCKINTERVAL, true);// 带有调度算法的共识时间预测
		}
		else{
			SMR3SchedulingNoQueue.ScheduleMain((int) PBFTBLOCKINTERVAL, true);// 带有调度算法的共识时间预测
		}
		long endSchedulingTime = System.currentTimeMillis();
		System.out.println("Total SMR3Scheduling time taken: " + (endSchedulingTime - startSchduTime));
        // Designates a random node (nodes in list are randomized) to mint the genesis block
    }
    // 构建网络拓扑平替Dense Net连接，由MPLS分层结构建立网络
    public static void MPLS_Net_init(int numNodes, int regionID){
        try {
            // MPLS Initial
            NetDev MPLS_Core_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 1, 0 , BENETDEVTABLE, 0);
            // 候选主网
            NetDev MPLS_Candidate_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 2, 0 , BENETDEVTABLE, 0);
            // 园区内网
            NetDev MPLS_Internetwork_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 3, 0 , BENETDEVTABLE, 0);
            // 园区外网
            NetDev MPLS_InterNet_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 4, 0 , BENETDEVTABLE, 0);
            // 互联内网 非MPLS
            NetDev InternNet_NetDev = (NetDev) Class.forName(BENETDEV).getConstructor(
                    int.class, int.class, String.class, int.class).newInstance(
                    numNodes + regionID + 5, 0 , BENETDEVTABLE, 0);
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Core_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Core_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Candidate_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Candidate_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Internetwork_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Internetwork_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_InterNet_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_InterNet_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Core_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Core_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Candidate_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Candidate_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + MPLS_Internetwork_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + MPLS_Internetwork_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            ROUTING_TEXT_FILE.print("{");
            ROUTING_TEXT_FILE.print("\"kind\":\"" + InternNet_NetDev.identify() + "\",");
            ROUTING_TEXT_FILE.print("\"node-id\":" + InternNet_NetDev.getNodeID() + ",");
            ROUTING_TEXT_FILE.print("\"region-id\":" + 0);
            ROUTING_TEXT_FILE.print("},");
            for(NetDev netdev:SIMULATED_NET_DEVS){
                netdev.buildLink(InternNet_NetDev, Internetwork_Delay, NetDevMTUTransmissionDelay);
                if(netdev.getRegionID()==1){// 候选节点LAN
                    netdev.buildLink(MPLS_Candidate_NetDev, MPLS_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
                    continue;
                }
                if(false){// 园区外网
                    netdev.buildLink(MPLS_InterNet_NetDev, MPLS_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
                }else {// 园区内网
                    netdev.buildLink(MPLS_Internetwork_NetDev, MPLS_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
                }
            }
            addHop(MPLS_Core_NetDev);
            System.out.println("MPLS_Core_NetDev:"+MPLS_Core_NetDev.getNodeID());
            addHop(MPLS_Candidate_NetDev);
            System.out.println("MPLS_Candidate_NetDev:"+MPLS_Candidate_NetDev.getNodeID());
            addHop(MPLS_InterNet_NetDev);
            System.out.println("MPLS_InterNet_NetDev:"+MPLS_InterNet_NetDev.getNodeID());
            addHop(MPLS_Internetwork_NetDev);
            System.out.println("MPLS_Internetwork_NetDev:"+MPLS_Internetwork_NetDev.getNodeID());
            addHop(InternNet_NetDev);
            System.out.println("InternNet_NetDev:"+InternNet_NetDev.getNodeID());
            // MPLS
            // 主干带宽大
            MPLS_Core_NetDev.buildLink(MPLS_Candidate_NetDev, MPLS_HBW_Delay, MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_Core_NetDev.buildLink(MPLS_InterNet_NetDev, MPLS_HBW_Delay, MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_Core_NetDev.buildLink(MPLS_Internetwork_NetDev, MPLS_HBW_Delay, MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_Candidate_NetDev.buildLink(MPLS_InterNet_NetDev, MPLS_HBW_Delay,MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_Candidate_NetDev.buildLink(MPLS_Internetwork_NetDev, MPLS_HBW_Delay,MPLS_InBound_NetDevMTUTransmissionDelay);
            MPLS_InterNet_NetDev.buildLink(MPLS_Internetwork_NetDev, MPLS_HBW_Delay,MPLS_InBound_NetDevMTUTransmissionDelay);
            // Internetwork
            InternNet_NetDev.buildLink(MPLS_Candidate_NetDev, Internetwork_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
            InternNet_NetDev.buildLink(MPLS_Internetwork_NetDev, Internetwork_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
            InternNet_NetDev.buildLink(MPLS_InterNet_NetDev, Internetwork_Delay, MPLS_OutBound_NetDevMTUTransmissionDelay);
            // 初始化MPLS的LSP
            // 候选网与内网
            NetDevPair KeyLAN_PairLAN = new NetDevPair(MPLS_Candidate_NetDev, MPLS_Internetwork_NetDev);
            NetDevPairMap.put(1,KeyLAN_PairLAN);
            LSP KeyLAN_PairLAN_TS_LSP = new LSP();
            KeyLAN_PairLAN_TS_LSP.LSP.add(KeyLAN_PairLAN.sender.getNodeID());
            KeyLAN_PairLAN_TS_LSP.LSP.add(KeyLAN_PairLAN.receiver.getNodeID());
            LSP_TS.put(1,KeyLAN_PairLAN_TS_LSP);
            LSP KeyLAN_PairLAN_HBW_LSP = new LSP();
            KeyLAN_PairLAN_HBW_LSP.LSP.add(KeyLAN_PairLAN.sender.getNodeID());
            KeyLAN_PairLAN_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            KeyLAN_PairLAN_HBW_LSP.LSP.add(KeyLAN_PairLAN.receiver.getNodeID());
            LSP_HBW.put(1,KeyLAN_PairLAN_HBW_LSP);
            NetDevPair PairLAN_KeyLAN = new NetDevPair(MPLS_Internetwork_NetDev, MPLS_Candidate_NetDev);
            NetDevPairMap.put(2,PairLAN_KeyLAN);
            LSP PairLAN_KeyLAN_TS_LSP = new LSP();
            PairLAN_KeyLAN_TS_LSP.LSP.add(PairLAN_KeyLAN.sender.getNodeID());
            PairLAN_KeyLAN_TS_LSP.LSP.add(PairLAN_KeyLAN.receiver.getNodeID());
            LSP_TS.put(2,PairLAN_KeyLAN_TS_LSP);
            LSP PairLAN_KeyLAN_HBW_LSP = new LSP();
            PairLAN_KeyLAN_HBW_LSP.LSP.add(PairLAN_KeyLAN.sender.getNodeID());
            PairLAN_KeyLAN_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            PairLAN_KeyLAN_HBW_LSP.LSP.add(PairLAN_KeyLAN.receiver.getNodeID());
            LSP_HBW.put(2,PairLAN_KeyLAN_HBW_LSP);
            // 候选网与外网
            NetDevPair KeyLAN_InterNet = new NetDevPair(MPLS_Candidate_NetDev, MPLS_InterNet_NetDev);
            NetDevPairMap.put(3,KeyLAN_InterNet);
            LSP KeyLAN_InterNet_TS_LSP = new LSP();
            KeyLAN_InterNet_TS_LSP.LSP.add(KeyLAN_InterNet.sender.getNodeID());
            KeyLAN_InterNet_TS_LSP.LSP.add(KeyLAN_InterNet.receiver.getNodeID());
            LSP_TS.put(3,KeyLAN_InterNet_TS_LSP);
            LSP KeyLAN_InterNet_HBW_LSP = new LSP();
            KeyLAN_InterNet_HBW_LSP.LSP.add(KeyLAN_InterNet.sender.getNodeID());
            KeyLAN_InterNet_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            KeyLAN_InterNet_HBW_LSP.LSP.add(KeyLAN_InterNet.receiver.getNodeID());
            LSP_HBW.put(3,KeyLAN_InterNet_HBW_LSP);
            NetDevPair InterNet_KeyLAN = new NetDevPair(MPLS_InterNet_NetDev, MPLS_Candidate_NetDev);
            NetDevPairMap.put(4,InterNet_KeyLAN);
            LSP InterNet_KeyLAN_TS_LSP = new LSP();
            InterNet_KeyLAN_TS_LSP.LSP.add(InterNet_KeyLAN.sender.getNodeID());
            InterNet_KeyLAN_TS_LSP.LSP.add(InterNet_KeyLAN.receiver.getNodeID());
            LSP_TS.put(4,InterNet_KeyLAN_TS_LSP);
            LSP InterNet_KeyLAN_HBW_LSP = new LSP();
            InterNet_KeyLAN_HBW_LSP.LSP.add(InterNet_KeyLAN.sender.getNodeID());
            InterNet_KeyLAN_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            InterNet_KeyLAN_HBW_LSP.LSP.add(InterNet_KeyLAN.receiver.getNodeID());
            LSP_HBW.put(4,InterNet_KeyLAN_HBW_LSP);
            // 内到外网
            NetDevPair PairLAN_InterNet = new NetDevPair(MPLS_Internetwork_NetDev, MPLS_InterNet_NetDev);
            NetDevPairMap.put(5,PairLAN_InterNet);
            LSP PairLAN_InterNet_TS_LSP = new LSP();
            PairLAN_InterNet_TS_LSP.LSP.add(PairLAN_InterNet.sender.getNodeID());
            PairLAN_InterNet_TS_LSP.LSP.add(PairLAN_InterNet.receiver.getNodeID());
            LSP_TS.put(5,PairLAN_InterNet_TS_LSP);
            LSP PairLAN_InterNet_HBW_LSP = new LSP();
            PairLAN_InterNet_HBW_LSP.LSP.add(PairLAN_InterNet.sender.getNodeID());
            PairLAN_InterNet_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            PairLAN_InterNet_HBW_LSP.LSP.add(PairLAN_InterNet.receiver.getNodeID());
            LSP_HBW.put(5,PairLAN_InterNet_HBW_LSP);
            NetDevPair InterNet_PairLAN = new NetDevPair(MPLS_InterNet_NetDev, MPLS_Internetwork_NetDev);
            NetDevPairMap.put(6,InterNet_PairLAN);
            LSP InterNet_PairLAN_TS_LSP = new LSP();
            InterNet_PairLAN_TS_LSP.LSP.add(InterNet_PairLAN.sender.getNodeID());
            InterNet_PairLAN_TS_LSP.LSP.add(InterNet_PairLAN.receiver.getNodeID());
            LSP_TS.put(6,InterNet_PairLAN_TS_LSP);
            LSP InterNet_PairLAN_HBW_LSP = new LSP();
            InterNet_PairLAN_HBW_LSP.LSP.add(InterNet_PairLAN.sender.getNodeID());
            InterNet_PairLAN_HBW_LSP.LSP.add(MPLS_Core_NetDev.getNodeID());
            InterNet_PairLAN_HBW_LSP.LSP.add(InterNet_PairLAN.receiver.getNodeID());
            LSP_HBW.put(6,InterNet_PairLAN_HBW_LSP);
            printLSPMap(LSP_TS, "LSP_TS");
            printLSPMap(LSP_HBW, "LSP_HBW");
            printNetDevPairMap(NetDevPairMap, "NetDevPairMap");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    // 构建网络拓扑
    public static void Dense_Net_init(){
        // 子网连通
        if(SIMULATED_NET_DEVS.size() >= 4){// 大网络部分连接
            generateConnectedGraph(SIMULATED_NET_DEVS.size(),SIMULATED_NET_DEVS.size()+2);
        }
        else{// 小网络全连接
            for (NetDev netDevA : getSimulatedHops()) {
                ArrayList<NetDev> neighbors = new ArrayList<>(getSimulatedHops());
                neighbors.remove(netDevA);
                for (NetDev netDevB : neighbors) {
                    if(!netDevA.getNeighbors().contains(netDevB)){
                        netDevA.buildLink(netDevB, (int) (TERMINAL_DELAYBASELEVEL + generateLinkDelay(NETDEV_LINKDELAY_DISTRIBUTION) * TIMECONSTANT * DELAYCOEFFICIENT), NetDevMTUTransmissionDelay);
                    }else{
                        System.out.println("neighboring, Size:" + SIMULATED_NET_DEVS.size());
                    }
                }
            }
        }
    }
    //* 工具类 *//
    // 重置调度的消息安排的数据结构，按网络情况重置
    public static void messageScheduled_reset(Map<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>> ToReset_messageScheduled){
        ToReset_messageScheduled.clear();
        messageScheduled_init(ToReset_messageScheduled);
    }
    public static void messageScheduled_init(Map<Integer,Map<Integer, Map<Integer, Map<Integer, Integer>>>> THEmessageScheduled){
        Map<Integer, Map<Integer, Map<Integer, Integer>>> hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, Integer>>>();
        THEmessageScheduled.put(1,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, Integer>>>();
        THEmessageScheduled.put(2,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, Integer>>>();
        THEmessageScheduled.put(3,hafromMap);
		if(QSIMULATEDANNEALINGMODE||RPP){
			// for (Map.Entry<Integer, List<Integer>> TheEntry : currentSolution_ForSchedule.MessageList.entrySet()) {
			// 	int key = TheEntry.getKey();
			// 	Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
			// 	if(TheEntry.getValue().size()>0){
			// 		for(int Nodeindex:TheEntry.getValue()){
			// 			Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
			// 			timeMap.put(Nodeindex, atimeMap);
			// 		}
			// 		THEmessageScheduled.get(1).put(key,timeMap);
			// 	}
			// }
			for (End from: SIMULATED_ENDS) {
				Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
				for (End to: SIMULATED_ENDS) {
					Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
					timeMap.put(to.getNodeID(), atimeMap);
				}
				THEmessageScheduled.get(1).put(from.getNodeID(),timeMap);
			}
		}else{
			Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
			for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
				Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
				timeMap.put(neighbor.getNodeID(), atimeMap);
			}
			THEmessageScheduled.get(1).put(NODE_MAP.get(1).getNodeID(),timeMap);
		}
        for (End from: NODE_MAP.get(1).getRoutingTable().getPeers()) {
            Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            THEmessageScheduled.get(2).put(from.getNodeID(),timeMap);
        }
        for (End from: SIMULATED_ENDS) {
            Map<Integer, Map<Integer, Integer>> timeMap = new HashMap<Integer, Map<Integer, Integer>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, Integer> atimeMap = new HashMap<Integer, Integer>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            THEmessageScheduled.get(3).put(from.getNodeID(),timeMap);
        }
    }
    public static void MESSAGEQUEUETIME_init() {
        Map<Integer, Map<Integer, Map<Integer, QueueTime>>> hafromMap;
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
        MESSAGEQUEUETIME.put(1,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
        MESSAGEQUEUETIME.put(2,hafromMap);
        hafromMap = new HashMap<Integer, Map<Integer, Map<Integer, QueueTime>>>();
        MESSAGEQUEUETIME.put(3,hafromMap);
        Map<Integer, Map<Integer, QueueTime>> ptimeMap;
        ptimeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
        for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
            Map<Integer, QueueTime> patimeMap = new HashMap<Integer, QueueTime>();
            ptimeMap.put(neighbor.getNodeID(), patimeMap);
        }
        MESSAGEQUEUETIME.get(1).put(NODE_MAP.get(1).getNodeID(),ptimeMap);
        for (End from: NODE_MAP.get(1).getRoutingTable().getPeers()) {
            Map<Integer, Map<Integer, QueueTime>> timeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, QueueTime> atimeMap = new HashMap<Integer, QueueTime>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            MESSAGEQUEUETIME.get(2).put(from.getNodeID(),timeMap);
        }
        for (End from: SIMULATED_ENDS) {
            Map<Integer, Map<Integer, QueueTime>> timeMap = new HashMap<Integer, Map<Integer, QueueTime>>();
            for (End to: SIMULATED_ENDS) {
                Map<Integer, QueueTime> atimeMap = new HashMap<Integer, QueueTime>();
                timeMap.put(to.getNodeID(), atimeMap);
            }
            MESSAGEQUEUETIME.get(3).put(from.getNodeID(),timeMap);
        }
        MESSAGEQUEUETIME_initQueueTime();
    }

    // 初始化排队时间的对象 需要先初始化messageScheduled
    private static void MESSAGEQUEUETIME_initQueueTime() {
        for (Integer rootKey : messageScheduled.keySet()) {
            // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, Integer>>> Phase
            Map<Integer, Map<Integer, Map<Integer, Integer>>> level1Map = messageScheduled.get(rootKey);

            // 遍历第一层 Map From
            for (Integer level1Key : level1Map.keySet()) {
                // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
                Map<Integer, Map<Integer, Integer>> level2Map = level1Map.get(level1Key);

                // 遍历第二层 Map To
                for (Integer level2Key : level2Map.keySet()) {
                    // 获取第三层 Map 的值，即 Map<Integer, Integer>
                    Map<Integer, Integer> level3Map = level2Map.get(level2Key);

                    // 遍历第三层 Map Node
                    for (Integer level3Key : level3Map.keySet()) {
                        // 获取最内层的 Integer 值
						System.out.println("rootKey:"+rootKey+"level1key:"+level1Key+"level2key:"+level2Key+"level3key:"+level3Key);
                        MESSAGEQUEUETIME.get(rootKey).get(level1Key).get(level2Key).put(level3Key,new QueueTime());
                    }
                }
            }
        }
    }
    // 建立半连通网络
    public static List<int[]> generateConnectedGraph(int N, int M) {
        Random random = new Random();
        List<int[]> edges = new ArrayList<>();
        Set<String> existingEdges = new HashSet<>();

        // 1. 生成最小生成树，确保连通性
        List<Integer> connected = new ArrayList<>();
        List<Integer> remaining = new ArrayList<>();
        for (int i = 0; i < N; i++) {
            remaining.add(i);
        }

        // 随机选择第一个节点
        connected.add(remaining.remove(random.nextInt(remaining.size())));

        while (!remaining.isEmpty()) {
            int from = connected.get(random.nextInt(connected.size()));
            int to = remaining.remove(random.nextInt(remaining.size()));

            // 添加边到结果中
            edges.add(new int[]{from, to});
            existingEdges.add(edgeKey(from, to));
            connected.add(to);
        }

        // 2. 添加随机边，直到达到 M 条
        while (edges.size() < M) {
            int from = random.nextInt(N);
            int to = random.nextInt(N);

            // 确保无自环且无重复边
            if (from != to && !existingEdges.contains(edgeKey(from, to))) {
                edges.add(new int[]{from, to});
                existingEdges.add(edgeKey(from, to));
            }
        }

        // 3. buildConnection
        for(int[] edge : edges) {
             Node NetDevA = NODE_MAP.get(NUM_OF_NODES + edge[0]+1);
             Node NetDevB = NODE_MAP.get(NUM_OF_NODES + edge[1]+1);
             if(NetDevA.identify()=="NetDev"&&NetDevB.identify()=="NetDev"){
                 // ((NetDev)NetDevA).buildConnection(NetDevB, (int) (generateLinkDelay(NETDEV_LINKDELAY_DISTRIBUTION) * TIMECONSTANT * DELAYCOEFFICIENT * NETDELAYCOEFFICIENT));
                 // TODO 区分内外网
                 ((NetDev)NetDevA).buildLink(NetDevB, 1 , NetDevMTUTransmissionDelay);
             }else {
                 System.out.println("Error Not NetDev");
             }
        }
        return edges;
    }
    public static int mapToCDF(double randomValue, double[] cdf) {
        for (int i = 0; i < cdf.length; i++) {
            if (randomValue <= cdf[i]) {
                return i+1; // 返回对应的值
            }
        }
        return -1; // 如果未匹配，返回默认值
    }
    public static int generateLinkDelay(double[] distribution){
        double rand = random.nextDouble(); // 生成0到1之间的随机数
        return mapToCDF(rand, distribution); // 根据CDF映射随机值
    }
    /**
     * Populate the list using the distribution.
     *
     * @param distribution the distribution
     * @param facum        whether the distribution is cumulative distribution 真是累积分布函数，非是概率密度函数
     * @return array list
     */
    public static ArrayList<Integer> generateRegions(double[] distribution, int nodenum, boolean facum) {
        ArrayList<Integer> list = new ArrayList<>();
        nodenum = nodenum - NUM_OF_CANDIDATE;
        int index = 0;
        Random random = new Random();
        if (facum) {
            while (nodenum>0) {
                double rand = random.nextDouble(); // 生成0到1之间的随机数
                int mappedValue = mapToCDF(rand, distribution); // 根据CDF映射随机值
                if( mappedValue >= PORTQUEUESIZE){
                    mappedValue = PORTQUEUESIZE - 1;// 保护至少留一个端口外接
                }
                if( nodenum-mappedValue > 0){
                    list.add(mappedValue);
                    nodenum = nodenum - mappedValue;
                }
                else {
                    list.add(nodenum);
                    nodenum = 0;
                }
            }
        }
        else {
            // double acumulative = 0.0;
            // for (; index < distribution.length; index++) {
            //     acumulative += distribution[index];
            //     while (list.size() <= NUM_OF_NODES * acumulative) {
            //         list.add(index);
            //     }
            // }
            // while (list.size() < NUM_OF_NODES) {
            //     list.add(index);
            // }
        }

        Collections.shuffle(list, random);// 打乱顺序
        list.add(0, NUM_OF_CANDIDATE);// 候选节点构成子网
        return list;
    }
    // 辅助方法：生成边的唯一标识（无向边）
    private static String edgeKey(int a, int b) {
        return a < b ? a + "-" + b : b + "-" + a;
    }

    /**
     * 计算两个数的距离
     * @param a 参数1
     * @param b 参数2
     */
    public static double DifferenceSquare(double a, double b) {
        double difference = a - b;
        return difference * difference;
    }
    /**
     * 计算两个数的差值，如果差值为正则返回其平方，否则返回0
     * @param a 被减数
     * @param b 减数
     * @return 差值为正时的平方值，否则返回0
     */
    public static int positiveDifferenceSquare(int a, int b) {
        int difference = a - b;
        return difference > 0 ? difference * difference : 0;
    }
    // /**
    //  * 返回排队时间损失值
    //  * @param QueueTimePre 预测排队时间
    //  * @param QueueTimeSimulate 仿真排队时间
    //  * @return
    //  */
    // public static double QueueTimeLoss(Map<Integer,Map<Integer, Map<Integer, Map<Integer, QueueTime>>>> QueueTimePre,
    //                                    Map<Integer,Map<Integer, Map<Integer, Map<Integer, QueueTime>>>> QueueTimeSimulate) {
    //     double loss = 0;
    //     for (Integer rootKey : QueueTimePre.keySet()) {
    //         // 获取根节点的值，即 Map<Integer, Map<Integer, Map<Integer, QueueTime>>> Phase
    //         Map<Integer, Map<Integer, Map<Integer, QueueTime>>> level1Map = QueueTimePre.get(rootKey);
    //
    //         // 遍历第一层 Map From
    //         for (Integer level1Key : level1Map.keySet()) {
    //             // 获取第二层 Map 的值，即 Map<Integer, Map<Integer, Integer>>
    //             Map<Integer, Map<Integer, QueueTime>> level2Map = level1Map.get(level1Key);
    //
    //             // 遍历第二层 Map To
    //             for (Integer level2Key : level2Map.keySet()) {
    //                 // 获取第三层 Map 的值，即 Map<Integer, Integer>
    //                 Map<Integer, QueueTime> level3Map = level2Map.get(level2Key);
    //
    //                 // 遍历第三层 Map Node
    //                 for (Integer level3Key : level3Map.keySet()) {
    //                     // 获取最内层的 Integer 值
    //                     if(NODE_MAP.get(level3Key).identify() == "NetDev"){
    //                         int Diff = QueueTimePre.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber() - QueueTimeSimulate.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber();
    //                         System.out.println("Diff:"+Diff+"Q1:"+QueueTimePre.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber()+"Q2:"+QueueTimeSimulate.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber());
    //                         loss += (double) positiveDifferenceSquare(QueueTimePre.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber(),
    //                                 QueueTimeSimulate.get(rootKey).get(level1Key).get(level2Key).get(level3Key).toNumber());
    //
    //                     }
    //                 }
    //             }
    //         }
    //     }
    //     return  Math.sqrt(loss);
    // }
    // // 收敛条件,False表示未收敛
    // public static boolean ConditionConvergence(int PreDictTime, TreeMap<Integer, Double>ConsensusTimeDistribution){
    //     double sumOfWeights = 0.0;
    //     double weightedSumSquaredDeviation = 0.0;
    //
    //     for (Map.Entry<Integer, Double> entry : ConsensusTimeDistribution.entrySet()) {
    //         int time = entry.getKey();
    //         double weight = entry.getValue();
    //
    //         // 计算时间差的平方
    //         double deviation = time - PreDictTime;
    //         weightedSumSquaredDeviation += weight * deviation * deviation;
    //
    //         // 累加权重
    //         sumOfWeights += weight;
    //     }
    //
    //     // 加权均方差
    //     double weightedMeanSquaredDeviation = weightedSumSquaredDeviation / sumOfWeights;
    //
    //     // 判断是否小于500
    //     return weightedMeanSquaredDeviation > 500;
    //     // input oldMessageScheduled、newMessageScheduled
    //     // double totalDifference = 0;
    //     // int count = 0;
    //     // // 平均变化不小于 ScheduleConvergence值
    //     // for (Integer key1 : newMessageScheduled.keySet()) {
    //     //     Map<Integer, Map<Integer, Map<Integer, Integer>>> newLevel2 = newMessageScheduled.get(key1);
    //     //     for (Integer key2 : newLevel2.keySet()) {
    //     //         Map<Integer, Map<Integer, Integer>> newLevel3 = newLevel2.get(key2);
    //     //         for (Integer key3 : newLevel3.keySet()) {
    //     //             Map<Integer, Integer> newLevel4 = newLevel3.get(key3);
    //     //             for (Integer key4 : newLevel4.keySet()) {
    //     //                 Integer newValue = newLevel4.get(key4);
    //     //                 Integer oldValue = oldMessageScheduled.get(key1).get(key2).get(key3).get(key4);
    //     //
    //     //                 if (oldValue != null) {
    //     //                     totalDifference += Math.abs(newValue - oldValue);
    //     //                     count++;
    //     //                 }
    //     //             }
    //     //         }
    //     //     }
    //     // }
    //     //
    //     // if (count == 0) return true; // 防止除以0的情况
    //     // double averageDifference = totalDifference / count;
    //     // System.out.println("Average difference: " + averageDifference);
    //     //
    //     // return averageDifference > ScheduleConvergence;// 如果变化较大则不收敛返回true
    // }

    /**
     * Populate the list using the rate.
     *
     * @param rate the rate of true
     * @return array list
     */
    public static ArrayList<Boolean> makeRandomList(float rate){
        ArrayList<Boolean> list = new ArrayList<>();
        for(int i=0; i < NUM_OF_NODES; i++){
            list.add(i < NUM_OF_NODES*rate);
        }
        Collections.shuffle(list, random);
        return list;
    }
    /**
     * Populate the list using the distribution.
     *
     * @param distribution the distribution
     * @param facum        whether the distribution is cumulative distribution
     * @return array list
     */
    public static ArrayList<Integer> makeRandomListFollowDistribution(double[] distribution, boolean facum) {
        ArrayList<Integer> list = new ArrayList<>();
        int index = 0;

        if (facum) {
            for (; index < distribution.length; index++) {
                while (list.size() <= NUM_OF_NODES * distribution[index]) {
                    list.add(index);
                }
            }
            while (list.size() < NUM_OF_NODES) {
                list.add(index);
            }
        } else {
            double acumulative = 0.0;
            for (; index < distribution.length; index++) {
                acumulative += distribution[index];
                while (list.size() <= NUM_OF_NODES * acumulative) {
                    list.add(index);
                }
            }
            while (list.size() < NUM_OF_NODES) {
                list.add(index);
            }
        }

        Collections.shuffle(list, random);// 打乱顺序
        return list;
    }


    /**
     * Generates a random mining power expressed as Hash Rate, and is the number of mining (hash
     * calculation) executed per millisecond.
     *
     * @return the number of hash  calculations executed per millisecond.
     */
    public static int genMiningPower() {
        double r = random.nextGaussian();

        return Math.max((int) (r * STDEV_OF_MINING_POWER + AVERAGE_MINING_POWER), 1);
    }
    //* 打印类 *//
    /**
     * 打印PBFT有关信息
     *
     */
    public static void PBFTLog(){
		if(NODE_CONSENSUS_TEXT_FILE_FLAG){
			NODE_CONSENSUS_TEXT_FILE.println("SimulatedSendMes NodeNumber: " + NUM_OF_NODES);
			for (Map.Entry<Block, Map<ElectEnd, Long>> BlockEntry : NodeConsensus.entrySet()) {
				for (Map.Entry<ElectEnd, Long> NodeEntry : BlockEntry.getValue().entrySet()) {
					// DEBUGGER_TEXT_FILE.println("Block: " + BlockEntry.getKey() + "\t, Consensus Node Num: " + BlockEntry.getValue().size());
					NODE_CONSENSUS_TEXT_FILE.println("NodeID: " + NodeEntry.getKey() +  " Epoch: " + SimulationEpoch + "Consensus Time: " + NodeEntry.getValue() );
				}
			}
			NODE_CONSENSUS_TEXT_FILE.flush();
		}
        BLOCK_CONSENSUS_TEXT_FILE.println("SimulatedSendMes NodeNumber: " + NUM_OF_NODES);
        for (Map.Entry<Block, Integer> BlockEntry : BlockConsensus.entrySet()) {
            BLOCK_CONSENSUS_TEXT_FILE.println("NodeNumber: " + NUM_OF_NODES + "Epoch: " + SimulationEpoch + " Height: " + BlockEntry.getKey().getHeight() + "Block Consensus Time: " + BlockEntry.getValue() );
        }
        BLOCK_CONSENSUS_TEXT_FILE.flush();
		if(RETRANSMISSION_TEXT_FILE_FLAG) {
			RETRANSMISSION_TEXT_FILE.println("SimulatedSendMes NodeNumber: " + NUM_OF_NODES);
			RETRANSMISSION_TEXT_FILE.println("SimulatedSendMes Times: " + getSimulatedSendMesTimes());
			RETRANSMISSION_TEXT_FILE.println("SimulatedResendMes Times: " + getSimulatedResendMesTimes());
			RETRANSMISSION_TEXT_FILE.println("ReSend Rate: " + (double) getSimulatedResendMesTimes() / getSimulatedSendMesTimes());
			RETRANSMISSION_TEXT_FILE.println("OverTimeTimes:" + OverTimeTimes);
			RETRANSMISSION_TEXT_FILE.println("MAXCQFQueueLength:" + DNNetDev.MAXCQFQueueLength);
			RETRANSMISSION_TEXT_FILE.println("MAXOutputQueueTime:" + DNNetDev.MAXOutputQueueTime);
			RETRANSMISSION_TEXT_FILE.println("MAXInputQueueDelay:" + BENetDev.MAXInputQueueDelay);
			RETRANSMISSION_TEXT_FILE.println("CYCLE:" + CYCLE);
			RETRANSMISSION_TEXT_FILE.flush();
		}
    }
    public static void print_rout_add(Node newDev,int regionID){
        ROUTING_TEXT_FILE.print("{");
        ROUTING_TEXT_FILE.print("\"kind\":\"" + newDev.identify() + "\",");
        ROUTING_TEXT_FILE.print("\"node-id\":" + newDev.getNodeID() + ",");
        ROUTING_TEXT_FILE.print("\"region-id\":" + regionID);
        ROUTING_TEXT_FILE.print("},");
    }
    /**
     * 打印网络结构 Network information when block height is <em>blockHeight</em>, in format:
     *
     * <p><em>nodeID_1</em>, <em>nodeID_2</em>
     *
     * <p>meaning there is a connection from nodeID_1 to right nodeID_1.
     *
     * @param blockHeight the index of the graph and the current block height
     */
    //TODO use logger
    //TODO load Graph
    public static void writeGraph(int blockHeight) {
        if(PRINTGRAPH){
            try {
                FileWriter fw = new FileWriter(
                        new File(OUT_FILE_URI.resolve("./output/graph/" + blockHeight + ".txt")), false);
                PrintWriter pw = new PrintWriter(new BufferedWriter(fw));

                for (int index = 1; index <= getSimulatedEnds().size(); index++) {
                    End end = getSimulatedEnds().get(index - 1);
                    for (End neighbor : end.getPeers()) {
                        pw.println(end.getNodeID() + " " + neighbor.getNodeID());
                    }
                }
                pw.close();

            } catch (IOException ex) {
                ex.printStackTrace();
            }
        }
    }
    public static void BitcoinLog(long start,long startStamp) {
        Set<Block> orphans = new HashSet<>();
        Set<Block> UncleCandidates = new HashSet<>();
        Set<Block> OnChainBlock = new HashSet<>();
        Set<Block> OnChainUncleBlock = new HashSet<>();
        float averageOrphansSize;
        int totalOrphansSize = -1;
        int totalUncleCandidatesSize = -1;
        // Gather all known orphans
        int OnZhaoAnCount = -1;
        int RealOrphans = -1;
        int RealUncleCandidates = -1;
        int NotZhaoAnNum = -1;
        int RealNotZhaoAnNum = -1;
        int OutDateOrphan = -1;
        int RealZhaoAnRealNum = -1;
        int AllOrphanCount = -1;

        Block selBlock = ((MiningEnd) getSimulatedEnds().get(0)).getBlock();
        OnChainBlock.add(selBlock);

        // 非GHOST没有叔叔
        if(!GHOST_USE_MODE){

            for (End miningEnd : getSimulatedEnds()) {
                orphans.addAll(((MiningEnd)miningEnd).getOrphans());
            }
            totalOrphansSize = orphans.size();// 总孤块

            orphans.removeAll(OnChainBlock);// 链上的孤块不算

            RealOrphans = orphans.size();// 真孤块数目

            DEBUGGER_TEXT_FILE.println("\"RealOrphans\":" + RealOrphans);// 真孤块数目 valid
        }
        // GHOST统计叔叔
        else{
            for (End miningEnd : getSimulatedEnds()) {
                orphans.addAll(((MiningEnd)miningEnd).getOrphans());
                // TODO Collections.fill();addAll(node.getUncleCandidate().toArray());
                PriorityQueue<Block> UncleCandidate = ((MiningEnd)miningEnd).getUncleCandidate();
                Block uncle = null;
                while((uncle = UncleCandidate.poll())!=null){
                    UncleCandidates.add(uncle);
                }
            }
            Set<Block> orphansCP = new HashSet<>();

            orphansCP.addAll(orphans);
            totalOrphansSize = orphans.size();
            totalUncleCandidatesSize = UncleCandidates.size();// 总候选叔叔
            orphansCP.addAll(OnChainUncleBlock);
            AllOrphanCount = orphansCP.size();// 全孤块 = 真孤块 + 招安

            orphans.removeAll(OnChainBlock);// 链上的孤块不算
            orphans.removeAll(OnChainUncleBlock);// 链上的叔叔不算
            UncleCandidates.removeAll(OnChainBlock);// 链上的不算候选叔叔
            UncleCandidates.removeAll(OnChainUncleBlock);// 链上的叔叔区块不算候选叔叔

            RealOrphans = orphans.size();// 真孤块数目
            RealUncleCandidates = UncleCandidates.size();// 真候选叔叔
            OnZhaoAnCount = OnChainUncleBlock.size();// 链上的叔叔区块


            // NotZhaoAnNum = RealOrphans - RealUncleCandidates;// 未招安的真孤块
            // NotZhaoAnNum = RealOrphans;// 未招安的真孤块

            orphansCP.addAll(orphans);
            orphansCP.removeAll(OnChainUncleBlock);// A-B 未招安的孤块
            // RealNotZhaoAnNum = RealOrphans - orphansCP.size();// 因为招安而减少的孤块数目 = 孤块 - 未招安的孤块
            RealNotZhaoAnNum = AllOrphanCount - RealOrphans;// 因为招安而减少的孤块数目 = 全孤块 - 真孤块

            // orphansCP.clear();
            // orphansCP.addAll(orphans);
            // orphansCP.removeAll(UncleCandidates);// A-B 不在候选的孤块
            // OutDateOrphan = orphansCP.size();// 过期的孤块
            OutDateOrphan = AllOrphanCount - OnZhaoAnCount - RealUncleCandidates;// 过期的孤块 = 全孤块 - 链上的叔叔区块 - 未招安的孤块
            // RealZhaoAnRealNum = RealOrphans - orphansCP.size();// 待招安数目 =  孤块 - 过期的孤块
            // RealZhaoAnRealNum = RealUncleCandidates;// 待招安数目 =  孤块 - 过期的孤块




            DEBUGGER_TEXT_FILE.println("\"AllOrphanCount\":" + AllOrphanCount);//  全孤块 valid
            DEBUGGER_TEXT_FILE.println("\"RealNotZhaoAnNum\":" + RealNotZhaoAnNum);// 因为招安而减少的孤块数目 = 全孤块 - 真孤块 valid
            DEBUGGER_TEXT_FILE.println("\"RealUncleCandidates\":" + RealUncleCandidates);// 真候选叔叔 valid
            DEBUGGER_TEXT_FILE.println("\"OnZhaoAnCount\":" + OnZhaoAnCount);// 链上的叔叔区块 Invalid 存在分叉时会导致+-1偏差
            DEBUGGER_TEXT_FILE.println("\"OutDateOrphan\":" + OutDateOrphan);// 过期的孤块 不在候选内 valid  因为没有校验就该为0
            // DEBUGGER_TEXT_FILE.println("\"RealZhaoAnRealNum\":" + RealZhaoAnRealNum);// 待招安数目 valid
            // DEBUGGER_TEXT_FILE.println("\"NotZhaoAnNum\":" + NotZhaoAnNum);// 未招安的孤块 = 真孤块数目 - 真候选叔叔
        }

        /**
         * 获取区块  并  结算矿工工资
         */
        while((selBlock = selBlock.getParent())!=null){
            OnChainBlock.add(selBlock);
            selBlock.getMinter().addBalance(50);
            int currHeight = selBlock.getHeight();
            if(GHOST_USE_MODE) {
                if(((PoW_GHOSTBlock)selBlock).getUncleA() != null){
                    OnChainUncleBlock.add(((PoW_GHOSTBlock)selBlock).getUncleA());
                    ((PoW_GHOSTBlock)selBlock).getUncleA().getMinter().addBalance((float) (50.0 * unclePaymentMult((currHeight-((PoW_GHOSTBlock)selBlock).getUncleA().getHeight()))));
                    ((PoW_GHOSTBlock)selBlock).getMinter().addBalance((float) (50.0 * (1/32)));
                }
                if(((PoW_GHOSTBlock)selBlock).getUncleB() != null){
                    OnChainUncleBlock.add(((PoW_GHOSTBlock)selBlock).getUncleB());
                    ((PoW_GHOSTBlock)selBlock).getUncleB().getMinter().addBalance((float) (50.0 * unclePaymentMult((currHeight-((PoW_GHOSTBlock)selBlock).getUncleB().getHeight()))));
                    ((PoW_GHOSTBlock)selBlock).getMinter().addBalance((float) (50.0 * (1/32)));
                }
            }
        }


        averageOrphansSize = (float)totalOrphansSize / getSimulatedEnds().size();

        for (End miningEnd : getSimulatedEnds()) {
            orphans.addAll(((MiningEnd)miningEnd).getOrphans());
        }

        // Record orphans to the list of all known OnChainBlock
        OnChainBlock.addAll(orphans);

        ArrayList<Block> blockList = new ArrayList<>(OnChainBlock);

        //Sort the OnChainBlock first by time, then by hash code
        blockList.sort((a, b) -> {
            int order = Long.signum(a.getTime() - b.getTime());
            if (order != 0) {
                return order;
            }
            order = System.identityHashCode(a) - System.identityHashCode(b);
            return order;
        });

        //Log all orphans
        // TODO move to method and use logger
        for (Block orphan : orphans) {//orphan
            try {
                CUSTOM_TEXT_FILE.print(orphan + "|Height:" + orphan.getHeight() + "|Minter:" + orphan.getMinter() + '\n');
                CUSTOM_TEXT_FILE.flush();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        for (End miningEnd : getSimulatedEnds()) {//node
            if(((MiningEnd)miningEnd).getBlock().getHeight()<(END_BLOCK_HEIGHT-1))
                DEBUGGER_TEXT_FILE.println("\"getHeight\":" + ((MiningEnd)miningEnd).getBlock().getHeight());

            try {
                int IsInsist = 0;
                if(((MiningEnd)miningEnd).getIsInsistNode() == true)
                    IsInsist = 1;
                REWARD_TEXT_FILE.print(miningEnd + ":Balance:" + miningEnd.getBalance() + ":MiningPower:" + ((MiningEnd)miningEnd).getMiningPower() +
                        ":InsistNode:" + IsInsist + ":NumConnection:" + miningEnd.getNumConnection() + '\n');
                REWARD_TEXT_FILE.flush();
            } catch (Exception e) {
                e.printStackTrace();
            }

        }


        //Log all Fork
                /*
                Log in format:
                ＜fork_information, block height, block ID＞
                fork_information: One of "OnChain" and "Orphan". "OnChain" denote block is on Main chain.
                "Orphan" denote block is an orphan block.
                */
        // TODO move to method and use logger
        try {

            FileWriter fw = new FileWriter(new File(OUT_FILE_URI.resolve(String.format("./blockList%d.txt",SimulationEpoch))), false);
            PrintWriter pw = new PrintWriter(new BufferedWriter(fw));

            for (Block b : blockList) {
                if (!orphans.contains(b)) {
                    pw.println("OnChain : " + b.getHeight() + " |Identity: " + b + " |BuildTime: " + b.getTime() + "|PropagationTime: " + (b.propagationFinished - b.getTime()));
                } else {
                    pw.println("Orphan : " + b.getHeight() + " |Identity: " + b + " |BuildTime: " + b.getTime() + "|CompeteTime: " + (b.propagationFinished - b.getTime()));
                }
            }
            pw.close();

        } catch (IOException ex) {
            ex.printStackTrace();
        }

        // Print propagation information about all blocks
        printAllPropagation(blockList);

        long end = System.currentTimeMillis();
        long endStamp = getCurrentTime();
        simulationTime = end - start;
        simulationStamp = endStamp - startStamp;

        // log
        OUT_JSON_FILE.print("{");
        OUT_JSON_FILE.print("\"kind\":\"simulation-end\",");
        OUT_JSON_FILE.print("\"content\":{");
        OUT_JSON_FILE.print("\"averageOrphansSize\":" + averageOrphansSize);
        OUT_JSON_FILE.print("\"totalOrphansSize\":" + totalOrphansSize);
        OUT_JSON_FILE.print("\"totalUncleCandidatesSize\":" + totalUncleCandidatesSize + '\n');
        OUT_JSON_FILE.print("\"RealOrphans\":" + RealOrphans);// 真孤块数目 valid
        OUT_JSON_FILE.print("\"AllOrphanCount\":" + AllOrphanCount);//  全孤块 valid
        OUT_JSON_FILE.print("\"RealNotZhaoAnNum\":" + RealNotZhaoAnNum);// 因为招安而减少的孤块数目 = 全孤块 - 真孤块 valid
        OUT_JSON_FILE.print("\"RealUncleCandidates\":" + RealUncleCandidates);// 真候选叔叔 valid
        OUT_JSON_FILE.print("\"OnZhaoAnCount\":" + OnZhaoAnCount);// 链上的叔叔区块 Invalid 存在分叉时会导致+-1偏差
        OUT_JSON_FILE.print("\"OutDateOrphan\":" + OutDateOrphan);// 过期的孤块 不在候选内 valid  因为没有校验就该为0
        OUT_JSON_FILE.print("\"timestamp\":" + getCurrentTime());
        OUT_JSON_FILE.print("}");
        OUT_JSON_FILE.print("}");
        OUT_JSON_FILE.print("]");
        OUT_JSON_FILE.close();
        // end json format
        CUSTOM_TEXT_FILE.println("{");
        CUSTOM_TEXT_FILE.println("\"kind\":\"simulation-end\",");
        CUSTOM_TEXT_FILE.println("\"content\":{");
        CUSTOM_TEXT_FILE.println("\"averageOrphansSize\":" + averageOrphansSize);
        CUSTOM_TEXT_FILE.println("\"totalOrphansSize\":" + totalOrphansSize);
        CUSTOM_TEXT_FILE.println("\"totalUncleCandidatesSize\":" + totalUncleCandidatesSize);
        CUSTOM_TEXT_FILE.println("\"RealOrphans\":" + RealOrphans);// 真孤块数目 valid
        CUSTOM_TEXT_FILE.println("\"AllOrphanCount\":" + AllOrphanCount);//  全孤块 valid
        CUSTOM_TEXT_FILE.println("\"RealNotZhaoAnNum\":" + RealNotZhaoAnNum);// 因为招安而减少的孤块数目 = 全孤块 - 真孤块 valid
        CUSTOM_TEXT_FILE.println("\"RealUncleCandidates\":" + RealUncleCandidates);// 真候选叔叔 valid
        CUSTOM_TEXT_FILE.println("\"OnZhaoAnCount\":" + OnZhaoAnCount);// 链上的叔叔区块 Invalid 存在分叉时会导致+-1偏差
        CUSTOM_TEXT_FILE.println("\"OutDateOrphan\":" + OutDateOrphan);// 过期的孤块 不在候选内 valid  因为没有校验就该为0
        CUSTOM_TEXT_FILE.println("\"timestamp\":" + getCurrentTime());
        CUSTOM_TEXT_FILE.println("\"simulationStamp\":" + simulationStamp);
        CUSTOM_TEXT_FILE.println("\"RSTTime\":"+RSTTimes);
        CUSTOM_TEXT_FILE.println("\"BusyTimes\":"+BusyTimes);
        CUSTOM_TEXT_FILE.println("\"SpareLinkTimes\":"+SpareLinkTimes);
        CUSTOM_TEXT_FILE.println("\"DelaySuccessRelayDenyTimes\":"+DelaySuccessRelayDenyTimes);
        CUSTOM_TEXT_FILE.println("}");
        CUSTOM_TEXT_FILE.println("}");
        CUSTOM_TEXT_FILE.println("]");
        CUSTOM_TEXT_FILE.close();
        PROPAGATION_TEXT_FILE.close();
        BLOCK_TEXT_FILE.close();
        // end json format
        // Log simulation time in milliseconds
        DEBUGGER_TEXT_FILE.println(simulationTime);
        DEBUGGER_TEXT_FILE.println("\"averageOrphansSize\":" + averageOrphansSize);
        DEBUGGER_TEXT_FILE.println("\"totalOrphansSize\":" + totalOrphansSize);
        DEBUGGER_TEXT_FILE.println("\"totalUncleCandidatesSize\":" + totalUncleCandidatesSize);
        DEBUGGER_TEXT_FILE.println("\"RealOrphans\":" + RealOrphans);// 真孤块数目 valid
        DEBUGGER_TEXT_FILE.println("\"AllOrphanCount\":" + AllOrphanCount);//  全孤块 valid
        DEBUGGER_TEXT_FILE.println("\"RealNotZhaoAnNum\":" + RealNotZhaoAnNum);// 因为招安而减少的孤块数目 = 全孤块 - 真孤块 valid
        DEBUGGER_TEXT_FILE.println("\"RealUncleCandidates\":" + RealUncleCandidates);// 真候选叔叔 valid
        DEBUGGER_TEXT_FILE.println("\"OnZhaoAnCount\":" + OnZhaoAnCount);// 链上的叔叔区块 Invalid 存在分叉时会导致+-1偏差
        DEBUGGER_TEXT_FILE.println("\"OutDateOrphan\":" + OutDateOrphan);// 过期的孤块 不在候选内 valid  因为没有校验就该为0
        DEBUGGER_TEXT_FILE.println("\"timestamp\":" + getCurrentTime());
        DEBUGGER_TEXT_FILE.println("\"simulationStamp\":" + simulationStamp);
        DEBUGGER_TEXT_FILE.println("The " + SimulationEpoch + " Epoch finished,simulation Time:" + (simulationTime/1000)
                + " simulation Stamp:" + simulationStamp
                + " simulation Stamp Minutes:" + simulationStamp/(1000*60));
        DEBUGGER_TEXT_FILE.println("RSTTime:"+RSTTimes);
        DEBUGGER_TEXT_FILE.println("BusyTimes:"+BusyTimes);
        DEBUGGER_TEXT_FILE.println("SpareLinkTimes:"+SpareLinkTimes);
        DEBUGGER_TEXT_FILE.println("DelaySuccessRelayDenyTimes:"+DelaySuccessRelayDenyTimes);
        DEBUGGER_TEXT_FILE.close();
    }
}

