package TSNBlock.math.HeuristicAlgorithms;

import TSNBlock.math.RealTimeLossLineChart;

import java.util.*;

import static TSNBlock.math.ScheduleAlgorithms.SMR3SchedulingNoQueue.PreDictTime;
import static TSNBlock.node.node.DNNetDev.ConsumeTime;
import static TSNBlock.node.node.ElectEnd.BlockConsensus;
import static TSNBlock.node.task.Scheduled_End_RTT_ReTrans_Detect.RetransRate;
import static TSNBlock.simulator.Main.*;
import static TSNBlock.math.HeuristicAlgorithms.solution.currentSolution_ForSchedule;

public class SimulatedAnnealing {
    public static solution bestSolution;
    public static solution iterativeSolution;
	public static double ExpLoss = -1;

    // 函数f(x) = x^2 作为我们要最小化的目标函数
    public static double objectiveFunction(double x) {
        return x * x;
    }

    // 退火算法主函数
    public static solution simulatedAnnealing(double initialTemperature, double coolingRate, int maxIterations) {
        Random random = new Random();

        // 初始化当前解（随机生成一个初始解）
        iterativeSolution = new solution();
        bestSolution = iterativeSolution;

        // // 选出优先级高的数据包
        // List<messageFlow> HighPriorityMessageList = selectHighPriorityPackets();
        // List<messageFlow> TempMessageList = experimentSolution.MessageList;
        // // 遍历 TempMessageList，将不在 HighPriorityMessageList 中的元素添加到结果列表中
        // for (messageFlow message : TempMessageList) {
        //     if (!HighPriorityMessageList.contains(message)) {
        //         HighPriorityMessageList.add(message);
        //     }
        // }
        // experimentSolution.MessageList = HighPriorityMessageList;
        // 初始温度
		double temperature = initialTemperature;
		double BestLoss = -1;
		double currentEnergy = -1;

		currentSolution_ForSchedule = iterativeSolution;
		for (int i = 0; i < maxIterations; i++) {
			long STARTTIME = System.currentTimeMillis();
			scheduleProcess(false);
			PropagationMain();// 仿真
			PBFTLog();// 打印
			System.out.println("RetransRate:"+RetransRate());
			int CD_c = PreDictTime;//置信时间 完成scheduleProcess()后，该值会更新
			int CD_s_Means = calculateConsensusTimeAverage();// 仿真的共识时间平均值
			int CD_s_Max = calculateConsensusTimeMax();// 仿真的共识时间最大值
			double newLoss = CD_c + CD_s_Means;
			double newEnergy = newLoss;// 两者一样，为了方便阅读
			if(ExpLoss==-1){
				ExpLoss = newEnergy;
			}else{
				if(BestLoss==-1&currentEnergy==-1){
					// 初始化
					currentEnergy = newEnergy;
					BestLoss =  newLoss;

				}else{
					// 如果新解比当前解好，接收新解
					if (newEnergy < currentEnergy) {
						currentEnergy = newEnergy;
						iterativeSolution = currentSolution_ForSchedule;
						System.out.println("Accept New Solution");
					} else {
						// 如果新解比当前解差，以一定概率接受该解 差值的相反数，温度越低接受新解的概率越低
						double acceptanceProbability = Math.exp((currentEnergy - newEnergy) / temperature);
						if (acceptanceProbability > random.nextDouble()) {
							iterativeSolution = currentSolution_ForSchedule;
							currentEnergy = newEnergy;
							System.out.println("Accept New Solution");
						}
					}
					// 更新最佳解
					if (newLoss < BestLoss) {
						BestLoss = newLoss;
						bestSolution = iterativeSolution;
					}
				}
				// 更新图表
				RealTimeLossLineChart.updateChart(newEnergy, BestLoss, temperature, ExpLoss);
				// 降温
				temperature *= coolingRate;
			}
			currentSolution_ForSchedule = iterativeSolution.nextSolution();// 下一轮迭代重启 当前解等于局部最优解的打乱
			HotResetSimulator();// 必须向next solution,因为重启需要solution来初始化MessageScheduled重启
			long EndTime = System.currentTimeMillis();
			long EpochTime = EndTime-STARTTIME;

			System.out.println("EpochTime:"+EpochTime+ " ConsumeTime:"+ConsumeTime + " "+(double)ConsumeTime/EpochTime);
		}

        return bestSolution;
    }
    // ConsensusTime* Average
    public static int calculateConsensusTimeAverage() {
        long totalConsensusTime = BlockConsensus.values().stream().mapToInt(Integer::intValue).sum();
        // 计算平均值
        return (int) totalConsensusTime / BlockConsensus.size();
    }
    // ConsensusTime* Max
    public static int calculateConsensusTimeMax() {
        return BlockConsensus.values().stream().mapToInt(Integer::intValue).max().orElse(0);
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
