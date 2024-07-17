import numpy as np
import matplotlib
matplotlib.use('TkAgg')  # 需要GUI支持的后端，确保已安装Tkinter
import matplotlib.pyplot as plt
fig, axs = plt.subplots(1, 2, sharex=True, sharey=True, figsize=(16, 4))
fig.suptitle('Comparison Chart of Consensus Time and Bounded Consensus Time', fontsize=16)  # 设置大标题和字体大小
fig.subplots_adjust(top=0.85)  # 调整上边距以适应大标题
# 数据
NumberList = np.arange(10, 101, 1)
# 读取文件中的共识时间数据
file_path = 'mnt/data/DNBlockConsensus1.txt'
NodeRelateTime = {}
NodeNumber = 0;
Epoch = 0
with open(file_path, 'r') as file:
    for line in file:
        if line.startswith("SimulatedSendMes NodeNumber: "):
            # 计算频率分布
            if NodeNumber == 0:
                NodeNumber = int(line.strip().split(': ')[1])
                NodeRelateTime[NodeNumber] = {1: {"consensus_times": [], "value": [], "count": []},
                                              2: {"consensus_times": [], "value": [], "count": []},
                                              3: {"consensus_times": [], "value": [], "count": []},
                                              "total": {"Max": -1, "Mean": -1, "Min": -1}}
                print("NodeNumber" + str(NodeNumber))
            elif Epoch == 3:
                for epoch in range(1, 4):
                    values, counts = np.unique(NodeRelateTime[NodeNumber][epoch]["consensus_times"], return_counts=True)
                    NodeRelateTime[NodeNumber][epoch]["value"] = values
                    NodeRelateTime[NodeNumber][epoch]["count"] = counts
                NodeRelateTime[NodeNumber]["total"]["Max"] = (np.max(NodeRelateTime[NodeNumber][1]["value"])+np.max(NodeRelateTime[NodeNumber][2]["value"])+np.max(NodeRelateTime[NodeNumber][3]["value"]))/3
                NodeRelateTime[NodeNumber]["total"]["Mean"] = (np.mean(NodeRelateTime[NodeNumber][1]["value"])+np.mean(NodeRelateTime[NodeNumber][2]["value"])+np.mean(NodeRelateTime[NodeNumber][3]["value"]))/3
                NodeRelateTime[NodeNumber]["total"]["Min"] = (np.min(NodeRelateTime[NodeNumber][1]["value"])+np.min(NodeRelateTime[NodeNumber][2]["value"])+np.min(NodeRelateTime[NodeNumber][3]["value"]))/3

                NodeNumber = int(line.strip().split(': ')[1])
                NodeRelateTime[NodeNumber] = {1:{"consensus_times" : [],"value":[],"count":[]},2:{"consensus_times" : [],"value":[],"count":[]},3:{"consensus_times" : [],"value":[],"count":[]},"total":{"Max":-1,"Mean":-1,"Min":-1}}
                print("NodeNumber" + str(NodeNumber))

        else:
            if line.startswith('NodeNumber: '):
                Epoch = int(line.strip().split(': ')[2][0])
                NodeRelateTime[NodeNumber][Epoch]["consensus_times"].append(int(line.strip().split(': ')[3]))
            else:
                print("Error" + str(line))
    for epoch in range(1, 4):
        values, counts = np.unique(NodeRelateTime[NodeNumber][epoch]["consensus_times"], return_counts=True)
        NodeRelateTime[NodeNumber][epoch]["value"] = values
        NodeRelateTime[NodeNumber][epoch]["count"] = counts
    NodeRelateTime[NodeNumber]["total"]["Max"] = (np.max(NodeRelateTime[NodeNumber][1]["value"])+np.max(NodeRelateTime[NodeNumber][2]["value"])+np.max(NodeRelateTime[NodeNumber][3]["value"]))/3
    NodeRelateTime[NodeNumber]["total"]["Mean"] = (np.mean(NodeRelateTime[NodeNumber][1]["value"])+np.mean(NodeRelateTime[NodeNumber][2]["value"])+np.mean(NodeRelateTime[NodeNumber][3]["value"]))/3
    NodeRelateTime[NodeNumber]["total"]["Min"] = (np.min(NodeRelateTime[NodeNumber][1]["value"])+np.min(NodeRelateTime[NodeNumber][2]["value"])+np.min(NodeRelateTime[NodeNumber][3]["value"]))/3
