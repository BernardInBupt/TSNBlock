import numpy as np
import matplotlib

matplotlib.use('TkAgg')
import matplotlib.pyplot as plt
from scipy.stats import gaussian_kde
import os

# 数据文件路径
file_paths = [os.path.join('mnt', 'data', 'DNBlockConsensus1_adjusted.txt'),
              os.path.join('mnt', 'data', 'DNSBlockConsensus1_adjusted.txt')]
pre_file_paths = [os.path.join('mnt', 'data', 'DNConsensusPRE1.txt'),
                  os.path.join('mnt', 'data', 'DNSConsensusPRE1.txt')]

# 准备图表
fig, axs = plt.subplots(1, 2, sharex=True, sharey=True, figsize=(16, 6))
fig.suptitle('Comparison Chart of Consensus Time and Bounded Time for Consensus', fontsize=16)
fig.subplots_adjust(top=0.85)

# 数据
NumberList = np.arange(10, 101, 1)


def process_file(file_path):
    NodeRelateTime = {}
    NodeNumber = 0
    print(f"Processing file: {file_path}")

    with open(file_path, 'r') as file:
        for line in file:
            if line.startswith("SimulatedSendMes NodeNumber: "):
                if NodeNumber == 0:
                    NodeNumber = int(line.strip().split(': ')[1])
                    NodeRelateTime[NodeNumber] = []
                else:
                    if NodeNumber == int(line.strip().split(': ')[1]):
                        pass
                    else:
                        NodeNumber = int(line.strip().split(': ')[1])
                        NodeRelateTime[NodeNumber] = []
            elif line.startswith('NodeNumber: '):
                time = int(line.strip().split(': ')[3])
                NodeRelateTime[NodeNumber].append(time)

    return NodeRelateTime


def process_pre_file(file_path):
    consensus_time_Pre = []
    with open(file_path, 'r') as file:
        consensus_time_Pre_temp = []
        for line in file:
            if line.startswith("Block consensus Time Predicted:"):
                consensus_time_Pre_temp.append(int(line.strip().split(':')[1]))
                if len(consensus_time_Pre_temp) == 30:
                    consensus_time_Pre.append(np.mean(consensus_time_Pre_temp))
                    consensus_time_Pre_temp.clear()
    return consensus_time_Pre


def plot_density_and_mean(ax, x_data, y_data, title):
    # 检查数据是否为空
    if len(x_data) == 0 or len(y_data) == 0:
        print(f"Warning: No data points found for {title}")
        return None

    # 计算点密度
    xy = np.vstack([x_data, y_data])
    try:
        kde = gaussian_kde(xy)
        z = kde(xy)
        # 绘制点密度图
        scatter = ax.scatter(x_data, y_data, c=z, s=10, alpha=0.5, cmap='Blues')
    except ValueError:
        print(f"Warning: Not enough data points for density estimation in {title}")
        # 如果密度估计失败，就使用普通散点图
        scatter = ax.scatter(x_data, y_data, s=10, alpha=0.5, color='blue')

    # 计算并绘制均值线
    unique_x = np.unique(x_data)
    mean_y = [np.mean([y for x, y in zip(x_data, y_data) if x == x_val]) for x_val in unique_x]
    ax.plot(unique_x, mean_y, color='red', linewidth=2, label='Max')

    ax.set_title(title)
    ax.set_xlabel('Number of Nodes')
    ax.set_ylabel('Consensus Time (ms)')
    ax.legend()

    return scatter


# 处理并绘制数据
for i, (file_path, pre_file_path) in enumerate(zip(file_paths, pre_file_paths)):
    # 处理实际共识时间数据
    NodeRelateTime = process_file(file_path)
    x_data = []
    y_data = []
    for node_num in range(10, 101):
        if node_num in NodeRelateTime and NodeRelateTime[node_num]:  # 确保有数据
            times = NodeRelateTime[node_num]
            # 如果样本点超过200，随机选择200个
            if len(times) > 200:
                indices = np.random.choice(len(times), 200, replace=False)
                times = [times[i] for i in indices]
            x_data.extend([node_num] * len(times))
            y_data.extend(times)

    if not x_data or not y_data:
        print(f"Warning: No data found in {file_path}")
        continue

    # 绘制点密度图和均值线
    title = '(a) CQF DN' if i == 0 else '(b) STA-PBS'
    scatter = plot_density_and_mean(axs[i], np.array(x_data), np.array(y_data), title)
    if scatter is not None:  # 只有在成功绘制散点图时才添加其他元素
        # 添加预测值线
        consensus_time_Pre = process_pre_file(pre_file_path)
        axs[i].plot(NumberList, consensus_time_Pre, color='Black', linewidth=2, linestyle='-', label='CD')
        axs[i].legend()

        # 添加颜色条
        plt.colorbar(scatter, ax=axs[i], label='Point Density')
    axs[0].ticklabel_format(style='sci', axis='y', scilimits=(0, 0))
plt.tight_layout()
plt.show()
