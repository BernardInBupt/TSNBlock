package TSNBlock.math;

import java.util.Random;

/**
 * 该类提供了一个方法，用于生成符合指数分布的随机变量。
 * 指数分布常用于建模事件之间的时间间隔。
 */
public class ExponentialProbablility {

	private final Random random; // 用于生成均匀分布随机数的Random实例

	/**
	 * 构造函数。
	 * @param seed 用于初始化随机数生成器的种子。如果需要可重复结果，可以使用固定种子。
	 */
	public ExponentialProbablility(long seed) {
		this.random = new Random(seed);
	}

	/**
	 * 构造函数。使用默认的系统时间作为种子，生成不可重复的随机数序列。
	 */
	public ExponentialProbablility() {
		this.random = new Random();
	}

	/**
	 * 生成一个符合指数分布的随机变量。
	 * 使用逆变换采样方法：X = - (1 / lambda) * ln(1 - U)
	 * 其中 U 是 (0, 1) 区间内的均匀随机数。
	 *
	 * @param lambdaRate 指数分布的速率参数 (λ)。必须大于 0。
	 * 它表示单位时间内事件发生的平均次数。
	 * @return 符合指数分布的随机变量。
	 * @throws IllegalArgumentException 如果 lambdaRate 小于或等于 0。
	 */
	public double generateExponential(double lambdaRate) {
		if (lambdaRate <= 0) {
			throw new IllegalArgumentException("速率参数 (lambdaRate) 必须大于 0。");
		}

		// 生成一个 (0, 1) 范围内的均匀分布随机数。
		// Random.nextDouble() 返回 [0.0, 1.0)
		// 为了避免 ln(0) 的情况，我们需要确保参数不为 0。
		// 如果 nextDouble() 返回 0.0，那么 1.0 - U 会是 1.0，ln(1.0) 是 0。
		// 如果 nextDouble() 返回接近 1.0 的值（但不包括 1.0），那么 1.0 - U 会接近 0，ln 结果会是负无穷大。
		// 通常，为了数值稳定性，我们使用 (0, 1) 区间，但 Java 的 nextDouble() 已经足够。
		// ln(1-U) 这种形式可以有效处理 U 接近 0 的情况。
		double u = random.nextDouble();

		// 避免 u 为 0.0，虽然 Random.nextDouble() 很少返回精确的 0.0，
		// 但为了严谨性，确保 ln(1-u) 参数不会因为 1-u 等于 0 而导致 NaN 或无穷大。
		// 实际上，当 u = 1.0 时 (nextDouble 不会返回 1.0)，1-u 才会是 0。
		// 因此，对于 nextDouble() 返回的 [0.0, 1.0)，1-u 落在 (0.0, 1.0] 之间，ln 是安全的。
		// 但为了确保 U 在 (0, 1) 区间，一些实现可能会稍微调整 U。这里我们使用标准的 1 - U。

		return - (1.0 / lambdaRate) * Math.log(1.0 - u);
	}

	public static void main(String[] args) {
		// 创建一个随机数生成器实例，使用固定种子以便结果可重复
		// 实际应用中通常使用无参构造函数：new ExponentialDistributionRandomVariableGenerator()
		ExponentialProbablility generator =
				new ExponentialProbablility();

		// 根据“平均服务时间为10微秒”设定lambda
		// 平均服务时间 = 1/lambda，所以 lambda = 1 / 平均服务时间
		double lambda = 1.0 / 10.0; // 速率参数 λ = 0.1，表示平均每 10 个单位时间（微秒）发生一次事件 (1/λ = 10)
		int numSamples = 10000; // 总共生成样本数量
		int samplesToPrint = 100; // 要打印的样本数量

		System.out.println("生成 " + numSamples + " 个指数分布随机变量 (λ = " + lambda + ", 单位: 微秒):");
		System.out.println("（仅打印前 " + samplesToPrint + " 个样本）"); // Add this line

		double sumSamples = 0;
		for (int i = 0; i < numSamples; i++) {
			double exponentialValue = generator.generateExponential(lambda);

			// 仅在i小于要打印的样本数量时才进行打印
			if (i < samplesToPrint) {
				System.out.printf("样本 %d: %.4f%n", (i + 1), exponentialValue);
			}
			sumSamples += exponentialValue;
		}

		double theoreticalMean = 1.0 / lambda;
		double empiricalMean = sumSamples / numSamples;
		System.out.println("\n理论平均值 (1/λ): " + theoreticalMean + " 微秒");
		System.out.printf("经验平均值 (基于 %d 个样本): %.4f 微秒%n", numSamples, empiricalMean);

		// 尝试无效的lambdaRate
		try {
			generator.generateExponential(0.0);
		} catch (IllegalArgumentException e) {
			System.out.println("\n错误捕获: " + e.getMessage());
		}
	}
}
