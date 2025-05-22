# TODO 无法运行
import sys
import os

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
    print(
        "   命令示例：python -m grpc_tools.protoc -I./java-rl-env-server/src/main/proto --python_out=./python-rl-agent/python_src --grpc_python_out=./python-rl-agent/python_src env.proto")
    print("2. 生成的文件 (env_pb2.py 和 env_pb2_grpc.py) 存在于 ./python-rl-agent/python_src/ 目录下。")
    print("3. 您正在从 ./python-rl-agent/ 目录下运行 Python 脚本，并且激活了正确的虚拟环境。")
    exit(1)

# 导入你的自定义远程环境包装器类
from remote_env import RemoteRLEnvironment
# --- 模块导入及路径配置结束 ---

import os
# 导入 stable_baselines3 库
from stable_baselines3 import PPO
# 导入 stable_baselines3 的环境工具
from stable_baselines3.common.env_util import make_vec_env
# 导入 stable_baselines3 的回调函数，用于自定义训练过程
from stable_baselines3.common.callbacks import BaseCallback


# --- 自定义回调函数 (可选)：在训练中获取 distanceGraph ---
# 如果你需要在训练过程中频繁访问 distanceGraph，可以在这里实现
class DistanceGraphLoggingCallback(BaseCallback):
    """
    A custom callback that logs the distance_graph from the environment info
    after each reset.
    """

    def __init__(self, verbose: int = 0):
        super().__init__(verbose)
        self.last_distance_graph = None

    def _on_step(self) -> bool:
        # Check if the environment was reset in this step (dones contains True)
        if True in self.locals["dones"]:
            for i, done_env in enumerate(self.locals["dones"]):
                if done_env:
                    # Access info dictionary for the environment that just reset
                    info = self.locals["infos"][i]
                    if "distance_graph" in info:
                        self.last_distance_graph = info["distance_graph"]
                        if self.verbose > 0:
                            self.logger.record("reset/distance_graph_shape", self.last_distance_graph.shape)
                            # self.logger.record("reset/distance_graph_sample", self.last_distance_graph[0,0]) # 示例，打印一个值
        return True

    def _on_rollout_end(self) -> None:
        # You can log self.last_distance_graph here if you want to log once per rollout
        pass


# --- 自定义回调函数结束 ---


