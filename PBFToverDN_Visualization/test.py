import matplotlib.pyplot as plt
import numpy as np
import matplotlib
matplotlib.use('TkAgg')  # 需要GUI支持的后端，确保已安装Tkinter
x = np.linspace(0, 10, 100)
y1 = np.sin(x)
y2 = np.cos(x)
y3 = x**2
fig, axs = plt.subplots(1, 3, sharex=True, sharey=True, figsize=(8, 12))
axs[0].plot(x, y1, 'r-')  # 红色实线
axs[0].set_title('Sine Function')

axs[1].plot(x, y2, 'g--')  # 绿色虚线
axs[1].set_title('Cosine Function')

axs[2].plot(x, y3, 'b-.')  # 蓝色点划线
axs[2].set_title('Quadratic Function')
axs[0].set_ylabel('y')  # 设置横坐标名称
for ax in axs:
    ax.set_xlabel('x')  # 设置纵坐标名称
fig.suptitle('The Block Consensus Time is affected by the number of nodes(DN)', fontsize=16)  # 设置大标题和字体大小
# fig.tight_layout(pad=3.0)  # 自动调整子图参数
fig.subplots_adjust(top=0.95)  # 调整上边距以适应大标题
plt.show(block=True)
