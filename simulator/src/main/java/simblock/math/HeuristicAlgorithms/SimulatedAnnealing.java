package simblock.math.HeuristicAlgorithms;

import simblock.math.RealTimeLossLineChart;
import simblock.math.RealTimeMultiLossLineChart;

import simblock.node.node.End;

import java.util.*;

import static simblock.math.QueueingLengthPrediction.QUEUEMESSAGESCHEDULED;
import static simblock.math.Situation.*;
import static simblock.node.node.Node.NODE_MAP;
import static simblock.settings.SimulationConfiguration.L;
import static simblock.settings.SimulationConfiguration.SHUFFLERATIO;
import static simblock.simulator.Main.*;
import static simblock.simulator.Simulator.SIMULATED_ENDS;

public class SimulatedAnnealing {
    public static solution bestSolution;
    public static solution currentSolution;
    public static solution newSolution;

    public static class messageFlow{
        public int FromNodeId;
        public int ToNodeId;
        public int Phase;
        public messageFlow(int fromNodeId, int toNodeId, int phase) {
            this.FromNodeId = fromNodeId;
            this.ToNodeId = toNodeId;
            this.Phase = phase;
        }
        // 重写 equals 方法
        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (obj == null || getClass() != obj.getClass()) return false;
            messageFlow MESSAGEFLOW = (messageFlow) obj;
            return Phase == MESSAGEFLOW.Phase && (FromNodeId == MESSAGEFLOW.FromNodeId) && (ToNodeId == MESSAGEFLOW.ToNodeId);
        }
        // 自定义深拷贝方法
        public messageFlow deepCopy() {
            return new messageFlow(this.FromNodeId, this.ToNodeId, this.Phase);
        }

