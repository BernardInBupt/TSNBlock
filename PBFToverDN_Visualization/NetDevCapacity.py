import numpy as np
import matplotlib
matplotlib.use('TkAgg')  # 需要GUI支持的后端，确保已安装Tkinter
import matplotlib.pyplot as plt

# 读取文件中的共识时间数据
file_path = 'mnt/data/DN_100_100_1000S.txt'
with open(file_path, 'r') as file:
    lines = file.readlines()

values = []
counts = []


# 遍历每一行
for line in lines:
    # 去除行尾的换行符
    line = line.strip()
    # 分割键和值
    key, value = line.split(': ')
    # 将键值对添加到字典中
    values.append(int(key))
    counts.append(int(value))

# # 绘制条形图
# plt.figure(figsize=(14, 7))
# plt.bar(values, counts, width=300)  # 设置条形宽度以提高可读性
# plt.title('Distribution of Consensus Times from File')
# plt.xlabel('Consensus Time')
# plt.ylabel('Frequency')
# plt.grid(True, axis='y')
# plt.show()

plt.bar(values, counts)
# 添加标题和标签
plt.title('Bar Chart of Key-Value Pairs')
plt.xlabel('Keys')
plt.ylabel('Values')

# 显示图形
plt.show(block=True)