MaxList = []
MeanList = []
MinList = []
for node_number in range(10, 101):
    MaxList.append(NodeRelateTime[node_number]["total"]["Max"])
    MeanList.append(NodeRelateTime[node_number]["total"]["Mean"])
    MinList.append(NodeRelateTime[node_number]["total"]["Min"])
file_path2 = 'mnt/data/DNConsensusPRE1.txt'
consensus_time_Pre = [];
with open(file_path2, 'r') as file:
    consensus_time_Pre_temp = [];
    consensus_time_Pre_tempSize = 0;
    for line in file:
        if line.startswith("Block consensus Time Predicted:"):
            consensus_time_Pre_temp.append(int(line.strip().split(':')[1]))
            consensus_time_Pre_tempSize = consensus_time_Pre_tempSize + 1
            if consensus_time_Pre_tempSize == 3:
                consensus_time_Pre.append(np.mean(consensus_time_Pre_temp))
                consensus_time_Pre_temp.clear()
                consensus_time_Pre_tempSize = 0
axs[0].plot(NumberList, MaxList, color='blue', marker='None', linestyle='-.', linewidth=2, markersize=3, label='Block Consensus Time')
axs[0].plot(NumberList, consensus_time_Pre, color='black', marker='None', linestyle='-', linewidth=2, markersize=3, label='CC')
axs[0].set_ylabel('Time(\u03bcs)')
axs[0].set_xlabel('Node Number in Network')
axs[0].set_title('(a)DN')
axs[0].ticklabel_format(style='sci', axis='y', scilimits=(0,0))
axs[0].grid(True)
axs[0].legend(loc=2)

# 读取文件中的共识时间数据
file_path = 'mnt/data/DNSBlockConsensus1.txt'
NodeRelateTime = {}
NodeNumber = 0;
Epoch = 0
with open(file_path, 'r') as file:
    for line in file:
        if line.startswith("SimulatedSendMes NodeNumber: "):
            # 计算频率分布
            if NodeNumber == 0:
                NodeNumber = int(line.strip().split(': ')[1])
                NodeRelateTime[NodeNumber] = {1: {"consensus_times": [], "value": [], "count": []},
                                              2: {"consensus_times": [], "value": [], "count": []},
                                              3: {"consensus_times": [], "value": [], "count": []},
                                              "total": {"Max": -1, "Mean": -1, "Min": -1}}
                print("NodeNumber" + str(NodeNumber))
            elif Epoch == 3:
                for epoch in range(1, 4):
                    values, counts = np.unique(NodeRelateTime[NodeNumber][epoch]["consensus_times"], return_counts=True)
                    NodeRelateTime[NodeNumber][epoch]["value"] = values
                    NodeRelateTime[NodeNumber][epoch]["count"] = counts
                NodeRelateTime[NodeNumber]["total"]["Max"] = (np.max(NodeRelateTime[NodeNumber][1]["value"])+np.max(NodeRelateTime[NodeNumber][2]["value"])+np.max(NodeRelateTime[NodeNumber][3]["value"]))/3
                NodeRelateTime[NodeNumber]["total"]["Mean"] = (np.mean(NodeRelateTime[NodeNumber][1]["value"])+np.mean(NodeRelateTime[NodeNumber][2]["value"])+np.mean(NodeRelateTime[NodeNumber][3]["value"]))/3
                NodeRelateTime[NodeNumber]["total"]["Min"] = (np.min(NodeRelateTime[NodeNumber][1]["value"])+np.min(NodeRelateTime[NodeNumber][2]["value"])+np.min(NodeRelateTime[NodeNumber][3]["value"]))/3

                NodeNumber = int(line.strip().split(': ')[1])
                NodeRelateTime[NodeNumber] = {1:{"consensus_times" : [],"value":[],"count":[]},2:{"consensus_times" : [],"value":[],"count":[]},3:{"consensus_times" : [],"value":[],"count":[]},"total":{"Max":-1,"Mean":-1,"Min":-1}}
                print("NodeNumber" + str(NodeNumber))

        else:
            if line.startswith('NodeNumber: '):
                Epoch = int(line.strip().split(': ')[2][0])
                NodeRelateTime[NodeNumber][Epoch]["consensus_times"].append(int(line.strip().split(': ')[3]))
            else:
                print("Error" + str(line))
    for epoch in range(1, 4):
        values, counts = np.unique(NodeRelateTime[NodeNumber][epoch]["consensus_times"], return_counts=True)
        NodeRelateTime[NodeNumber][epoch]["value"] = values
        NodeRelateTime[NodeNumber][epoch]["count"] = counts
    NodeRelateTime[NodeNumber]["total"]["Max"] = (np.max(NodeRelateTime[NodeNumber][1]["value"])+np.max(NodeRelateTime[NodeNumber][2]["value"])+np.max(NodeRelateTime[NodeNumber][3]["value"]))/3
    NodeRelateTime[NodeNumber]["total"]["Mean"] = (np.mean(NodeRelateTime[NodeNumber][1]["value"])+np.mean(NodeRelateTime[NodeNumber][2]["value"])+np.mean(NodeRelateTime[NodeNumber][3]["value"]))/3
    NodeRelateTime[NodeNumber]["total"]["Min"] = (np.min(NodeRelateTime[NodeNumber][1]["value"])+np.min(NodeRelateTime[NodeNumber][2]["value"])+np.min(NodeRelateTime[NodeNumber][3]["value"]))/3
