import re
import pandas as pd
import matplotlib
import matplotlib.pyplot as plt

# 设置绘图后端
matplotlib.use('TkAgg')

# --- 1. 配置信息 ---
TARGET_NODE = 50
BIN_WIDTH = 100
CON_FILE = 'data/E1/BlockConsensus1.txt'
PRE_FILE = 'data/E1/ConsensusPRE1.txt'
TITLES = ['No-Sched', 'SHSTA', 'RPP-PBFT*', 'RPP-SHSTA']
MODES = ['Mode1', 'Mode2', 'Mode3', 'Mode4']


# --- 2. 解析函数 (共识实际值) ---
def parse_blockchain_log(file_path):
    all_data = []
    current_node_num = None
    group_counter = {}

    start_pattern = re.compile(r"NodeNumber:\s*(\d+)")
    data_pattern = re.compile(r"Block Consensus Time:\s*(\d+)")

    with open(file_path, 'r', encoding='utf-8') as f:
        for line in f:
            line = line.strip()
            if not line: continue

            # 识别节点组开始
            if "SimulatedSendMes" in line or "NodeNumber:" in line:
                s_match = start_pattern.search(line)
                if s_match:
                    node = int(s_match.group(1))
                    # 仅当检测到模拟开始时增加模式计数
                    if "SimulatedSendMes" in line:
                        current_node_num = node
                        group_counter[node] = group_counter.get(node, 0) + 1

            # 提取数据
            d_match = data_pattern.search(line)
            if d_match and current_node_num is not None:
                all_data.append({
                    'NodeNumber': current_node_num,
                    'Mode': f"Mode{group_counter[current_node_num]}",
                    'ConsensusTime': int(d_match.group(1))
                })
    return pd.DataFrame(all_data)


# --- 3. 解析函数 (共识预测值) ---
def parse_predicted_log(file_path):
    all_data = []
    current_node_num = None
    group_counter = {}

    start_pattern = re.compile(r"NodeNumber:\s*(\d+)Epoch:")
    predict_pattern = re.compile(r"Block consensus Time Predicted:\s*(\d+)")

    with open(file_path, 'r', encoding='utf-8') as f:
        for line in f:
            line = line.strip()
            if not line: continue

            s_match = start_pattern.search(line)
            if s_match:
                node = int(s_match.group(1))
                current_node_num = node
                group_counter[node] = group_counter.get(node, 0) + 1
                continue

            p_match = predict_pattern.search(line)
            if p_match and current_node_num is not None:
                all_data.append({
                    'NodeNumber': current_node_num,
                    'Mode': f"Mode{group_counter[current_node_num] + 1}",
                    'PredictedTime': int(p_match.group(1))
                })

    df_p = pd.DataFrame(all_data)
    # 转换为以 NodeNumber 为索引，Mode 为列的宽表
    return df_p.pivot(index='NodeNumber', columns='Mode', values='PredictedTime').reset_index()


# --- 4. 执行数据加载 ---
try:
    df_actual = parse_blockchain_log(CON_FILE)
    df_predict = parse_predicted_log(PRE_FILE)
    print(f"成功加载数据，正在绘制 NodeNumber={TARGET_NODE} 的分布图...")
except Exception as e:
    print(f"加载失败: {e}")
    exit()

# --- 5. 绘图部分 ---
fig, axs = plt.subplots(2, 2, figsize=(16, 8), constrained_layout=True)
# fig.suptitle(f'Block Consensus Time Frequency Distribution (NodeNumber={TARGET_NODE})', fontsize=18)
axs = axs.flatten()

for i, mode in enumerate(MODES):
    ax = axs[i]

    # 提取特定节点和模式的实际数据
    actual_samples = df_actual[(df_actual['NodeNumber'] == TARGET_NODE) &
                               (df_actual['Mode'] == mode)]['ConsensusTime']

    if not actual_samples.empty:
        # 计算直方图区间 (每 100 为单位)
        min_val = actual_samples.min()
        max_val = actual_samples.max()
        bins = range(int(min_val // BIN_WIDTH * BIN_WIDTH),
                     int(max_val // BIN_WIDTH * BIN_WIDTH) + BIN_WIDTH * 2,
                     BIN_WIDTH)

        # 绘制直方图
        ax.hist(actual_samples, bins=bins, color='skyblue', edgecolor='black', alpha=0.7, label='Actual Frequency')

        # 绘制平均值参考线
        mean_val = actual_samples.mean()
        ax.axvline(mean_val, color='black', linestyle=':', linewidth=2, label=f'Mean: {int(mean_val)}')

        # 绘制预测值竖线 (从 result_df 获取)
        if TARGET_NODE in df_predict['NodeNumber'].values:
            # 检查该列是否存在
            if mode in df_predict.columns:
                pred_val = df_predict.loc[df_predict['NodeNumber'] == TARGET_NODE, mode].values[0]
                if pd.notnull(pred_val):
                    ax.axvline(pred_val, color='red', linestyle='--', linewidth=2.5,
                               label=f'CD: {int(pred_val)}')
                    # 在图上标注具体数值
                    ax.text(pred_val, ax.get_ylim()[1] * 0.8, f' {int(pred_val)}', color='red', fontweight='bold',
                            fontsize=12)

    # 子图修饰
    ax.set_title(f'{TITLES[i]} ({mode})', fontsize=14)
    ax.set_xlabel('Block Consensus Time (μs)')
    ax.set_ylabel('Frequency (Counts)')
    ax.grid(axis='y', linestyle='--', alpha=0.4)
    ax.legend(loc='upper right')

# --- 6. 显示图表 ---
plt.show()