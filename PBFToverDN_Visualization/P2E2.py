import re
import pandas as pd
import matplotlib
matplotlib.use('TkAgg')
import matplotlib.pyplot as plt

# 准备图表
fig, axs = plt.subplots(1, 2, sharex=True, sharey=True, figsize=(20, 5))
# fig.suptitle('Graph of Block Consensus Time Changes Under Different Modes', fontsize=16)
fig.subplots_adjust(top=0.90)
Con_file_paths = 'data/E2/BlockConsensus1.txt'
Pre_file_paths = 'data/E2/ConsensusPRE1.txt'

def parse_blockchain_log(file_path):
    # 用于存储解析后的所有数据
    all_data = []

    # 当前解析状态
    current_node_num = None
    group_counter = {}  # 记录每个 NodeNumber 出现了第几次 (1-4组)

    # 匹配开始标志的正则: SimulatedSendMes NodeNumber: 10
    start_pattern = re.compile(r"SimulatedSendMes NodeNumber:\s*(\d+)")
    # 匹配数据行的正则: NodeNumber: 10Epoch: 1 Height: 40Block Consensus Time: 4402
    data_pattern = re.compile(r"NodeNumber:\s*\d+Epoch:\s*\d+\s*Height:\s*\d+Block Consensus Time:\s*(\d+)")

    with open(file_path, 'r', encoding='utf-8') as f:
        for line in f:
            line = line.strip()
            if not line: continue

            # 检查是否是新组开始
            start_match = start_pattern.search(line)
            if start_match:
                current_node_num = int(start_match.group(1))
                # 记录该节点数是第几次出现，用于区分 Mode1, Mode2, Mode3, Mode4
                group_counter[current_node_num] = group_counter.get(current_node_num, 0) + 1
                continue

            # 提取共识时间数据
            data_match = data_pattern.search(line)
            if data_match and current_node_num is not None:
                consensus_time = int(data_match.group(1))
                all_data.append({
                    'NodeNumber': current_node_num,
                    'Mode': f"Mode{group_counter[current_node_num]}",
                    'ConsensusTime': consensus_time
                })

    return pd.DataFrame(all_data)


# --- 执行解析 ---
df = parse_blockchain_log(Con_file_paths)

# --- 存储方式 1: 原始长表 (适合 Seaborn 绘图) ---
df.to_csv('data/E2/blockchain_data_long.csv', index=False)

# --- 存储方式 2: 按节点数求平均值后分类 (适合你之前的 Matplotlib 绘图) ---
# 计算每个 NodeNumber 下每个 Mode 的平均时间
summary_df = df.groupby(['NodeNumber', 'Mode'])['ConsensusTime'].mean().unstack().reset_index()
summary_df.to_csv('data/E2/Consensus_Summary.csv', index=False)

print("解析完成！统计结果如下：")
print(summary_df.head())
import re
import pandas as pd


def parse_predicted_log(file_path):
    all_data = []
    current_node_num = None
    group_counter = {}

    # 匹配节点数开始：NodeNumber: 10Epoch: 1 start
    start_pattern = re.compile(r"NodeNumber:\s*(\d+)Epoch:")
    # 匹配该组最后一行的预测值：Block consensus Time Predicted:3890
    predict_pattern = re.compile(r"Block consensus Time Predicted:\s*(\d+)")

    with open(file_path, 'r', encoding='utf-8') as f:
        for line in f:
            line = line.strip()
            if not line: continue

            # 1. 识别新的节点组开始
            start_match = start_pattern.search(line)
            if start_match:
                node_num = int(start_match.group(1))
                # 如果节点数变化或者是一组新的开始，更新当前节点
                current_node_num = node_num
                continue

            # 2. 识别 Block 级别的预测时间（每组的最后一行）
            predict_match = predict_pattern.search(line)
            if predict_match and current_node_num is not None:
                predicted_time = int(predict_match.group(1))

                # 确定当前是该 NodeNumber 的第几次出现 (Mode 1, 2, 3, 4)
                group_counter[current_node_num] = group_counter.get(current_node_num, 0) + 1
                mode_idx = group_counter[current_node_num]

                all_data.append({
                    'NodeNumber': current_node_num,
                    'Mode': f"Mode{mode_idx + 1}",
                    'PredictedTime': predicted_time
                })

    # 转换为 DataFrame
    df = pd.DataFrame(all_data)

    # 转换为宽表格式：行是 NodeNumber，列是 Mode1, Mode2...
    summary_df = df.pivot(index='NodeNumber', columns='Mode', values='PredictedTime').reset_index()
    return summary_df


