// package simblock.math.HeuristicAlgorithms;
//
// import simblock.node.node.End;
//
// import java.util.ArrayList;
// import java.util.Collections;
// import java.util.List;
// import java.util.Random;
//
// import static simblock.math.AlgorithmTimePrediction.QueueingLengthPrediction.QUEUEMESSAGESCHEDULED;
// import static simblock.math.RealTimeLineChart.updateChart;
// import static simblock.node.node.Node.NODE_MAP;
// import static simblock.settings.SimulationConfiguration.L;
// import static simblock.settings.SimulationConfiguration.SHUFFLERATIO;
// import static simblock.simulator.Main.*;
// import static simblock.simulator.Simulator.SIMULATED_ENDS;
//
// public class SimulatedGeneticAnnealing {
//     public static solution bestSolution;
//     public static solution currentSolution;
//     public static solution newSolution;
//     // 参数定义
//     private static final int POPULATION_SIZE = 100;  // 种群大小
//     private static final int GENE_LENGTH = 5;  // 每个基因的长度（5位二进制表示）
//     private static final double MUTATION_RATE = 0.01;  // 突变率
//     private static final double CROSSOVER_RATE = 0.7;  // 交叉率
//     private static final int MAX_GENERATIONS = 1000;  // 最大代数
//     private static final double INITIAL_TEMP = 1000;  // 初始温度
//     private static final double COOLING_RATE = 0.995;  // 温度衰减率
//
//     private static Random random = new Random();
//
//     public static class messageFlow{
//         public int FromNodeId;
//         public int ToNodeId;
//         public int Phase;
//         public messageFlow(int fromNodeId, int toNodeId, int phase) {
//             this.FromNodeId = fromNodeId;
//             this.ToNodeId = toNodeId;
//             this.Phase = phase;
//         }
//         // 重写 equals 方法
//         @Override
//         public boolean equals(Object obj) {
//             if (this == obj) return true;
//             if (obj == null || getClass() != obj.getClass()) return false;
//             messageFlow MESSAGEFLOW = (messageFlow) obj;
//             return Phase == MESSAGEFLOW.Phase && (FromNodeId == MESSAGEFLOW.FromNodeId) && (ToNodeId == MESSAGEFLOW.ToNodeId);
//         }
//         // 自定义深拷贝方法
//         public messageFlow deepCopy() {
//             return new messageFlow(this.FromNodeId, this.ToNodeId, this.Phase);
//         }
//         // 重写 toString 方法
//         @Override
//         public String toString() {
//             return  FromNodeId +
//                     ":" + ToNodeId +
//                     ":" + Phase ;
//         }
//     }
//     // 函数f(x) = x^2 作为我们要最小化的目标函数
//     public static double objectiveFunction(double x) {
//         return x * x;
//     }
//
//     public static class solution{
//         // TODO 相同的对象
//
//         public List<messageFlow> MessageList = new ArrayList<>();// 消息调度优先级
//         public solution() {
//             for (End neighbor: NODE_MAP.get(1).getRoutingTable().getPeers()) {
//                 this.MessageList.add(new messageFlow(L, neighbor.getNodeID(), 1));
//             }
//             for (End from: NODE_MAP.get(1).getRoutingTable().getPeers()) {
//                 for (End to: SIMULATED_ENDS) {
//                     this.MessageList.add(new messageFlow(from.getNodeID(), to.getNodeID(), 2));
//                 }
//             }
//             for (End from: SIMULATED_ENDS) {
//                 for (End to: SIMULATED_ENDS) {
//                     this.MessageList.add(new messageFlow(from.getNodeID(), to.getNodeID(), 3));
//                 }
//             }
//             Collections.shuffle(this.MessageList);
//         }
//         public solution(List<messageFlow> sMessageList) {// 进行一定程度的打乱
//             this.MessageList = partialShuffleWithRandomSelection(sMessageList , SHUFFLERATIO);
//
//         }
//         public solution nextSolution() {
//             List<messageFlow> deepCopiedList = new ArrayList<>();
//             for (messageFlow MESSAGEFLOW : this.MessageList) {
//                 deepCopiedList.add(MESSAGEFLOW.deepCopy());
//             }
//             return new solution(deepCopiedList);
//         }
//         public static <T> List<T> partialShuffleWithRandomSelection(List<T> list, double shuffleRatio) {
//             int shuffleCount = (int) (list.size() * shuffleRatio);
//             List<T> retainedPart = new ArrayList<>(list);  // 创建原始列表的副本
//             List<T> shufflePart = new ArrayList<>();
//
//             Random random = new Random();
//
//             // 随机选择元素添加到 shufflePart 并从 retainedPart 中移除
//             for (int i = 0; i < shuffleCount; i++) {
//                 int index = random.nextInt(retainedPart.size());
//                 shufflePart.add(retainedPart.remove(index));
//             }
//
//             // 打乱选择的 一定比例的元素元素
//             Collections.shuffle(shufflePart);
//
//             // 将打乱的元素随机插入到保留部分
//             for (T element : shufflePart) {
//                 int insertPosition = random.nextInt(retainedPart.size() + 1);  // 随机插入位置
//                 retainedPart.add(insertPosition, element);
//             }
//
//             return retainedPart;
//         }
//
//     }
//
//     // 退火算法主函数
//     public static solution simulatedGeneticAnnealing(int maxIterations) {
//         Random random = new Random();
//
//         // 初始化当前解（随机生成一个初始解）
//         currentSolution = new solution(); // 范围 [-50, 50]
//         bestSolution = currentSolution;
//         newSolution = currentSolution;
//
//         // 初始温度
//         double temperature = INITIAL_TEMP;
//         scheduleProcess();
//         MESSAGEQUEUETIME_reset();
//         PropagationMain();
//         double BestLoss = QueueTimeLoss(QUEUEMESSAGESCHEDULED, MESSAGEQUEUETIME);
//         double currentEnergy = BestLoss;
//         // 更新图表
//         // updateChart(currentEnergy);
//
//         for (int i = 0; i < maxIterations; i++) {
//             // 生成新解：在当前解附近随机产生一个新解
//             // TODO 优先级作为solution
//             // TODO SlotDuration也作为solution
//
//             newSolution = currentSolution.nextSolution();
//             scheduleProcess();// QUEUEMESSAGESCHEDULED
//
//             // 如果新解比当前解好，则直接接受新解
//             // TODO Loss的相反数就是Energy
//             PropagationMain();// MESSAGEQUEUETIME
//             double newLoss = QueueTimeLoss(QUEUEMESSAGESCHEDULED, MESSAGEQUEUETIME);
//             double newEnergy = newLoss;
//
//             if (newEnergy < currentEnergy) {
//                 currentEnergy = newEnergy;
//                 currentSolution = newSolution;
//                 System.out.println("Accept New Solution");
//             } else {
//                 // 如果新解比当前解差，以一定概率接受该解 差值的相反数，温度越低接受新解的概率越低
//                 double acceptanceProbability = Math.exp((currentEnergy - newEnergy) / temperature);
//                 if (acceptanceProbability > random.nextDouble()) {
//                     currentSolution = newSolution;
//                     currentEnergy = newEnergy;
//                     System.out.println("Accept New Solution");
//                 }
//             }
//             // 更新图表
//             updateChart(currentEnergy);
//
//             // 更新最佳解
//             if (newLoss < BestLoss) {
//                 bestSolution = currentSolution;
//             }
//
//             // 降温
//             temperature *= COOLING_RATE;
//         }
//
//         return bestSolution;
//     }
//
//     public static void main(String args) {
//         // List<solution> selectedPopulation = new ArrayList<>();
//         // selectedPopulation.add(new solution());
//         // selectedPopulation.add(new solution());
//         // crossover(selectedPopulation);
//         // 初始化种群
//         List<solution> population = initializePopulation();
//
//         // 开始遗传退火迭代
//         for (int generation = 0; generation < MAX_GENERATIONS; generation++) {
//             // 评估适应度
//             List<Double> fitness = evaluateFitness(population);
//
//             // 选择操作
//             List<solution> selectedPopulation = selection(population, fitness);
//
//             // 交叉操作
//             List<solution> offspringPopulation = crossover(selectedPopulation);
//
//             // 突变操作
//             mutation(offspringPopulation);
//
//             // 模拟退火操作
//             simulatedAnnealing(offspringPopulation, fitness);
//
//             // 更新种群
//             population = offspringPopulation;
//
//             // 输出当前代的适应度最好的个体
//             solution bestChromosome = population.get(getBestChromosomeIndex(fitness));
//             System.out.println("Generation: " + generation + " Best Chromosome: " + bestChromosome + " Fitness: " + fitness.get(getBestChromosomeIndex(fitness)));
//         }
//     }
//
//     // 初始化种群
//     private static List<solution> initializePopulation() {
//         List<solution> population = new ArrayList<solution>();
//         for (int i = 0; i < POPULATION_SIZE; i++) {
//             population.add(randomGene());
//         }
//         return population;
//     }
//
//     // 生成随机基因（5位二进制数）
//     private static solution randomGene() {
//         return new solution();
//     }
//
//     // 评估适应度（f(x) = x^2）
//     private static List<Double> evaluateFitness(List<solution> population) {
//         List<Double> fitness = new ArrayList<>();
//         for (solution gene : population) {
//             newSolution = gene;
//             scheduleProcess();// QUEUEMESSAGESCHEDULED
//             PropagationMain();// MESSAGEQUEUETIME
//             double newLoss = QueueTimeLoss(QUEUEMESSAGESCHEDULED, MESSAGEQUEUETIME);
//             fitness.add(newLoss);
//         }
//         return fitness;
//     }
//
//     // 选择操作：轮盘赌选择
//     private static List<solution> selection(List<solution> population, List<Double> fitness) {
//         List<solution> selectedPopulation = new ArrayList<>();
//         double totalFitness = fitness.stream().mapToDouble(Double::doubleValue).sum();
//         // TODO 怎么留存
//         for (int i = 0; i < POPULATION_SIZE; i++) {
//             double randomSelection = random.nextDouble() * totalFitness;
//             double runningSum = 0;
//
//             for (int j = 0; j < population.size(); j++) {
//                 runningSum += fitness.get(j);
//                 if (runningSum >= randomSelection) {
//                     selectedPopulation.add(population.get(j));
//                     break;
//                 }
//             }
//         }
//
//         return selectedPopulation;
//     }
//
//     // 交叉操作：多点交叉
//     private static List<solution> crossover(List<solution> selectedPopulation) {
//         List<solution> offspringPopulation = new ArrayList<>();
//
//         for (int i = 0; i < selectedPopulation.size() / 2; i++) {
//             solution parent1 = selectedPopulation.get(2 * i);
//             solution parent2 = selectedPopulation.get(2 * i + 1);
//
//             if (random.nextDouble() < CROSSOVER_RATE) {
//                 int crossoverPoint = random.nextInt(GENE_LENGTH);
//                 solution offspring1 = new solution();
//                 offspring1.MessageList.clear();
//                 solution offspring2 = new solution();
//                 offspring2.MessageList.clear();
//                 // 获取两个解的 MessageList
//                 // 深拷贝 messageList1 和 messageList2
//                 List<messageFlow> messageList1CopyVER1 = new ArrayList<>();
//                 List<messageFlow> messageList2CopyVER1 = new ArrayList<>();
//                 List<messageFlow> messageList1CopyVER2 = new ArrayList<>();
//                 List<messageFlow> messageList2CopyVER2 = new ArrayList<>();
//
//                 // 深拷贝 solution1.MessageList
//                 for (messageFlow flow : parent1.MessageList) {
//                     messageList1CopyVER1.add(flow.deepCopy());  // 调用 messageFlow 类中的 deepCopy 方法
//                     messageList1CopyVER2.add(flow.deepCopy());
//                 }
//
//                 // 深拷贝 solution2.MessageList
//                 for (messageFlow flow : parent2.MessageList) {
//                     messageList2CopyVER1.add(flow.deepCopy());  // 调用 messageFlow 类中的 deepCopy 方法
//                     messageList2CopyVER2.add(flow.deepCopy());
//                 }
//
//                 for (int a = 0; a < parent1.MessageList.size(); a++) {
//                     messageFlow tempFlowVER1 = null;
//                     messageFlow tempFlowVER2 = null;
//
//
//                     // 随机选择一个 flow 来作为 tempFlow
//                     if (random.nextDouble() > 0.5) {
//                         tempFlowVER1 = messageList1CopyVER1.get(0);  // 选择 messageList1Copy 中的第一个元素
//                         tempFlowVER2 = messageList2CopyVER2.get(0);
//                     } else {
//                         tempFlowVER1 = messageList2CopyVER1.get(0);  // 选择 messageList2Copy 中的第一个元素
//                         tempFlowVER2 = messageList1CopyVER2.get(0);
//                     }
//
//                     offspring1.MessageList.add(tempFlowVER1);
//                     offspring2.MessageList.add(tempFlowVER2);
//
//
//                     // 使用 equals 比较字符串并移除符合条件的元素
//                     messageFlow finalTempFlowVER1 = tempFlowVER1;
//                     messageFlow finalTempFlowVER2 = tempFlowVER2;
//                     messageList1CopyVER1.removeIf(flow -> flow.toString().equals(finalTempFlowVER1.toString()));
//                     messageList2CopyVER1.removeIf(flow -> flow.toString().equals(finalTempFlowVER1.toString()));
//                     messageList1CopyVER2.removeIf(flow -> flow.toString().equals(finalTempFlowVER2.toString()));
//                     messageList2CopyVER2.removeIf(flow -> flow.toString().equals(finalTempFlowVER2.toString()));
//                 }
//                 offspringPopulation.add(offspring1);
//                 offspringPopulation.add(offspring2);
//                 System.out.println(offspring1.MessageList);
//                 System.out.println(offspring2.MessageList);
//             } else {
//                 offspringPopulation.add(parent1);
//                 offspringPopulation.add(parent2);
//             }
//         }
//
//         return offspringPopulation;
//     }
//
//     // 突变操作
//     private static void mutation(List<solution> offspringPopulation) {
//         for (int i = 0; i < offspringPopulation.size(); i++) {
//             if (random.nextDouble() < MUTATION_RATE) {
//                 offspringPopulation.set(i, offspringPopulation.get(i).nextSolution());
//             }
//         }
//     }
//
//     // 模拟退火操作
//     private static void simulatedAnnealing(List<solution> offspringPopulation, List<Double> fitness) {
//         double temperature = INITIAL_TEMP;
//         for (int i = 0; i < offspringPopulation.size(); i++) {
//             solution currentGene = offspringPopulation.get(i);
//             double currentFitness = fitness.get(i);
//
//             // 随机选择一个个体进行局部优化
//             solution newGene = randomMutation(currentGene);
//             double newFitness = evaluateFitness(Collections.singletonList(newGene)).get(0);
//
//             // 如果新解更好，接受新解；否则根据温度接受
//             if (newFitness > currentFitness || random.nextDouble() < Math.exp((newFitness - currentFitness) / temperature)) {
//                 offspringPopulation.set(i, newGene);
//                 fitness.set(i, newFitness);
//             }
//         }
//         // 降低温度
//         temperature *= COOLING_RATE;
//     }
//
//     // 随机生成一个新的小幅突变的基因（模拟退火的局部变化）
//     private static solution randomMutation(solution gene) {
//         return gene.nextSolution();
//     }
//
//     // 获取最好的染色体的索引
//     private static int getBestChromosomeIndex(List<Double> fitness) {
//         int bestIndex = 0;
//         double bestFitness = fitness.get(0);
//         for (int i = 1; i < fitness.size(); i++) {
//             if (fitness.get(i) > bestFitness) {
//                 bestFitness = fitness.get(i);
//                 bestIndex = i;
//             }
//         }
//         return bestIndex;
//     }
// }