MaxList = []
MeanList = []
MinList = []
for node_number in range(10, 101):
    MaxList.append(NodeRelateTime[node_number]["total"]["Max"])
    MeanList.append(NodeRelateTime[node_number]["total"]["Mean"])
    MinList.append(NodeRelateTime[node_number]["total"]["Min"])

file_path2 = 'mnt/data/DNSConsensusPRE1.txt'
consensus_time_Pre = [];
with open(file_path2, 'r') as file:
    consensus_time_Pre_temp = [];
    consensus_time_Pre_tempSize = 0;
    for line in file:
        if line.startswith("Block consensus Time Predicted:"):
            consensus_time_Pre_temp.append(int(line.strip().split(':')[1]))
            consensus_time_Pre_tempSize = consensus_time_Pre_tempSize + 1
            if consensus_time_Pre_tempSize == 3:
                consensus_time_Pre.append(np.mean(consensus_time_Pre_temp))
                consensus_time_Pre_temp.clear()
                consensus_time_Pre_tempSize = 0
axs[1].plot(NumberList, MaxList, color='blue', marker='None', linestyle='-.', linewidth=2, markersize=3, label='Block Consensus Time')
axs[1].plot(NumberList, consensus_time_Pre, color='black', marker='None', linestyle='-', linewidth=2, markersize=3, label='CC')
axs[1].set_title('(b)BSonDN')
axs[1].set_xlabel('Node Number in Network')
axs[1].grid(True)
axs[1].legend(loc=2)
# 显示图表
plt.show(block=True)

# plt.figure(figsize=(14, 7))
# plt.bar(values, counts, width=100)  # 设置条形宽度以提高可读性
# plt.title('Distribution of Consensus Times from File')
# plt.xlabel('Consensus Time')
# plt.ylabel('Frequency')
# plt.grid(True, axis='y')
# plt.show()


# # 解析数据
# # consensus_times = [int(line.strip().split(': ')[1]) for line in data if line.startswith('Consensus Time')]
# consensus_times = [int(line.strip().split(': ')[1]) for line in data if line.startswith('Block Consensus Time')]
#
# # 计算频率分布
# values, counts = np.unique(consensus_times, return_counts=True)
# print(values)
# print(counts)
# # 绘制条形图
# plt.figure(figsize=(14, 7))
# plt.bar(values, counts, width=100)  # 设置条形宽度以提高可读性
# plt.title('Distribution of Consensus Times from File')
# plt.xlabel('Consensus Time')
# plt.ylabel('Frequency')
# plt.grid(True, axis='y')
# plt.show()


