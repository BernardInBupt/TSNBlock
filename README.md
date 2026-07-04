## What is SimBlock?

SimBlock is an open source blockchain network simulator, developed by Distributed Systems Group, Tokyo Institute of Technology.

https://dsg-titech.github.io/simblock/

- [User Guide (English)](https://github.com/dsg-titech/simblock/blob/master/docs/en/usage.md)
- [User Guide (Japanese)](https://github.com/dsg-titech/simblock/blob/master/docs/jp/usage.md)

SimBlock has a visualization tool, by which you can see the transition of block propagation.

- [SimBlock Visualizer](https://github.com/dsg-titech/simblock-visualizer)

## License

SimBlock is licensed under the Apache License, Version2.0.

## Contact

E-mail: dsg-titech at googlegroups.com

### New Features Developed From Bernard

BUPT E-mail: a1696179007@163.com
## start In linux

> ./gradlew run

>生成
>>gradle build

>运行
>>nohup gradle :simulator:run >/dev/null &

>查看
>>jobs -l
# 支持两种共识模式
## PoW 共识 暂时无法使用 MiningEnd
## PBFT 共识 ElectEnd 
# 支持两种交换设备
## BENetDev 尽力而为转发的网络设备
## DNNetDev 确定性网络设备
# 开发说明
## 请仔细查看继承关系，比如node.class是该文件夹下所有的父类
## SimulationConfiguration 是仿真中重要参数的配置
## NetworkConfiguration 是交换网络的配置
## simulator/build/classes/java/main是输出文件的地址
## SMR3Scheduling是实现调度的代码
## 调试任务时请另辟蹊径去找Timer中runTask函数


# 错误记录
## 反射构造函数调用
>NewNetDev = (NetDev) Class.forName(NETDEV).getConstructor(int.class, int.class, String.class, int.class).newInstance(
>numNodes + regionID, regionID , NETDEVTABLE, regionSizeList.get(0)); 
> 
>出错Exception in thread "main" java.lang.ClassFormatError: Incompatible magic value 0 in class file simblock/node/task/Task
>
>使用 gradle clean build
# 启用训练器
### done==true表示收敛
### cd gPRCDemo/java-rl-env-server/
### gradle runGrpcServer
### 等待看到服务器启动成功的输出，例如 "Java gRPC Server started, listening on 50051"
### cd gPRCDemo/python-rl-agent/
### .\venv\Scripts\activate.ps1
### python remote_env.py
### python train_agent.py
## 修改env.proto
### gradle generateProto java编译
### python 编译
### python -m grpc_tools.protoc -I./simulator/src/main/proto --python_out=./python-rl-agent/python_src --grpc_python_out=./python-rl-agent/python_src env.proto 
### python -m pip install --upgrade pip  pip路径更新(可能没用)
### pip freeze > requirements.txt
### pip install -r requirements.txt

gitbase
仓库地址：https://github.com/DamonBenson/TSNBlock.git
远程分支：gitbase/DamonBernard
对应分支页面链接：https://github.com/DamonBenson/TSNBlock/tree/DamonBernard

origin
仓库地址：https://gitee.com/damonbernard/PBFToverDN.git
远程分支：origin/master
对应分支页面链接：https://gitee.com/damonbernard/PBFToverDN/tree/master