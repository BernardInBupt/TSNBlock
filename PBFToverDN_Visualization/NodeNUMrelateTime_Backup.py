import numpy as np
import matplotlib
matplotlib.use('TkAgg')
import matplotlib.pyplot as plt

# 数据文件路径
file_paths = ['mnt/data/BEBlockConsensus1.txt', 'mnt/data/DNBlockConsensus1.txt', 'mnt/data/DNSBlockConsensus1.txt']
pre_file_paths = ['mnt/data/DNConsensusPRE1.txt', 'mnt/data/DNSConsensusPRE1.txt']

# 准备图表
fig, axs = plt.subplots(1, 3, sharex=True, sharey=True, figsize=(20, 5))
fig.suptitle('Graph of Block Consensus Time Changes Under Different Systems', fontsize=16)
fig.subplots_adjust(top=0.90)

# 数据
NumberList = np.arange(10, 101, 1)
flag = 1


def process_file(file_path):
    NodeRelateTime = {}
    NodeNumber = 0
    Epoch = 0

    with open(file_path, 'r') as file:
        for line in file:
            if line.startswith("SimulatedSendMes NodeNumber: "):
                # 计算频率分布
                if NodeNumber == 0:
                    NodeNumber = int(line.strip().split(': ')[1])
                    NodeRelateTime[NodeNumber] = {"total": {"Max": -1, "Mean": -1, "Min": -1}}
                else:
                    if NodeNumber == int(line.strip().split(': ')[1]):
                        pass
                    else:
                        key_len = len(NodeRelateTime[NodeNumber].keys())
                        for epoch in range(1, key_len):
                            values, counts = np.unique(NodeRelateTime[NodeNumber][epoch]["consensus_times"],
                                                       return_counts=True)
                            NodeRelateTime[NodeNumber][epoch]["value"] = values
                            NodeRelateTime[NodeNumber][epoch]["count"] = counts
                        NodeRelateTime[NodeNumber]["total"]["Max"] = np.mean(
                            [np.max(NodeRelateTime[NodeNumber][epoch]["value"]) for epoch in range(1, key_len)])
                        NodeRelateTime[NodeNumber]["total"]["Mean"] = np.mean(
                            [np.mean(NodeRelateTime[NodeNumber][epoch]["value"]) for epoch in range(1, key_len)])
                        NodeRelateTime[NodeNumber]["total"]["Min"] = np.mean(
                            [np.min(NodeRelateTime[NodeNumber][epoch]["value"]) for epoch in range(1, key_len)])

                        NodeNumber = int(line.strip().split(': ')[1])
                        NodeRelateTime[NodeNumber] = {"total": {"Max": -1, "Mean": -1, "Min": -1}}
            else:
                if line.startswith('NodeNumber: '):
                    Epoch = int(line.split('Epoch: ')[1].split('Block')[0].strip())
                    if Epoch in NodeRelateTime[NodeNumber].keys():
                        NodeRelateTime[NodeNumber][Epoch]["consensus_times"].append(int(line.strip().split(': ')[3]))
                    else:
                        NodeRelateTime[NodeNumber][Epoch]={"consensus_times": [], "value": [], "count": []}
    key_len = len(NodeRelateTime[NodeNumber].keys())
    for epoch in range(1, key_len):
        values, counts = np.unique(NodeRelateTime[NodeNumber][epoch]["consensus_times"],
                                   return_counts=True)
        NodeRelateTime[NodeNumber][epoch]["value"] = values
        NodeRelateTime[NodeNumber][epoch]["count"] = counts
    NodeRelateTime[NodeNumber]["total"]["Max"] = np.mean(
        [np.max(NodeRelateTime[NodeNumber][epoch]["value"]) for epoch in range(1, key_len)])
    NodeRelateTime[NodeNumber]["total"]["Mean"] = np.mean(
        [np.mean(NodeRelateTime[NodeNumber][epoch]["value"]) for epoch in range(1, key_len)])
    NodeRelateTime[NodeNumber]["total"]["Min"] = np.mean(
        [np.min(NodeRelateTime[NodeNumber][epoch]["value"]) for epoch in range(1, key_len)])
    print(NodeNumber)
    for epoch in range(1, key_len):
        print("Max:", np.max(NodeRelateTime[NodeNumber][epoch]["value"]))

    MaxList = []
    MeanList = []
    MinList = []
    for node_number in range(10, 101):
        MaxList.append(NodeRelateTime[node_number]["total"]["Max"])
        MeanList.append(NodeRelateTime[node_number]["total"]["Mean"])
        MinList.append(NodeRelateTime[node_number]["total"]["Min"])
    return MaxList, MeanList, MinList



def process_pre_file(file_path):
    consensus_time_Pre = []
    with open(file_path, 'r') as file:
        consensus_time_Pre_temp = []
        NodeNumber = 0
        Epoch = 0
        for line in file:
            if line.startswith("NodeNumber:"):
                NodeNumber = int(line.split('NodeNumber: ')[1].split('Epoch')[0].strip())
            if line.startswith("Block consensus Time Predicted:"):
                consensus_time_Pre_temp.append(int(line.strip().split(':')[1]))
                if len(consensus_time_Pre_temp) == 30:
                    if(NodeNumber == 100):
                        for pre in consensus_time_Pre_temp:
                            print(pre)
                    consensus_time_Pre.append(np.mean(consensus_time_Pre_temp))
                    consensus_time_Pre_temp.clear()
    return consensus_time_Pre


# 处理文件并绘制图表
titles = ['(a)BE Traditional', '(b)CQF DN', '(c)STA-BS']
colors = ['blue', 'red', 'green', 'black']
linestyles = ['--', '-.', '--', '-']
labels = ['Max', 'Mean', 'Min', 'CD']

for i, file_path in enumerate(file_paths):
    MaxList, MeanList, MinList = process_file(file_path)
    axs[i].plot(NumberList, MaxList, color=colors[0], linestyle=linestyles[0], linewidth=2, markersize=5,
                label=labels[0])
    axs[i].plot(NumberList, MeanList, color=colors[1], linestyle=linestyles[1], linewidth=2, markersize=5,
                label=labels[1])
    axs[i].plot(NumberList, MinList, color=colors[2], linestyle=linestyles[2], linewidth=2, markersize=5,
                label=labels[2])

    if i > 0:  # DN and BSonDN have CC data
        consensus_time_Pre = process_pre_file(pre_file_paths[i - 1])
        axs[i].plot(NumberList, consensus_time_Pre, color=colors[3], linestyle=linestyles[3], linewidth=2, markersize=5,
                    label=labels[3])

    axs[i].set_title(titles[i])
    axs[i].set_xlabel('Node Number in Network')
    axs[i].grid(True)
    axs[i].legend(loc=2)

axs[0].set_ylabel('Block Consensus Time(μs)')
axs[0].ticklabel_format(style='sci', axis='y', scilimits=(0, 0))

plt.show(block = True)
