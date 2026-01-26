import pandas as pd
import matplotlib.pyplot as plt
import matplotlib
matplotlib.use('TkAgg')
df = pd.read_csv('data/E3/Retransmission.csv')
# 2. 创建画布
fig, ax1 = plt.subplots(figsize=(10, 6), dpi=100)

# --- 增强版样式调整 ---

# 1. No-Sched: 强化为“基准区域”
# 使用深灰色细虚线，并配合 fill_between 填充下方区域，使其存在感极强但具有透明感
ax1.plot(df['numNodes'], df['Mode1'],
         label='No-Sched', color='#555555', linestyle='--', linewidth=1.5, zorder=1)
ax1.fill_between(df['numNodes'], df['Mode1'], color='gray', alpha=0.1) # 增加背景阴影，一眼就能看到差距

# 2. SHSTA: 蓝色，标准实线
ax1.plot(df['numNodes'], df['Mode2'],
         label='SHSTA', color='#1f77b4', linestyle='-', marker='s', markevery=15, markersize=5, zorder=2)

# 3. RPP-STA: 橙色，点划线
ax1.plot(df['numNodes'], df['Mode3'],
         label='RPP-STA', color='#ff7f0e', linestyle='-.', marker='o', markevery=15, markersize=5, zorder=3)

# 4. RPP-SHSTA: 深红色，加粗实线 (主角)
ax1.plot(df['numNodes'], df['Mode4'],
         label='RPP-SHSTA (Proposed)', color='darkred', linestyle='-', linewidth=2.5,
         marker='^', markevery=15, markersize=8, zorder=4)

# 细节美化
ax1.set_xlabel('Number of Nodes', fontsize=12, fontweight='bold')
ax1.set_ylabel('Loss Value (Normalized)', fontsize=12, fontweight='bold')
# ax1.set_title('Comparison of Retransmission Rate under 4 modes ', fontsize=14, pad=15)

# 网格线设置（更淡一点，不干扰视线）
ax1.grid(True, which='both', linestyle=':', alpha=0.3)

# 图例优化：去掉边框，调整位置
ax1.legend(loc='upper right', frameon=False, fontsize=10)

plt.tight_layout()
plt.show()