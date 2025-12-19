import sys
import os
import grpc
import numpy as np  # 确保 numpy 已导入
import gymnasium as gym
from gymnasium import spaces
import time  # 用于添加可能的连接等待时间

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


# --- 模块导入及路径配置结束 ---


class RemoteRLEnvironment(gym.Env):
    metadata = {"render_modes": ["human"], "render_fps": 30}  # 可选，根据环境需要

    def __init__(self, host='localhost', port=50051, max_initial_state_dim=None, max_nodes=None):
        try:  # Added try-except for __init__ to catch early errors
            super().__init__()
            print(f"RemoteRLEnvironment: __init__ called.")
            print(
                f"RemoteRLEnvironment: Received parameters: host={host}, port={port}, max_initial_state_dim={max_initial_state_dim}, max_nodes={max_nodes}")

            self.host = host
            self.port = port
            self.channel = None
            self.stub = None
            self.distance_graph = None  # 用于存储接收到的距离图
            self.connected = False  # 连接状态标志

            # --- 通过参数接收最大维度信息 ---
            if max_initial_state_dim is None or max_nodes is None:
                raise ValueError(
                    "RemoteRLEnvironment requires 'max_initial_state_dim' and 'max_nodes' parameters to define observation space.")

            self.max_initial_state_dim = max_initial_state_dim
            self.max_nodes = max_nodes
            self.max_distance_graph_dim = self.max_nodes * self.max_nodes
            self.total_max_observation_dim = self.max_initial_state_dim + self.max_distance_graph_dim

            # 确保计算出的总维度是有效的
            if self.total_max_observation_dim <= 0:
                raise ValueError(
                    f"Calculated total_max_observation_dim is {self.total_max_observation_dim}. It must be greater than 0. Check max_initial_state_dim and max_nodes.")

            print(f"RemoteRLEnvironment: Calculated total_max_observation_dim = {self.total_max_observation_dim}")
            # ---------------------------------

            # 定义环境的状态空间和动作空间 (在 __init__ 中立即定义，不依赖连接)
            self.observation_space = spaces.Box(low=-np.inf, high=np.inf, shape=(self.total_max_observation_dim,),
                                                dtype=np.float64)
            # 定义动作空间为连续值，表示每个消息流的权重
            self.action_space = spaces.Box(
                low=0.0,
                high=1.0,
                shape=(self.max_nodes * 3,),  # 每个消息流的权重
                dtype=np.float32
            )
            print(f"RemoteRLEnvironment: observation_space set to {self.observation_space}")
            print(f"RemoteRLEnvironment: action_space set to {self.action_space}")

        except Exception as e:
            print(f"ERROR in RemoteRLEnvironment.__init__ during space definition or parameter check: {e}")
            raise  # Re-raise the exception to propagate it

    def _connect(self):
        """建立 gRPC 连接，带重试机制"""
        if self.connected:  # 如果已经连接，则不重复连接
            print("Python Client: Already connected, skipping _connect call.")
            return

        max_retries = 5
        retry_delay_sec = 2
        for attempt in range(max_retries):
            print(
                f"Python Client: Attempting to connect to Java gRPC server at {self.host}:{self.port}... (Attempt {attempt + 1}/{max_retries})")
            try:
                if self.channel:  # Close existing channel if any
                    try:
                        self.channel.close()
                    except Exception:
                        pass
                self.channel = grpc.insecure_channel(f'{self.host}:{self.port}')
                self.stub = env_pb2_grpc.RLEnvironmentServiceStub(self.channel)
                grpc.channel_ready_future(self.channel).result(timeout=10)  # Wait up to 10 seconds
                print("Python Client: gRPC channel ready.")
                self.connected = True
                return  # Connection successful
            except (grpc.FutureTimeoutError, grpc.RpcError, ConnectionError) as e:
                print(
                    f"Python Client: Connection attempt failed: {e.details if isinstance(e, grpc.RpcError) else e}. Retrying in {retry_delay_sec} seconds...")
                time.sleep(retry_delay_sec)
            except Exception as e:
                print(f"Python Client: An unexpected error occurred during connection attempt: {e}")
                self.close()  # Close and re-raise for unhandled errors
                raise

        print(f"Python Client: Error: Failed to connect to gRPC server after {max_retries} attempts.")
        self.close()
        raise ConnectionError("Failed to establish gRPC channel connection after multiple retries.")

    def _pad_observation(self, obs_array, target_dim):
        """将观察值填充到目标维度"""
        current_dim = obs_array.shape[0]
        if current_dim > target_dim:
            # 如果当前维度大于目标维度，则截断
            print(
                f"Warning: Observation dimension {current_dim} exceeds target dimension {target_dim}. Truncating observation.")
            return obs_array[:target_dim]
        elif current_dim < target_dim:
            # 如果当前维度小于目标维度，则填充0
            padding = np.zeros(target_dim - current_dim, dtype=obs_array.dtype)
            return np.concatenate((obs_array, padding))
        return obs_array

    def step(self, action):
        # 确保连接有效 (在第一次 reset 后，这里应该已经连接)
        if not self.connected:
            # 如果在 step 之前连接断开，尝试重新连接
            print("Python Client: Connection lost during step, attempting to reconnect...")
            self._connect()

        # 创建 Protobuf 动作消息
        grpc_action = env_pb2.Action()

        # 添加 MessageFlow 数据
        print(f"Python Client: Action: {action}")
        if isinstance(action, dict) and 'message_flows' in action and isinstance(action['message_flows'], list):
            for flow in action["message_flows"]:
                if isinstance(flow, dict) and 'from_node_id' in flow and 'to_node_id' in flow and 'phase' in flow:
                    message_flow = grpc_action.message_flows.add()
                    message_flow.from_node_id = flow["from_node_id"]
        try:
            if not self.connected:
                self._connect()

            # 将动作（权重）数组转换为列表
            weights = action.tolist()
            
            # 确保权重列表长度正确
            if len(weights) < self.max_nodes * 3:
                weights.extend([0.0] * (self.max_nodes * 3 - len(weights)))
            elif len(weights) > self.max_nodes * 3:
                weights = weights[:self.max_nodes * 3]
                
            # 发送权重到服务器
            step_action = env_pb2.Action()
            step_action.weights.extend(weights)

            # 调用 gRPC 服务器的 Step 方法
            step_response = self.stub.Step(step_action)

            # 处理响应
            # 将状态数组转换为 numpy 数组
            next_state = np.array(step_response.next_state.data)

            # 从响应中提取其他信息
            reward = step_response.reward
            done = step_response.done
            truncated = step_response.truncated
            info = {}

            print(f"Python Client: Weight: {weights}")
            print(f"Python Client: Step State: {next_state},Done?: {done },Reward: {reward},Info: {info}")

            # 使用之前的距离图（因为它不会改变）
            distance_graph_flattened = self.distance_graph.flatten()

            # 将状态和距离图组合成一个完整的观察向量
            combined_observation = np.concatenate([next_state, distance_graph_flattened])
            # 将观察值填充到目标维度
            combined_observation_padded = self._pad_observation(combined_observation, self.total_max_observation_dim)

            return combined_observation_padded, reward, done, truncated, info

        except grpc.RpcError as e:
            print(f"Python Client: gRPC Error during step: {e.details}")
            self.close()
            raise e
        except Exception as e:
            print(f"Python Client: An unexpected error occurred during step: {e}")
            self.close()
            raise e

    def reset(self, seed=None, options=None):
        super().reset(seed=seed)
        # *** 关键修正：在 reset 时建立连接 (如果尚未连接) ***
        if not self.connected:
            print("Python Client: Calling _connect() from reset() as not yet connected.")
            self._connect()

        try:
            # 调用 gRPC Reset 方法
            response = self.stub.Reset(env_pb2.Empty())

            # --- 解析 ResetResponse 中的数据 ---
            initial_observation_raw = np.array(response.initial_observation.data, dtype=np.float64)  # 统一使用 float64

            # 解析 distance_graph
            matrix_data = list(response.distance_graph.data)
            rows = response.distance_graph.rows
            cols = response.distance_graph.cols

            # 将扁平化的数据重新构造为二维 NumPy 数组
            if rows > 0 and cols > 0 and len(matrix_data) == rows * cols:
                self.distance_graph = np.array(matrix_data).reshape((rows, cols))
            else:
                self.distance_graph = np.array([])  # 或其他默认值
                print(
                    f"Warning: Received invalid distance_graph dimensions ({rows}x{cols}) or data length ({len(matrix_data)}). Setting to empty array.")

            truncated_reset = response.truncated  # 从响应中获取 truncated

            # *** 将初始观察和扁平化的距离图拼接起来作为最终观察值 ***
            combined_observation_unpadded = None
            if self.distance_graph.size > 0:
                combined_observation_unpadded = np.concatenate((initial_observation_raw, self.distance_graph.flatten()))
            else:
                combined_observation_unpadded = initial_observation_raw  # 如果没有距离图，只使用原始观察

            # *** 填充观察值到固定大小 ***
            combined_observation_padded = self._pad_observation(combined_observation_unpadded,
                                                                self.total_max_observation_dim)
            # ------------------------------------

            info = {
                "distance_graph": self.distance_graph,  # 将距离图放入 info 字典
                "truncated_reset": truncated_reset  # 将 truncated 也放入 info 字典 (Gymnasium reset 返回 (obs, info)
            }

            print(
                f"Python Client: Environment reset. Initial combined observation shape (unpadded): {combined_observation_unpadded.shape}")
            print(f"Python Client: Initial combined observation shape (padded): {combined_observation_padded.shape}")
            print(
                f"Python Client: Received distance graph shape: {self.distance_graph.shape if self.distance_graph.size > 0 else 'Empty'}")

            return combined_observation_padded, info

        except grpc.RpcError as e:
            print(f"Python Client: gRPC Error during reset: {e.details}")
            self.close()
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
            self.channel = None  # 清除引用
            self.stub = None  # 清除引用
            self.connected = False  # 重置连接状态


