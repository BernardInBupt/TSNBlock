import sys
import os

# 获取当前脚本所在的目录
script_dir = os.path.dirname(os.path.abspath(__file__))
# 构建生成的代码目录的路径 (相对于脚本目录)
generated_code_path = os.path.join(script_dir, 'python_src')
# 将生成的代码目录添加到 Python 的模块搜索路径的最前面
sys.path.insert(0, generated_code_path)

# 现在导入生成的 Protobuf/gRPC 模块 (注意：导入方式改为直接导入模块名)
try:
    import env_pb2
    import env_pb2_grpc
except ImportError:
    print("错误：无法导入生成的 Protobuf/gRPC Python 模块。请确认以下几点：")
    print("1. 您已在项目根目录 (gPRCDemo/) 执行了正确的 Python 代码生成命令。")
    print("   命令示例：python -m grpc_tools.protoc -I. --python_out=./python-rl-agent/python_src --grpc_python_out=./python-rl-agent/python_src ./java-rl-env-server/src/main/proto/env.proto")
    print("2. 生成的文件 (env_pb2.py 和 env_pb2_grpc.py) 存在于 ./python-rl-agent/python_src/ 目录下。")
    print("3. 您正在从 ./python-rl-agent/ 目录下运行 Python 脚本，并且激活了正确的虚拟环境。")
    exit(1)

# ... 文件其余代码 ...
import grpc
import numpy as np
import gymnasium as gym
from gymnasium import spaces
import time # 用于添加可能的连接等待时间

# 导入生成的 gRPC 消息和服务的定义
# 确保你的 Python 环境能够找到 python_src 目录
# 如果你的 Python 运行脚本不在 python-rl-agent/ 目录下，可能需要调整导入路径或设置 PYTHONPATH
try:
    import python_src.env_pb2 as env_pb2
    import python_src.env_pb2_grpc as env_pb2_grpc
except ImportError:
    print("错误：无法导入生成的 Protobuf/gRPC Python 模块。")
    print("请确认已在项目根目录 (rl_grpc_system/) 执行了正确的 Python 代码生成命令：")
    print("python -m grpc_tools.protoc -I. --python_out=./python-rl-agent/python_src --grpc_python_out=./python-rl-agent/python_src ./java-rl-env-server/src/main/proto/env.proto")
    print("并确保你的 Python 运行环境能够访问 ./python-rl-agent/python_src 目录。")
    exit(1)