# --- 执行解析 ---
result_df = parse_predicted_log(Pre_file_paths)
result_df.to_csv('data/E2/Predicted_Summary.csv', index=False)
print("解析成功！提取的预测数据如下：")
print(result_df)
# 处理文件并绘制图表
titles = ['RPP-PBFT*', 'RPP-SHSTA']
colors = ['black', 'red']
linestyles = ['-', '-']
labels = ['Mean', 'CD']

Max_df = df.groupby(['NodeNumber', 'Mode'])['ConsensusTime'].mean().unstack().reset_index()


# 绘制小提琴图
# --- 修正后的绘图部分 ---

# 定义一个辅助函数来准备小提琴数据
def prepare_violin_data(data_frame, target_mode, step=5):
    all_nodes = sorted(data_frame['NodeNumber'].unique())
    sampled_nodes = [n for i, n in enumerate(all_nodes) if i % step == 0]

    plot_data = []
    for node in sampled_nodes:
        # 正确筛选数据：获取特定节点、特定模式下的所有共识时间
        subset = data_frame[(data_frame['NodeNumber'] == node) &
                            (data_frame['Mode'] == target_mode)]['ConsensusTime'].values
        if len(subset) > 0:
            plot_data.append(subset)
        else:
            plot_data.append([0])  # 防止空数据报错
    return sampled_nodes, plot_data




# --- 1. 计算比率的辅助函数 ---
def add_ratio_curve(ax, con_df, pre_df, mode_name):
    # 提取实际值的均值
    actual_mean = con_df[con_df['Mode'] == mode_name].groupby('NodeNumber')['Val'].mean()
    # 提取预测值
    pred_vals = pre_df[pre_df['Mode'] == mode_name].set_index('NodeNumber')['Val']

    # 合并数据并计算比率: (预测 - 实际) / 实际
    combined = pd.concat([actual_mean, pred_vals], axis=1, keys=['Actual', 'Predicted']).dropna()
    combined['Ratio'] = (combined['Predicted'] - combined['Actual']) / combined['Actual']

    # 创建次坐标轴绘制比率
    ax_ratio = ax.twinx()
    ax_ratio.plot(combined.index, combined['Ratio'], color='purple', linestyle=':',
                  marker='v', markersize=4, alpha=0.8, label='Over-prediction Ratio')

    # 设置次轴样式
    ax_ratio.set_ylabel('Over-prediction Ratio', color='purple', fontsize=10)
    ax_ratio.tick_params(axis='y', labelcolor='purple')
    # 设置百分比格式
    ax_ratio.yaxis.set_major_formatter(matplotlib.ticker.PercentFormatter(1.0))

    # 将两个轴的图例合并
    return ax_ratio







# 绘制最大值曲线
axs[0].plot(Max_df['NodeNumber'], Max_df['Mode3'], color=colors[0], linestyle=linestyles[0], linewidth=2, markersize=5,
            label=labels[0])
axs[0].plot(result_df['NodeNumber'], result_df['Mode3'], color=colors[1], linestyle=linestyles[1], linewidth=2, markersize=5,
            label=labels[1])
axs[0].set_title(titles[0])
axs[0].set_xlabel('Node Number in Network')
axs[0].grid(True)
axs[0].legend(loc=2)
axs[0].set_xticks(Max_df['NodeNumber'])

axs[0].set_ylabel('Block Consensus Time(μs)')
axs[0].ticklabel_format(axis='y', scilimits=(0, 0))

axs[1].plot(Max_df['NodeNumber'], Max_df['Mode4'], color=colors[0], linestyle=linestyles[0], linewidth=2, markersize=5,
            label=labels[0])
axs[1].plot(result_df['NodeNumber'], result_df['Mode4'], color=colors[1], linestyle=linestyles[1], linewidth=2, markersize=5,
            label=labels[1])