        @Override
        public String toString() {
            return "{" +
                    "From" + FromNodeId +
                    ", To" + ToNodeId +
                    ", Phase" + Phase +
                    '}';
        }
    }
    // 函数f(x) = x^2 作为我们要最小化的目标函数
    public static double objectiveFunction(double x) {
        return x * x;
    }

    public static class solution{
        // TODO 相同的对象

        public List<messageFlow> MessageList = new ArrayList<>();// 消息调度优先级
        // DEBUGGER_TEXT_FILE.println("Solution:" + newSolution.MessageList);
        public solution() {
            for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
                this.MessageList.add(new messageFlow(L, neighbor.getNodeID(), 1));
            }
            for (End from: NODE_MAP.get(1).getRoutingTable().getPeers()) {
                for (End to: SIMULATED_ENDS) {
                    this.MessageList.add(new messageFlow(from.getNodeID(), to.getNodeID(), 2));
                }
            }
            for (End from: SIMULATED_ENDS) {
                for (End to: SIMULATED_ENDS) {
                    this.MessageList.add(new messageFlow(from.getNodeID(), to.getNodeID(), 3));
                }
            }
            Collections.shuffle(this.MessageList);
        }
        public solution(List<messageFlow> sMessageList) {// 进行一定程度的打乱
            this.MessageList = partialShuffleWithRandomSelection(sMessageList , SHUFFLERATIO);

        }
        public solution nextSolution() {
            List<messageFlow> deepCopiedList = new ArrayList<>();
            for (messageFlow MESSAGEFLOW : this.MessageList) {
                deepCopiedList.add(MESSAGEFLOW.deepCopy());
            }
            return new solution(deepCopiedList);
        }
        public static <T> List<T> partialShuffleWithRandomSelection(List<T> list, double shuffleRatio) {
            int shuffleCount = (int) (list.size() * shuffleRatio);
            List<T> retainedPart = new ArrayList<>(list);  // 创建原始列表的副本
            List<T> shufflePart = new ArrayList<>();

            Random random = new Random();

            // 随机选择元素添加到 shufflePart 并从 retainedPart 中移除
            for (int i = 0; i < shuffleCount; i++) {
                int index = random.nextInt(retainedPart.size());
                shufflePart.add(retainedPart.remove(index));
            }

            // 打乱选择的 一定比例的元素元素
            Collections.shuffle(shufflePart);

            // 将打乱的元素随机插入到保留部分
            for (T element : shufflePart) {
                int insertPosition = random.nextInt(retainedPart.size() + 1);  // 随机插入位置
                retainedPart.add(insertPosition, element);
            }

            return retainedPart;
        }

    }

    // 退火算法主函数
    public static solution simulatedAnnealing(double initialTemperature, double coolingRate, int maxIterations) {
        Random random = new Random();

        // 初始化当前解（随机生成一个初始解）
        currentSolution = new solution();
        solution experimentSolution = new solution();
        bestSolution = currentSolution;
        newSolution = currentSolution;
        // 选出优先级高的数据包
        List<messageFlow> HighPriorityMessageList = selectHighPriorityPackets();
        List<messageFlow> TempMessageList = experimentSolution.MessageList;
        // 遍历 TempMessageList，将不在 HighPriorityMessageList 中的元素添加到结果列表中
        for (messageFlow message : TempMessageList) {
            if (!HighPriorityMessageList.contains(message)) {
                HighPriorityMessageList.add(message);
            }
        }
        experimentSolution.MessageList = HighPriorityMessageList;
        //实验组
        newSolution = experimentSolution;
        scheduleProcess();
        MESSAGEQUEUETIME_reset();
        PropagationMain();// 仿真
        PBFTLog();// 打印
        HotResetSimulator();// 重启
        scheduleProcess();
        MESSAGEQUEUETIME_reset();
        PropagationMain();// 仿真
        PBFTLog();// 打印
        double W_CLossZZ = QueueTimeLoss(QUEUEMESSAGESCHEDULED, MESSAGEQUEUETIME);//排队惩罚
        double CD_LossZZ = GetCDFromConsensusTimeDistribution();//预测时间大小代价
        double CD_CLossZZ = LossConsensusTimeDistribution();//预测时间差距惩罚
        double CD_s_MeansZZ = calculateConsensusTimeAverage();// 仿真的共识时间平均值
        int CD_s_MaxZZ = calculateConsensusTimeMax();// 仿真的共识时间平均值
        double LossZZ =  CD_LossZZ * CD_CLossZZ;
        double EnergyZZ = LossZZ;
        BLOCK_CONSENSUS_TEXT_FILE.println(" W_CLossZZ: "+W_CLossZZ+" CD_LossZZ: "+CD_LossZZ+" CD_CLossZZ: " + CD_CLossZZ + " CD_s_MeansZZ: "+CD_s_MeansZZ+" CD_s_MaxZZ: "+CD_s_MaxZZ+" LossZZ: "+LossZZ);
        BLOCK_CONSENSUS_TEXT_FILE.flush();
        HotResetSimulator();// 重启
        // 对照组
        // 初始温度
        double temperature = initialTemperature;
        newSolution = currentSolution;
        scheduleProcess();
        MESSAGEQUEUETIME_reset();
        PropagationMain();// 仿真
        PBFTLog();// 打印
        double W_CLoss = QueueTimeLoss(QUEUEMESSAGESCHEDULED, MESSAGEQUEUETIME);//排队惩罚
        double CD_Loss = GetCDFromConsensusTimeDistribution();//预测时间大小代价
        double CD_CLoss = LossConsensusTimeDistribution();//预测时间差距惩罚
        double CD_s_Means = calculateConsensusTimeAverage();// 仿真的共识时间平均值
        int CD_s_Max = calculateConsensusTimeMax();// 仿真的共识时间平均值
        double BestLoss =  CD_Loss * CD_CLoss;
        double currentEnergy = BestLoss;
        HotResetSimulator();// 重启
        // 更新图表
        RealTimeLossLineChart.updateChart(currentEnergy, currentEnergy, EnergyZZ);
        RealTimeMultiLossLineChart.updateChart(W_CLoss, CD_Loss, CD_CLoss, CD_s_Means, CD_s_Max);




        for (int i = 0; i < maxIterations; i++) {
            // 生成新解：在当前解附近随机产生一个新解
            // TODO 优先级作为solution
            // TODO SlotDuration也作为solution

            newSolution = currentSolution.nextSolution();
            scheduleProcess();// QUEUEMESSAGESCHEDULED

            // 如果新解比当前解好，则直接接受新解
            // TODO Loss的相反数就是Energy
            PropagationMain();// 仿真// MESSAGEQUEUETIME
            PBFTLog();// 打印
            W_CLoss = QueueTimeLoss(QUEUEMESSAGESCHEDULED, MESSAGEQUEUETIME);//排队惩罚
            CD_Loss = GetCDFromConsensusTimeDistribution();//预测时间大小代价
            CD_CLoss = LossConsensusTimeDistribution();//预测时间差距惩罚
            CD_s_Means = calculateConsensusTimeAverage();// 仿真的共识时间平均值
            CD_s_Max = calculateConsensusTimeMax();// 仿真的共识时间平均值
            double newLoss =  CD_Loss * CD_CLoss;
            HotResetSimulator();// 重启
            double newEnergy = newLoss;

            if (newEnergy < currentEnergy) {
                currentEnergy = newEnergy;
                currentSolution = newSolution;
                System.out.println("Accept New Solution");
            } else {
                // 如果新解比当前解差，以一定概率接受该解 差值的相反数，温度越低接受新解的概率越低
                double acceptanceProbability = Math.exp((currentEnergy - newEnergy) / temperature);
                if (acceptanceProbability > random.nextDouble()) {
                    currentSolution = newSolution;
                    currentEnergy = newEnergy;
                    System.out.println("Accept New Solution");
                }
            }

            // 更新图表
            RealTimeLossLineChart.updateChart(newEnergy, currentEnergy, EnergyZZ);
            RealTimeMultiLossLineChart.updateChart(W_CLoss, CD_Loss, CD_CLoss, CD_s_Means, CD_s_Max);

            // 更新最佳解
            if (newLoss < BestLoss) {
                bestSolution = currentSolution;
            }

            // 降温
            temperature *= coolingRate;
        }

        return bestSolution;
    }

    // public static void main(String[] args) {
    //     double initialTemperature = 10000;    // 初始温度
    //     double coolingRate = 0.98;            // 降温速率
    //     int maxIterations = 1000;             // 最大迭代次数
    //
    //     // 运行模拟退火算法
    //     solution bestSolution = simulatedAnnealing(initialTemperature, coolingRate, maxIterations);
    //
    //     System.out.println("Best solution found: x = " + bestSolution);
    //     System.out.println("Objective function value at best solution: f(x) = " + objectiveFunction(bestSolution));
    // }
}
