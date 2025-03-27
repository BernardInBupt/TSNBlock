import numpy as np
import matplotlib
matplotlib.use('TkAgg')
import matplotlib.pyplot as plt

# 数据文件路径
file_paths = ['mnt/data/BEBlockConsensus1.txt', 'mnt/data/DNBlockConsensus1_adjusted.txt', 'mnt/data/DNSBlockConsensus1_adjusted.txt']
pre_file_paths = ['mnt/data/DNConsensusPRE1.txt', 'mnt/data/DNSConsensusPRE1.txt']

# 准备图表
fig, axs = plt.subplots(1, 3, sharex=True, sharey=True, figsize=(20, 5))
fig.suptitle('Graph of Block Consensus Time Changes Under Different Systems', fontsize=16)
fig.subplots_adjust(top=0.90)

# 数据
NumberList = np.arange(10, 101, 10)  # Changed step to 10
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
                    if NodeNumber % 10 == 0:  # Only process nodes at 10-step intervals
                        NodeRelateTime[NodeNumber] = {"total": {"Max": -1}, "all_times": []}
                else:
                    if NodeNumber == int(line.strip().split(': ')[1]):
                        pass
                    else:
                        if NodeNumber % 10 == 0:  # Only process nodes at 10-step intervals
                            key_len = len(NodeRelateTime[NodeNumber].keys()) - 1  # Subtract 1 for "total" key
                            for epoch in range(1, key_len):
                                NodeRelateTime[NodeNumber]["all_times"].extend(NodeRelateTime[NodeNumber][epoch]["consensus_times"])
                            NodeRelateTime[NodeNumber]["total"]["Max"] = np.max(NodeRelateTime[NodeNumber]["all_times"])

                        NodeNumber = int(line.strip().split(': ')[1])
                        if NodeNumber % 10 == 0:  # Only process nodes at 10-step intervals
                            NodeRelateTime[NodeNumber] = {"total": {"Max": -1}, "all_times": []}
            else:
                if line.startswith('NodeNumber: '):
                    Epoch = int(line.split('Epoch: ')[1].split('Block')[0].strip())
                    if NodeNumber % 10 == 0:  # Only process nodes at 10-step intervals
                        if Epoch in NodeRelateTime[NodeNumber].keys():
                            NodeRelateTime[NodeNumber][Epoch]["consensus_times"].append(int(line.strip().split(': ')[3]))
                        else:
                            NodeRelateTime[NodeNumber][Epoch] = {"consensus_times": []}

    # Process last node if it's at a 10-step interval
    if NodeNumber % 10 == 0:
        key_len = len(NodeRelateTime[NodeNumber].keys()) - 1  # Subtract 1 for "total" key
        for epoch in range(1, key_len):
            NodeRelateTime[NodeNumber]["all_times"].extend(NodeRelateTime[NodeNumber][epoch]["consensus_times"])
        NodeRelateTime[NodeNumber]["total"]["Max"] = np.max(NodeRelateTime[NodeNumber]["all_times"])

    MaxList = []
    AllTimesList = []
    for node_number in range(10, 101, 10):
        MaxList.append(NodeRelateTime[node_number]["total"]["Max"])
        AllTimesList.append(NodeRelateTime[node_number]["all_times"])
    
    return MaxList, AllTimesList

def process_pre_file(file_path):
    consensus_time_Pre = []
    node_data = {i: [] for i in range(10, 101, 10)}  # Initialize data for all nodes
    with open(file_path, 'r') as file:
        consensus_time_Pre_temp = []
        current_node = 10
        for line in file:
            if line.startswith("Block consensus Time Predicted:"):
                consensus_time_Pre_temp.append(int(line.strip().split(':')[1]))
                if len(consensus_time_Pre_temp) == 30:
                    if current_node <= 100 and current_node%10 == 0:
                        node_data[current_node].extend(consensus_time_Pre_temp)
                    current_node += 1
                    consensus_time_Pre_temp.clear()

    # Calculate max values for each node
    CD = []
    for node in range(10, 101, 10):
        if node_data[node]:  # If we have data for this node
            CD.append(np.mean(node_data[node]))
        else:
            CD.append(0)  # Or some other default value
            
    return CD, node_data

# 处理文件并绘制图表
titles = ['(a)BE Traditional', '(b)CQF DN', '(c)STA-PBS']
colors = ['blue', 'black']
linestyles = ['-', '-']
labels = ['Max', 'CD']

for i, file_path in enumerate(file_paths):
    MaxList, AllTimesList = process_file(file_path)
    
    # 绘制小提琴图
    violin_parts = axs[i].violinplot(AllTimesList, positions=NumberList, widths=10)
    for pc in violin_parts['bodies']:
        pc.set_facecolor('lightgray')
        pc.set_alpha(0.7)
    
    # 绘制最大值曲线
    axs[i].plot(NumberList, MaxList, color=colors[0], linestyle=linestyles[0], linewidth=2, markersize=5,
                label=labels[0])

    if i > 0:  # DN and BSonDN have CD data
        consensus_time_Pre, _ = process_pre_file(pre_file_paths[i - 1])
        axs[i].plot(NumberList, consensus_time_Pre, color=colors[1], linestyle=linestyles[1], linewidth=2, markersize=5,
                    label=labels[1])

    axs[i].set_title(titles[i])
    axs[i].set_xlabel('Node Number in Network')
    axs[i].grid(True)
    axs[i].legend(loc=2)
    axs[i].set_xticks(NumberList)

axs[0].set_ylabel('Block Consensus Time(μs)')
axs[0].ticklabel_format(style='sci', axis='y', scilimits=(0, 0))

plt.show(block = True)