axs[1].set_title(titles[1])
axs[1].set_xlabel('Node Number in Network')
axs[1].grid(True)
axs[1].legend(loc=2)
axs[1].set_xticks(Max_df['NodeNumber'])

axs[1].set_ylabel('Block Consensus Time(μs)')
axs[1].ticklabel_format( axis='y', scilimits=(0, 0))


# --- 修改后的比率辅助函数：计算“预测 > 实际”的样本比例 ---
def add_ratio_curve(ax, con_df, pre_df, mode_name):
    # 1. 筛选出当前模式的所有原始样本
    subset = con_df[con_df['Mode'] == mode_name]

    # 2. 准备预测值字典 {NodeNumber: PredictedValue}
    # 因为 result_df 已经 pivot 过了，直接通过列名提取
    if mode_name in pre_df.columns:
        pred_dict = pre_df.set_index('NodeNumber')[mode_name].to_dict()
    else:
        return None

    # 3. 计算每个 NodeNumber 下的“大出比例”
    results = []
    for node, group in subset.groupby('NodeNumber'):
        if node in pred_dict:
            predicted_val = pred_dict[node]
            # 计算该组中 预测值 > 实际值 的个数
            greater_count = (predicted_val > group['ConsensusTime']).sum()
            total_count = len(group)
            ratio = greater_count / total_count
            results.append({'NodeNumber': node, 'SuccessRatio': ratio})

    ratio_df = pd.DataFrame(results)
    if ratio_df.empty:
        return None

    # 4. 创建次坐标轴绘制比例
    ax_ratio = ax.twinx()
    # 绘制紫色折线，代表预测值“盖过”实际值的频率
    line_ratio = ax_ratio.plot(ratio_df['NodeNumber'], ratio_df['SuccessRatio'],
                               color='purple', linestyle='--', marker='s', markersize=4,
                               alpha=0.8, label='P(Pred > Actual)')

    # 设置次轴样式
    ax_ratio.set_ylabel('Probability (Predicted > Actual)', color='purple', fontsize=10)
    ax_ratio.tick_params(axis='y', labelcolor='purple')

    # 比例范围固定在 0 到 1 之间
    ax_ratio.set_ylim(-0.05, 1.05)
    ax_ratio.yaxis.set_major_formatter(matplotlib.ticker.PercentFormatter(1.0))

    return ax_ratio


# --- 绘图部分修正 ---

# ... (之前的 violinplot 和 plot 保持不变) ...

# 调用新的比例计算函数
# 注意：这里需要传入原始样本 df 而不是 summary_df
add_ratio_curve(axs[0], df, result_df, 'Mode3')
add_ratio_curve(axs[1], df, result_df, 'Mode4')

# 合并图例（可选，为了整洁）
for i in range(2):
    lines, labels_leg = axs[i].get_legend_handles_labels()
    # 获取次轴的图例
    # 注意：次轴是 axs[i].twinx() 产生的，需要特殊处理
    ax_ratio = [child for child in axs[i].get_shared_y_axes().get_siblings(axs[i]) if child != axs[i]][0]
    lines2, labels2 = ax_ratio.get_legend_handles_labels()
    axs[i].legend(lines + lines2, labels_leg + labels2, loc='upper left', fontsize='x-small')



# --- 2. 绘图调用部分 (保持你的顺序) ---

# ... (之前的解析和 plot 代码保持不变) ...

# 绘制小提琴和比率曲线
nodes_3, data_3 = prepare_violin_data(df, 'Mode3', step=5)
nodes_4, data_4 = prepare_violin_data(df, 'Mode4', step=5)

if data_3:
    v1 = axs[0].violinplot(data_3, positions=nodes_3, widths=4, showmedians=True)
    for pc in v1['bodies']:
        pc.set_facecolor('blue')
        pc.set_alpha(0.2)  # 建议设浅一点，不然紫色线看不清

if data_4:
    v2 = axs[1].violinplot(data_4, positions=nodes_4, widths=4, showmedians=True)
    for pc in v2['bodies']:
        pc.set_facecolor('green')
        pc.set_alpha(0.2)


# 建议：如果图例重叠，可以手动刷新一下
axs[0].legend(loc='upper left', fontsize='small')
axs[1].legend(loc='upper left', fontsize='small')

plt.tight_layout()  # 防止次轴标签被切掉
plt.show(block=True)
