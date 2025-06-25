import numpy as np
import matplotlib.pyplot as plt
from scipy.stats import expon

# --- 参数设置 ---
# 指数分布的速率参数 (lambda)
# 这是事件在单位时间内发生的平均次数。
# 例如，如果平均服务时间是 10 微秒，那么 lambda = 1 / 10 = 0.1 (单位：每微秒)
lambda_rate = 0.1

# 时间范围 (t)
# 我们将绘制曲线的 x 轴范围。
# 通常选择包含大部分概率的范围。
# 指数分布的期望 (平均值) 是 1/lambda。
mean_value = 1 / lambda_rate
# --- 修正：定义 mean_5_times ---
mean_5_times = mean_value * 5
# --- 修正结束 ---
t = np.linspace(0, mean_5_times, 500) # 生成0到5倍平均值之间的500个点

# --- 计算 PDF 和 CDF ---
# Probability Density Function (概率密度函数)
# f(t; lambda) = lambda * exp(-lambda * t)
pdf = lambda_rate * np.exp(-lambda_rate * t)

# Cumulative Distribution Function (累积分布函数)
# F(t; lambda) = 1 - exp(-lambda * t)
cdf = 1 - np.exp(-lambda_rate * t)

# 或者，可以使用 scipy.stats.expon (更推荐，因为它处理了参数化的细节)
# expon.pdf(t, scale=1/lambda_rate)  # scipy 的 scale 参数是 1/lambda
# expon.cdf(t, scale=1/lambda_rate)


# --- 绘制曲线 ---
plt.figure(figsize=(12, 5))

# 绘制 PDF
plt.subplot(1, 2, 1) # 1行2列的第一个图
plt.plot(t, pdf, label=f'PDF (λ = {lambda_rate})', color='blue')
plt.title('Exponential Distribution PDF')
plt.xlabel('Time (t)')
plt.ylabel('Probability Density')
plt.grid(True, linestyle='--', alpha=0.7)
plt.legend()

# 绘制 CDF
plt.subplot(1, 2, 2) # 1行2列的第二个图
plt.plot(t, cdf, label=f'CDF (λ = {lambda_rate})', color='red')
plt.title('Exponential Distribution CDF')
plt.xlabel('Time (t)')
plt.ylabel('Cumulative Probability')
plt.grid(True, linestyle='--', alpha=0.7)
plt.legend()

plt.tight_layout() # 调整子图布局，防止重叠
plt.show()

print(f"速率参数 (λ): {lambda_rate}")
print(f"理论平均值 (1/λ): {1/lambda_rate}")