class RemoteRLEnvironment(gym.Env):
    metadata = {"render_modes": ["human"], "render_fps": 30} # 可选，根据环境需要

    def __init__(self, host='localhost', port=50051):
        super().__init__()
        self.host = host
        self.port = port
        self.channel = None
        self.stub = None
        self._connect() # 尝试连接到服务器

        # 定义环境的状态空间和动作空间
        # IMPORTANT: 这些定义必须与 Java 环境模拟器中的实际状态和动作空间匹配！
        # 示例：假设状态是 3 个浮点数，动作是 2 个离散整数
        self.observation_space = spaces.Box(low=-np.inf, high=np.inf, shape=(3,), dtype=np.float64) # CartPole 示例
        self.action_space = spaces.Dict({
            "message_flows": spaces.Sequence(
                spaces.Dict({
                    "from_node_id": spaces.Discrete(100),  # 节点ID范围0-99
                    "to_node_id": spaces.Discrete(100),    # 节点ID范围0-99
                    "phase": spaces.Discrete(3)          # 1 2 3
                })
            )
        })

    def _connect(self):
        # 创建 gRPC 通道并连接
        if self.channel is not None:
            try:
                self.channel.close()
            except Exception:
                pass # 忽略关闭错误

        print(f"Python Client: Connecting to Java gRPC server at {self.host}:{self.port}...")
        # 使用非安全通道，如果是生产环境需要配置安全通道
        self.channel = grpc.insecure_channel(f'{self.host}:{self.port}')
        # 创建一个 stub (客户端代理)
        self.stub = env_pb2_grpc.RLEnvironmentServiceStub(self.channel)

        # 可选：等待通道就绪 (如果在服务器未启动时客户端先启动，会等待)
        try:
            grpc.channel_ready_future(self.channel).result(timeout=10) # 等待最多 10 秒
            print("Python Client: gRPC channel ready.")
        except grpc.FutureTimeoutError:
            print(f"Python Client: Error: gRPC channel connection timed out after 10 seconds.")
            self.close()
            raise ConnectionError("gRPC channel connection timed out.")
        except grpc.RpcError as e:
            print(f"Python Client: gRPC Error during connection: {e.details}")
            self.close()
            raise e


    def step(self, action):
        # 确保连接有效
        if self.stub is None:
            self._connect()

        # 创建 Protobuf 动作消息
        grpc_action = env_pb2.Action()

        # 添加 MessageFlow 数据
        for flow in action["message_flows"]:
            message_flow = grpc_action.message_flows.add()
            message_flow.from_node_id = flow["from_node_id"]
            message_flow.to_node_id = flow["to_node_id"]
            message_flow.phase = flow["phase"]

        try:
            # 调用 gRPC Step 方法
            response = self.stub.Step(grpc_action)

            # 解析响应
            next_state = np.array(response.next_state.data, dtype=np.float32)
            reward = response.reward
            done = response.done
            truncated = False
            info = {}

            return next_state, reward, done, truncated, info

        except grpc.RpcError as e:
            print(f"gRPC Error during step: {e.details}")
            self.close()
            raise e


    def reset(self, seed=None, options=None):
        super().reset(seed=seed)
        # 确保连接有效
        if self.stub is None:
            self._connect() # 如果断开了尝试重连

        try:
            # 调用 gRPC Reset 方法
            response = self.stub.Reset(env_pb2.Empty())

            # 解析响应
            initial_state = np.array(response.data, dtype=np.float32)
            info = {} # 可选：从 Java 端传递额外信息

            print(f"Python Client: Environment reset. Initial state: {initial_state}")
            # Gym reset 方法需要返回观察和信息字典
            return initial_state, info

        except grpc.RpcError as e:
            print(f"Python Client: gRPC Error during reset: {e.details}")
            self.close()
            # 处理 gRPC 错误
            raise e
        except Exception as e:
            print(f"Python Client: An unexpected error occurred during reset: {e}")
            self.close()
            raise e


    def render(self):
        # 如果你的环境需要可视化，可以在这里实现
        pass

    def close(self):
        # 关闭 gRPC 通道
        if self.channel:
            print("Python Client: Closing gRPC channel.")
            self.channel.close()
            self.channel = None # 清除引用
            self.stub = None # 清除引用


# 简单的测试代码 (可选)
if __name__ == '__main__':
    env = None
    try:
        # 在运行此脚本前，请先启动 Java gRPC 服务器！
        # print("Python Client: 等待服务器启动 (请确保 Java 服务器已运行)...")
        # time.sleep(2) # 可选：等待服务器启动

        env = RemoteRLEnvironment(host='localhost', port=50051)
        print("Python Client: Environment initialized. Starting interaction.")

        # 执行一次 reset
        observation, info = env.reset()
        print(f"Initial Observation: {observation}")

        # 执行几步 step
        for i in range(10): # 运行 10 步
            # action = env.action_space.sample() # 从环境中随机选择动作 (例如，CartPole 是 0 或 1)
            action = {
                "message_flows": [
                    {"from_node_id": 1, "to_node_id": 2, "phase": 1},
                    {"from_node_id": 1, "to_node_id": 3, "phase": 1}
                ]
            }
            print(f"\nStep {i+1}: Taking action {action}")

            observation, reward, done, truncated, info = env.step(action)

            print(f"Obs: {observation}, Reward: {reward}, Done: {done}, Truncated: {truncated}")

            if done or truncated:
                print(f"Episode finished after {i+1} steps.")
                # 如果回合结束，可以重置环境开始新的回合
                observation, info = env.reset()
                print(f"Reset to new initial state: {observation}")

        print("\nSimple interaction test complete.")

    except ConnectionError as ce:
        print(f"Connection Error: {ce}")
    except grpc.RpcError as re:
        print(f"gRPC Error during test run: {re.details}")
    except Exception as e:
        print(f"An unexpected error occurred during test interaction: {e}")
    finally:
        # 确保关闭环境和 gRPC 连接
        if env:
            env.close()