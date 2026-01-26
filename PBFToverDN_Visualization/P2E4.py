import pandas as pd
import matplotlib.pyplot as plt
import matplotlib
matplotlib.use('TkAgg')

# 1. 读取数据
df = pd.read_csv('data/E4/SIMULATED_ANNEALING.csv')

# 2. 创建画布
fig, ax1 = plt.subplots(figsize=(10, 6))

# 3. 绘制 Loss 曲线 (左轴)
ax1.set_xlabel('Iterations')
ax1.set_ylabel('Loss Value', color='tab:red')
ax1.plot(df['Iteration'], df['NewLoss'], label='SA Iteration Loss', color='salmon', alpha=0.4)
ax1.plot(df['Iteration'], df['BestLoss'], label='SA Best Loss', color='red', linewidth=2)
ax1.plot(df['Iteration'], df['ExpLoss'], label='GR-RPP Loss', color='darkred', linestyle='--')
ax1.tick_params(axis='y', labelcolor='tab:red')

# 4. 绘制温度曲线 (右轴 - 因为温度量级可能与 Loss 不同)
ax2 = ax1.twinx()
ax2.set_ylabel('Temperature', color='tab:blue')
ax2.plot(df['Iteration'], df['Temperature'], label='Temperature', color='blue', linestyle=':')
ax2.tick_params(axis='y', labelcolor='tab:blue')

# 5. 合并图例
fig.tight_layout()
ax1.legend(loc='upper right')
ax2.legend(loc='upper left')

# plt.title('Optimization Comparison between GR-RPP and Simulated Annealing')
plt.grid(True, which='both', linestyle='--', alpha=0.5)
plt.show()