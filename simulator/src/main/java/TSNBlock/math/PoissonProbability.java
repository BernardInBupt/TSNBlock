package TSNBlock.math;

import static TSNBlock.settings.SimulationConfiguration.Lambda;
import static TSNBlock.settings.SimulationConfiguration.SlotDuration;

public class PoissonProbability {
    public static void main(String[] args) {
        double lambda = Lambda; // 服务速率 λ，每秒平均完成的服务次数
        double t = SlotDuration; // 时间段 (5 秒)

        // 计算泊松分布的概率 P(N(t) = k)
        for (int k = 0; k < 300; k++) {
            double probability = poissonProbability(lambda, k, t);
            System.out.printf("在 %.1f 秒内完成 %d 次服务的概率为: %.12f%n", t, k, probability);
        }
    }

    // lambda是服务率，k是完成次数，t是时间间隔
    public static double poissonProbability(double lambda, int k, double t) {
        if (lambda <= 0 || t <= 0 || k < 0) {
            throw new IllegalArgumentException("Invalid input: lambda and t must be > 0, k must be >= 0.");
        }
        double lambdaT = lambda * t; // λ * t 的计算

        // 使用对数计算避免溢出
        double logProbability = k * Math.log(lambdaT) - lambdaT - logFactorial(k);
        double probability = Math.exp(logProbability);

        // 确保概率在 [0, 1] 范围内
        return Math.max(0, Math.min(1, probability));
    }

    // 使用对数计算阶乘的值
    private static double logFactorial(int n) {
        if (n == 0 || n == 1) return 0.0; // log(1) = 0
        double logFact = 0.0;
        for (int i = 2; i <= n; i++) {
            logFact += Math.log(i); // 累加 log(i)
        }
        return logFact;
    }
}
