package TSNBlock.node.traffic;

import java.util.Random;

import static TSNBlock.settings.SimulationConfiguration.*;

/**
 * 非齐次泊松流的公共强度模型。
 * 当前模型为“均匀基础流量 + 单高斯峰值”：前 10min 近似平稳，30min 达峰，50min 回落。
 */
public final class PoissonTrafficProfile {
    private static final long SIMULATION_SECOND = 1000L * TIMECONSTANT;

    private PoissonTrafficProfile() {
    }

    public static double lambdaAt(long time, double rateScale) {
        long positiveTime = Math.max(0L, time);
        double distanceToPeak = positiveTime - BACKGROUND_TRAFFIC_PEAK_TIME;
        double sigma = Math.max(1.0, BACKGROUND_TRAFFIC_GAUSSIAN_SIGMA_TIME);
        double gaussian = Math.exp(-0.5 * Math.pow(distanceToPeak / sigma, 2.0));
        return rateScale * (BACKGROUND_TRAFFIC_BASE_RATE_PER_FLOW
                + BACKGROUND_TRAFFIC_GAUSSIAN_PEAK_RATE_PER_FLOW * gaussian);
    }

    public static long sampleNextArrivalTime(Random random, long currentTime, double rateScale, long endTime) {
        double lambda = lambdaAt(currentTime, rateScale);
        if (lambda <= 0.0) {
            return endTime + 1;
        }
        // 指数分布间隔：配置里的 lambda 是每仿真秒请求数，这里换算到微秒级仿真时间。
        double u = Math.max(1e-12, random.nextDouble());
        long interval = (long) Math.ceil((-Math.log(1.0 - u) * SIMULATION_SECOND) / lambda);
        return currentTime + Math.max(1L, interval);
    }
}
