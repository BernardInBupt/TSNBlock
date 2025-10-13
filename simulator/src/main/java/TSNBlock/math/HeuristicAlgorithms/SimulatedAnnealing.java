// package TSNBlock.math.HeuristicAlgorithms;
//
// import TSNBlock.math.RealTimeLossLineChart;
// import TSNBlock.math.RealTimeMultiLossLineChart;
//
// import java.util.*;
//
// import static TSNBlock.math.AlgorithmTimePrediction.QueueingLengthPrediction.QUEUEMESSAGESCHEDULED;
// import static TSNBlock.math.AlgorithmTimePrediction.Situation.*;
// import static TSNBlock.math.HeuristicAlgorithms.InitialSolutionGenerate.selectHighPriorityPackets;
// import static TSNBlock.simulator.Main.*;
// import static TSNBlock.math.HeuristicAlgorithms.solution.currentSolution_ForSchedule;
//
// public class SimulatedAnnealing {
//     public static solution bestSolution;
//     public static solution iterativeSolution;
//
//
//     // 函数f(x) = x^2 作为我们要最小化的目标函数
//     public static double objectiveFunction(double x) {
//         return x * x;
//     }
//
//     // 退火算法主函数
//     public static solution simulatedAnnealing(double initialTemperature, double coolingRate, int maxIterations) {
//         Random random = new Random();
//
//         // 初始化当前解（随机生成一个初始解）
//         iterativeSolution = new solution();
//         solution experimentSolution = new solution();
//         bestSolution = iterativeSolution;
//         currentSolution_ForSchedule = iterativeSolution;
//         // 选出优先级高的数据包
//         List<messageFlow> HighPriorityMessageList = selectHighPriorityPackets();
//         List<messageFlow> TempMessageList = experimentSolution.MessageList;
//         // 遍历 TempMessageList，将不在 HighPriorityMessageList 中的元素添加到结果列表中
//         for (messageFlow message : TempMessageList) {
//             if (!HighPriorityMessageList.contains(message)) {
//                 HighPriorityMessageList.add(message);
//             }
//         }
//         experimentSolution.MessageList = HighPriorityMessageList;
//         //实验组
//         currentSolution_ForSchedule = experimentSolution;
//         scheduleProcess(true);
//         MESSAGEQUEUETIME_reset();
//         PropagationMain();// 仿真
//         PBFTLog();// 打印
//         HotResetSimulator();// 重启
//         scheduleProcess(true);
//         MESSAGEQUEUETIME_reset();
//         PropagationMain();// 仿真
//         PBFTLog();// 打印
//         double W_CLossZZ = QueueTimeLoss(QUEUEMESSAGESCHEDULED, MESSAGEQUEUETIME);//排队惩罚
//         double CD_LossZZ = GetCDFromConsensusTimeDistribution();//预测时间大小代价
//         double CD_CLossZZ = LossConsensusTimeDistribution();//预测时间差距惩罚
//         double CD_s_MeansZZ = calculateConsensusTimeAverage();// 仿真的共识时间平均值
//         int CD_s_MaxZZ = calculateConsensusTimeMax();// 仿真的共识时间平均值
//         double LossZZ =  CD_LossZZ * CD_CLossZZ;
//         double EnergyZZ = LossZZ;
//         BLOCK_CONSENSUS_TEXT_FILE.println(" W_CLossZZ: "+W_CLossZZ+" CD_LossZZ: "+CD_LossZZ+" CD_CLossZZ: " + CD_CLossZZ + " CD_s_MeansZZ: "+CD_s_MeansZZ+" CD_s_MaxZZ: "+CD_s_MaxZZ+" LossZZ: "+LossZZ);
//         BLOCK_CONSENSUS_TEXT_FILE.flush();
//         HotResetSimulator();// 重启
//         // 对照组
//         // 初始温度
//         double temperature = initialTemperature;
//         currentSolution_ForSchedule = iterativeSolution;
//         scheduleProcess(true);
//         MESSAGEQUEUETIME_reset();
//         PropagationMain();// 仿真
//         PBFTLog();// 打印
//         double W_CLoss = QueueTimeLoss(QUEUEMESSAGESCHEDULED, MESSAGEQUEUETIME);//排队惩罚
//         double CD_Loss = GetCDFromConsensusTimeDistribution();//预测时间大小代价
//         double CD_CLoss = LossConsensusTimeDistribution();//预测时间差距惩罚
//         double CD_s_Means = calculateConsensusTimeAverage();// 仿真的共识时间平均值
//         int CD_s_Max = calculateConsensusTimeMax();// 仿真的共识时间平均值
//         double BestLoss =  CD_Loss * CD_CLoss;
//         double currentEnergy = BestLoss;
//         HotResetSimulator();// 重启
//         // 更新图表
//         RealTimeLossLineChart.updateChart(currentEnergy, currentEnergy, EnergyZZ);
//         RealTimeMultiLossLineChart.updateChart(W_CLoss, CD_Loss, CD_CLoss, CD_s_Means, CD_s_Max);
//
//
//
//
//         for (int i = 0; i < maxIterations; i++) {
//             // 生成新解：在当前解附近随机产生一个新解
//             // TODO 优先级作为solution
//             // TODO SlotDuration也作为solution
//
//             currentSolution_ForSchedule = iterativeSolution.nextSolution();
//             scheduleProcess(true);// QUEUEMESSAGESCHEDULED
//
//             // 如果新解比当前解好，则直接接受新解
//             // TODO Loss的相反数就是Energy
//             PropagationMain();// 仿真// MESSAGEQUEUETIME
//             PBFTLog();// 打印
//             W_CLoss = QueueTimeLoss(QUEUEMESSAGESCHEDULED, MESSAGEQUEUETIME);//排队惩罚
//             CD_Loss = GetCDFromConsensusTimeDistribution();//预测时间大小代价
//             CD_CLoss = LossConsensusTimeDistribution();//预测时间差距惩罚
//             CD_s_Means = calculateConsensusTimeAverage();// 仿真的共识时间平均值
//             CD_s_Max = calculateConsensusTimeMax();// 仿真的共识时间平均值
//             double newLoss =  CD_Loss * CD_CLoss;
//             HotResetSimulator();// 重启
//             double newEnergy = newLoss;
//
//             if (newEnergy < currentEnergy) {
//                 currentEnergy = newEnergy;
//                 iterativeSolution = currentSolution_ForSchedule;
//                 System.out.println("Accept New Solution");
//             } else {
//                 // 如果新解比当前解差，以一定概率接受该解 差值的相反数，温度越低接受新解的概率越低
//                 double acceptanceProbability = Math.exp((currentEnergy - newEnergy) / temperature);
//                 if (acceptanceProbability > random.nextDouble()) {
//                     iterativeSolution = currentSolution_ForSchedule;
//                     currentEnergy = newEnergy;
//                     System.out.println("Accept New Solution");
//                 }
//             }
//
//             // 更新图表
//             RealTimeLossLineChart.updateChart(newEnergy, currentEnergy, EnergyZZ);
//             RealTimeMultiLossLineChart.updateChart(W_CLoss, CD_Loss, CD_CLoss, CD_s_Means, CD_s_Max);
//
//             // 更新最佳解
//             if (newLoss < BestLoss) {
//                 bestSolution = iterativeSolution;
//             }
//
//             // 降温
//             temperature *= coolingRate;
//         }
//
//         return bestSolution;
//     }
//
//     // public static void main(String[] args) {
//     //     double initialTemperature = 10000;    // 初始温度
//     //     double coolingRate = 0.98;            // 降温速率
//     //     int maxIterations = 1000;             // 最大迭代次数
//     //
//     //     // 运行模拟退火算法
//     //     solution bestSolution = simulatedAnnealing(initialTemperature, coolingRate, maxIterations);
//     //
//     //     System.out.println("Best solution found: x = " + bestSolution);
//     //     System.out.println("Objective function value at best solution: f(x) = " + objectiveFunction(bestSolution));
//     // }
// }
