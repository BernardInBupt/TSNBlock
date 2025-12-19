import sys
import os
import ray
import ray.rllib.algorithms.ppo as ppo
from ray.tune.logger import pretty_print
import gymnasium as gym
from gymnasium import spaces
import numpy as np # 导入 numpy

# --- 模块导入及路径配置 ---
# 获取当前脚本所在的目录
script_dir = os.path.dirname(os.path.abspath(__file__))
# 构建生成的代码目录的路径 (相对于脚本目录)
generated_code_path = os.path.join(script_dir, 'python_src')
# 将生成的代码目录添加到 Python 的模块搜索路径的最前面
sys.path.insert(0, generated_code_path)

# 现在导入生成的 Protobuf/gRPC 模块 (注意：直接导入模块名)
try:
    import env_pb2
    import env_pb2_grpc
except ImportError:
    print("错误：无法导入生成的 Protobuf/gRPC Python 模块。请确认以下几点：")
    print("1. 您已在项目根目录 (gPRCDemo/) 执行了正确的 Python 代码生成命令。")
    print("   命令示例：python -m grpc_tools.protoc -I./java-rl-env-server/src/main/proto --python_out=./python-rl-agent/python_src --grpc_python_out=./python-rl-agent/python_src env.proto")
    print("2. 生成的文件 (env_pb2.py 和 env_pb2_grpc.py) 存在于 ./python-rl-agent/python_src/ 目录下。")
    print("3. 您正在从 ./python-rl-agent/ 目录下运行 Python 脚本，并且激活了正确的虚拟环境。")
    exit(1)

# 导入你的自定义远程环境包装器类
from remote_env import RemoteRLEnvironment
# --- 模块导入及路径配置结束 ---

# 注册你的自定义环境包装器，RLlib 需要知道如何创建它
# RLlib 通过字符串名称来引用环境
from ray.tune.registry import register_env
register_env("RemoteRLEnv", lambda config: RemoteRLEnvironment(**config))


if __name__ == '__main__':
    # --- ！！！请在这里设置您的环境最大维度值！！！ ---
    # 这些值应该与您的 Java 环境中可能返回的最大维度匹配。
    # 例如，如果 Java 原始状态是 3 维，距离图最大是 100x100，
    # 那么 MAX_INITIAL_STATE_DIM=3 且 MAX_NODES=100。
    MAX_INITIAL_STATE_DIM = 4 # 示例值，请根据您的 Java 环境实际情况修改
    MAX_NODES = 100           # 示例值，请根据您的 Java 环境实际情况修改
    # ----------------------------------------------------

    # 计算总的最大观察维度，用于在 RLlib 配置中显式定义 observation_space
    TOTAL_MAX_OBSERVATION_DIM = MAX_INITIAL_STATE_DIM + (MAX_NODES * MAX_NODES)

    # 初始化 Ray
    ray.init(ignore_reinit_error=True, log_to_driver=False)

    # 配置 PPO 算法
    # 创建一个临时环境实例来获取正确的空间定义
    temp_env = RemoteRLEnvironment(
        host='localhost',
        port=50051,
        max_initial_state_dim=MAX_INITIAL_STATE_DIM,
        max_nodes=MAX_NODES
    )
    
    # 初始化基本配置
    config = ppo.PPOConfig()
    
    # 配置环境
    config.environment(env="RemoteRLEnv", env_config={
        "host": "localhost",
        "port": 50051,
        "max_initial_state_dim": MAX_INITIAL_STATE_DIM,
        "max_nodes": MAX_NODES,
    })
    
    # 配置框架
    config.framework("torch")
    
    # 配置策略
    config.multi_agent(
        policies={
            "default_policy": (None, temp_env.observation_space, temp_env.action_space, {})
        }
    )
    
    # 配置模型和训练参数
    config = config.training(
        model={
            "fcnet_hiddens": [256, 256],  # MLP的隐藏层大小
        },
        train_batch_size=2048,  # 每次训练更新收集的总步数
        sgd_minibatch_size=128,  # 用于 SGD 更新的 mini-batch 大小
        num_sgd_iter=30,  # 每次策略更新执行的 SGD 迭代次数
        lr=3e-4,  # 学习率
        gamma=0.99,  # 折扣因子
        lambda_=0.95,  # GAE 参数
        clip_param=0.2,  # PPO 的 clip 参数
        vf_clip_param=0.2,  # PPO 的 value function clip 参数
        entropy_coeff=0.01,  # 熵正则化系数
        vf_loss_coeff=1.0  # value function loss 系数
    )
    
    # 配置探索策略
    config = config.exploration(
        exploration_config={
            "type": "EpsilonGreedy"  # 或者 "EpsilonGreedy" "StochasticSampling" 等
        }
    )
    
    # 配置 rollout 相关参数
    config = config.rollouts(
        rollout_fragment_length="auto",  # "auto" 或指定整数，每个 rollout worker 每次 rollout 收集的步数
        num_rollout_workers=0  # 对于单个远程环境，设置为 0
    )
    
    # RLlib PPOConfig 会根据 framework 自动设置默认回调，无需手动指定
    # callbacks = ppo.PPOTorchCallbacks if config.framework == "torch" else ppo.PPOTFCallbacks

    # 创建 PPO 训练器实例
    trainer = config.build()

    print("Starting RLlib PPO training...")

    # 开始训练
    training_iterations = 10 # 示例：训练 10 迭代，每迭代收集 train_batch_size 步数据
    for i in range(training_iterations):
        print(f"Training iteration {i + 1}/{training_iterations}...")
        result = trainer.train()
        print(pretty_print(result))

        # 保存检查点 (可选，每隔几迭代保存一次)
        if (i + 1) % 5 == 0: # 每 5 迭代保存一次
            checkpoint_dir = trainer.save()
            print(f"Checkpoint saved in {checkpoint_dir}")

    print("RLlib PPO training finished.")

    # 保存最终模型 (可选)
    final_checkpoint_dir = trainer.save()
    print(f"Final model saved in {final_checkpoint_dir}")

    # 停止 Ray
    ray.shutdown()
    print("Ray shutdown.")
