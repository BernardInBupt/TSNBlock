package simblock.math;

public class PoissonProbability {
    public static void main(String[] args) {
        double lambda = 1.0; // 服务速率 λ，每秒平均完成的服务次数
        int k = 3; // 目标事件次数 (3 次服务)
        double t = 5.0; // 时间段 (5 秒)

        // 计算泊松分布的概率 P(N(t) = k)
        double probability = poissonProbability(lambda, k, t);
        System.out.printf("在 %.1f 秒内完成 %d 次服务的概率为: %.6f%n", t, k, probability);
    }
    // lambda是服务率，k是完成次数，t是时间间隔
    public static double poissonProbability(double lambda, int k, double t) {
        double lambdaT = lambda * t; // λ * t 的计算
        return Math.pow(lambdaT, k) * Math.exp(-lambdaT) / factorial(k); // 泊松分布的概率公式
    }

    // 计算阶乘
    public static long factorial(int n) {
        if (n == 0) return 1;
        long fact = 1;
        for (int i = 1; i <= n; i++) {
            fact *= i;
        }
        return fact;
    }
}

