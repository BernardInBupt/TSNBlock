import numpy as np
import matplotlib

matplotlib.use('TkAgg')
import matplotlib.pyplot as plt
from scipy.stats import gaussian_kde
import os

# 数据文件路径
file_paths = [os.path.join('mnt', 'data', 'DNBlockConsensus1.txt'),
              os.path.join('mnt', 'data', 'DNSBlockConsensus1.txt')]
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
    Epoch = 0
    print(f"Processing file: {file_path}")

    with open(file_path, 'r') as file:
        for line in file:
            if line.startswith("SimulatedSendMes NodeNumber: "):
                if NodeNumber == 0:
                    NodeNumber = int(line.strip().split(': ')[1])
                    Epoch = 1
                    NodeRelateTime[NodeNumber] = []
                else:
                    if NodeNumber == int(line.strip().split(': ')[1]): # 还是上一轮
                        Epoch += 1
                    else:
                        NodeNumber = int(line.strip().split(': ')[1])
                        Epoch = 1
                        NodeRelateTime[NodeNumber] = []
            elif line.startswith('NodeNumber: '):
                if Epoch == 1:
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
                    consensus_time_Pre.append(consensus_time_Pre_temp[0]) # 只取第一Epoch
                    consensus_time_Pre_temp.clear()
    return consensus_time_Pre


def plot_heatmap(ax, x_data, y_data, title, max_values):
    # 检查数据是否为空
    if len(x_data) == 0 or len(y_data) == 0:
        print(f"Warning: No data points found for {title}")
        return None

    # 创建2D直方图
    bins_x = np.linspace(min(x_data), max(x_data), 91)  # 节点数从10到100，91个格子
    bins_y = np.linspace(min(y_data), max(y_data), 100)  # 时间维度上100个格子
    hist, xedges, yedges = np.histogram2d(x_data, y_data, bins=[bins_x, bins_y])
    
    # 绘制热力图
    X, Y = np.meshgrid(xedges[:-1], yedges[:-1])
    im = ax.pcolormesh(X, Y, hist.T, cmap='YlOrRd', shading='auto')

    # 绘制最大值线
    node_nums = sorted(max_values.keys())
    max_y = [max_values[n] for n in node_nums]
    ax.plot(node_nums, max_y, color='blue', linestyle='--', linewidth=1, label='Max')

    ax.set_title(title)
    ax.set_xlabel('Number of Nodes')
    ax.set_ylabel('Consensus Time (ms)')
    ax.legend()

    return im


# 处理并绘制数据
for i, (file_path, pre_file_path) in enumerate(zip(file_paths, pre_file_paths)):
    # 处理实际共识时间数据
    NodeRelateTime = process_file(file_path)
    x_data = []
    y_data = []
    max_values = {}  # 存储每个节点数的最大值
    
    # 首先计算每个节点数的最大值
    for node_num in range(10, 101):
        if node_num in NodeRelateTime and NodeRelateTime[node_num]:
            max_values[node_num] = max(NodeRelateTime[node_num])
    
    # 收集所有数据点用于热力图
    for node_num in range(10, 101):
        if node_num in NodeRelateTime and NodeRelateTime[node_num]:
            times = NodeRelateTime[node_num]
            x_data.extend([node_num] * len(times))
            y_data.extend(times)
    
    # 修改绘图函数调用，传入最大值数据
    title = '(a) CQF DN' if i == 0 else '(b) STA-PBS'
    im = plot_heatmap(axs[i], x_data, y_data, title, max_values)
    if im is not None:
        # 添加预测值线
        consensus_time_Pre = process_pre_file(pre_file_path)
        axs[i].plot(NumberList, consensus_time_Pre, color='black', linewidth=1, linestyle='-', label='CD')
        axs[i].legend()

        # 添加颜色条
        plt.colorbar(im, ax=axs[i], label='Point Density')
    axs[0].ticklabel_format(style='sci', axis='y', scilimits=(0, 0))

plt.tight_layout()
plt.show()