# 简单的测试代码 (可选)
if __name__ == '__main__':
    # *** ！！！请在这里设置测试用的最大维度值！！！ ***
    # 这些值应该与您的 Java 环境中可能返回的最大维度匹配
    TEST_MAX_INITIAL_STATE_DIM = 3  # 示例值，请根据实际情况修改
    TEST_MAX_NODES = 100  # 示例值，请根据实际情况修改

    env = None
    try:
        # 在运行此脚本前，请先启动 Java gRPC 服务器！
        env = RemoteRLEnvironment(
            host='localhost',
            port=50051,
            max_initial_state_dim=TEST_MAX_INITIAL_STATE_DIM,
            max_nodes=TEST_MAX_NODES
        )
        print("Python Client: Environment initialized. Starting interaction.")

        # 执行一次 reset
        observation, info = env.reset()
        distance_graph_from_info = info.get("distance_graph")  # 从 info 字典中获取 distance_graph
        print(f"Initial Combined Observation (shape {observation.shape}): {observation[:5]}...")  # 打印前几个元素
        print(
            f"Received Distance Graph (from info): \n{distance_graph_from_info.shape if distance_graph_from_info.size > 0 else 'Empty'}")

        # 执行几步 step
        for i in range(10):  # 运行 10 步
            # action = env.action_space.sample() # 从环境中随机选择动作
            # 示例动作，需要符合 action_space 定义
            action = {
                "message_flows": [
                    {"from_node_id": 1, "to_node_id": 2, "phase": 1},
                    {"from_node_id": 1, "to_node_id": 3, "phase": 1}
                ]
            }
            print(f"\nStep {i + 1}: Taking action {action}")

            observation, reward, done, truncated, info_step = env.step(action)  # 注意这里 info_step 区分 info

            print(
                f"Obs (shape {observation.shape}): {observation[:5]}..., Reward: {reward}, Done: {done}, Truncated: {truncated}")

            if done or truncated:
                print(f"Episode finished after {i + 1} steps.")
                # 如果回合结束，可以重置环境开始新的回合
                observation, info_reset = env.reset()  # 注意这里 info_reset 区分 info
                distance_graph_on_reset = info_reset.get("distance_graph")
                print(f"Reset to new initial observation (shape {observation.shape}): {observation[:5]}...")
                print(
                    f"Received Distance Graph on Reset (from info_reset): \n{distance_graph_on_reset.shape if distance_graph_on_reset.size > 0 else 'Empty'}")
                # break # 如果只想测试一个回合，可以在这里 break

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
