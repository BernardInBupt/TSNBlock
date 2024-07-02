import numpy as np
import matplotlib
matplotlib.use('TkAgg')  # 需要GUI支持的后端，确保已安装Tkinter
import matplotlib.pyplot as plt

# 读取文件中的共识时间数据
file_path = 'mnt/data/DN_100_50_1000S_B.txt'
# file_path = 'mnt/data/DN_100_50_1000_B.txt'
with open(file_path, 'r') as file:
    data = file.readlines()

# 解析数据
# consensus_times = [int(line.strip().split(': ')[1]) for line in data if line.startswith('Consensus Time')]
consensus_times = [int(line.strip().split(': ')[1]) for line in data if line.startswith('Block Consensus Time')]

# 计算频率分布
values, counts = np.unique(consensus_times, return_counts=True)
print(values)
print(counts)
# 绘制条形图
plt.figure(figsize=(14, 7))
plt.bar(values, counts, width=100)  # 设置条形宽度以提高可读性
plt.title('Distribution of Consensus Times from File')
plt.xlabel('Consensus Time')
plt.ylabel('Frequency')
plt.grid(True, axis='y')
plt.show(block=True)