if __name__ == '__main__':
    # 定义一个函数，用于创建你的远程环境实例
    def make_env():
        # 在这里实例化你的远程环境包装器
        # 确保这里的 host 和 port 与你的 Java gRPC 服务器一致
        # *** 重要：在 remote_env.py 的 RemoteRLEnvironment.__init__ 中，
        #     请确保 observation_space 的 shape 与组合后的观察值维度匹配。
        #     例如，如果原始状态有 N 个维度，距离图是 R x C，
        #     那么 shape 应该是 (N + R * C,)。
        #     RemoteRLEnvironment 会将状态和扁平化的距离图拼接在一起作为最终观察值。
        return RemoteRLEnvironment(host='localhost', port=50051)


    # 使用 Stable-Baselines3 的 make_vec_env 创建向量化环境
    try:
        print("Creating vectorized environment...")
        vec_env = make_vec_env(make_env, n_envs=1, seed=0)  # n_envs 通常设置为 1 进行远程交互
        print("Vectorized environment created.")
        # 打印实际的观察空间形状，以确认它是否正确
        print(f"Agent will use observation space: {vec_env.observation_space.shape}")

    except ConnectionError as ce:
        print(f"Failed to connect to the remote environment: {ce}")
        print("Please ensure the Java gRPC server is running and accessible at the specified host and port.")
        exit(1)
    except Exception as e:
        print(f"An error occurred while creating the environment: {e}")
        exit(1)

    # 定义并创建 Stable-Baselines3 智能体 (例如使用 PPO 算法)
    # "MlpPolicy" 指示使用多层感知机作为策略网络
    # PPO 模型的输入层大小将自动根据 vec_env.observation_space 的形状来设置
    print("Creating PPO agent...")
    model = PPO(
        "MlpPolicy",  # 策略网络类型，MlpPolicy 适用于具有 Box 或 Discrete 空间的简单环境
        vec_env,  # 向量化环境
        verbose=1,  # verbose=1 会打印训练过程中的信息
        learning_rate=0.0003,  # 学习率，可以根据需要调整
        n_steps=2048,  # 每次更新策略前收集多少步数据
        batch_size=64,  # 更新策略时使用的 mini-batch 大小
        tensorboard_log="./ppo_remote_java_tensorboard/"  # 可选：指定 TensorBoard 日志目录以可视化训练过程
    )
    print("PPO agent created.")

    # (可选) 实例化自定义回调函数
    # distance_graph_callback = DistanceGraphLoggingCallback(verbose=1)

    print("Starting PPO training...")
    # 开始训练智能体
    # total_timesteps: 智能体与环境交互的总步数
    try:
        model.learn(
            total_timesteps=50000,  # 根据你的任务和计算资源设置合适的总步数
            # callback=distance_graph_callback # 如果使用了自定义回调函数，在此处添加
        )
        print("Training finished.")

        # 保存训练好的模型
        model_path = "./ppo_java_rl_agent"
        model.save(model_path)
        print(f"Model saved to {model_path}")

        # (可选) 加载并测试训练好的模型
        print("\nLoading and testing trained model...")
        if os.path.exists(f"{model_path}.zip"):  # Stable-Baselines3 保存为 .zip 文件
            # 加载模型
            loaded_model = PPO.load(model_path)

            # 在环境中运行加载的模型进行测试
            obs = vec_env.reset()  # 重置环境以开始测试
            print(f"Test initial observation (shape {obs.shape}): {obs}")

            # 如果需要访问 distance_graph，它在 reset 返回的 infos 中
            # 对于 vec_env，infos 是一个字典列表，每个环境一个字典
            reset_info = vec_env.envs[0].info  # 访问第一个环境的 info
            distance_graph_on_test_reset = reset_info.get("distance_graph")
            if distance_graph_on_test_reset is not None:
                print(f"Test initial Distance Graph (from reset info): \n{distance_graph_on_test_reset.shape}")

            # 运行测试回合
            episode_reward = 0
            for i in range(200):  # 例如，运行 200 步进行测试
                # 使用确定性策略预测动作 (对于测试通常是好的选择)
                action, _states = loaded_model.predict(obs, deterministic=True)

                # 在环境中执行动作
                obs, rewards, dones, infos = vec_env.step(action)  # 返回值都是数组，因为是向量化环境 (即使 n_envs=1)

                # 累积奖励
                episode_reward += rewards[0]  # 对于 n_envs=1，奖励是长度为 1 的数组

                # 打印第一个环境的信息 (因为 n_envs=1)
                print(
                    f"Test Step {i + 1}: Action={action[0]}, Reward={rewards[0]}, Done={dones[0]}, Truncated={infos[0].get('truncated', False)}")

                # 如果回合结束
                if dones[0] or infos[0].get('truncated', False):  # 检查 done 或 truncated
                    print(f"Test Episode finished after {i + 1} steps with total reward: {episode_reward}")
                    # 重置环境开始新的测试回合
                    obs = vec_env.reset()
                    episode_reward = 0  # 重置回合奖励
                    print(f"Test reset to new initial observation (shape {obs.shape}): {obs}")

                    # 再次获取重置后的 distance_graph
                    reset_info = vec_env.envs[0].info
                    distance_graph_on_test_reset = reset_info.get("distance_graph")
                    if distance_graph_on_test_reset is not None:
                        print(f"Test reset Distance Graph (from reset info): \n{distance_graph_on_test_reset.shape}")
                    # break # 如果只想测试一个回合，可以在这里 break

        else:
            print(f"Model file not found at {model_path}. Skipping test.")

    except grpc.RpcError as re:
        print(f"gRPC Error during training or testing: {re.details}")
        print("The gRPC server may have shut down or encountered an error.")
    except Exception as e:
        print(f"An unexpected error occurred during training or testing: {e}")

    finally:
        # 确保关闭环境和 gRPC 连接
        print("Closing environment...")
        vec_env.close()
        print("Environment closed.")
        print("Training and testing complete.")