import numpy as np
import matplotlib
matplotlib.use('TkAgg')  # 需要GUI支持的后端，确保已安装Tkinter
import matplotlib.pyplot as plt
# 数据
NumberList = np.arange(10, 101, 1)
file_path2 = 'mnt/data/BERetransmission1.txt'
consensus_time_Pre = [];
with open(file_path2, 'r') as file:
    consensus_time_Pre_temp = [];
    consensus_time_Pre_tempSize = 0;
    for line in file:
        if line.startswith("ReSend Rate: "):
            consensus_time_Pre_temp.append(float(line.strip().split(':')[1]))
            consensus_time_Pre_tempSize = consensus_time_Pre_tempSize + 1
            if consensus_time_Pre_tempSize == 10:
                consensus_time_Pre.append(np.mean(consensus_time_Pre_temp)*100)
                consensus_time_Pre_temp.clear()
                consensus_time_Pre_tempSize = 0
plt.plot(NumberList, consensus_time_Pre, color='red', marker='None', linestyle='-', linewidth=2, markersize=5, label='BE Traditional')
file_path2 = 'mnt/data/DNRetransmission1.txt'
consensus_time_Pre = [];
with open(file_path2, 'r') as file:
    consensus_time_Pre_temp = [];
    consensus_time_Pre_tempSize = 0;
    for line in file:
        if line.startswith("ReSend Rate: "):
            consensus_time_Pre_temp.append(float(line.strip().split(':')[1]))
            consensus_time_Pre_tempSize = consensus_time_Pre_tempSize + 1
            if consensus_time_Pre_tempSize == 10:
                consensus_time_Pre.append(np.mean(consensus_time_Pre_temp)*100)
                consensus_time_Pre_temp.clear()
                consensus_time_Pre_tempSize = 0
plt.plot(NumberList, consensus_time_Pre, color='blue', marker='None', linestyle='-', linewidth=2, markersize=5, label='CQF DN')
file_path2 = 'mnt/data/DNSRetransmission1.txt'
consensus_time_Pre = [];
with open(file_path2, 'r') as file:
    consensus_time_Pre_temp = [];
    consensus_time_Pre_tempSize = 0;
    for line in file:
        if line.startswith("ReSend Rate: "):
            consensus_time_Pre_temp.append(float(line.strip().split(':')[1]))
            consensus_time_Pre_tempSize = consensus_time_Pre_tempSize + 1
            if consensus_time_Pre_tempSize == 10:
                consensus_time_Pre.append(np.mean(consensus_time_Pre_temp)*100)
                consensus_time_Pre_temp.clear()
                consensus_time_Pre_tempSize = 0
plt.plot(NumberList, consensus_time_Pre, color='green', marker='None', linestyle='-', linewidth=2, markersize=5, label='STA-PBS')
plt.legend(loc=2)
plt.title('Retransmission Rate of Block Consensus Process under Different Systems')
plt.ylabel('Retransmission Rate(%)')
plt.xlabel('Node Number in Network')
# 显示图表
plt.grid(True)
plt.show(block=True)

# plt.figure(figsize=(14, 7))
# plt.bar(values, counts, width=100)  # 设置条形宽度以提高可读性
# plt.title('Distribution of Consensus Times from File')
# plt.xlabel('Consensus Time')...................................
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


