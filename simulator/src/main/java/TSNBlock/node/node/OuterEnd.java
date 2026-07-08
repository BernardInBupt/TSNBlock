package TSNBlock.node.node;

import TSNBlock.node.task.AbstractMessageTask;
import TSNBlock.node.task.BackgroundTrafficTask;

import static TSNBlock.settings.SimulationConfiguration.ENABLE_BACKGROUND_TRAFFIC_LOG;
import static TSNBlock.simulator.Timer.getCurrentTime;

/**
 * 逻辑外部节点。
 * OuterEnd 只作为一般背景流量的外部汇点，不参与区块链共识，也不会主动产生业务请求。
 */
public class OuterEnd extends End {
    public OuterEnd(int nodeID, int numConnection, int regionID, String routingTableName) {
        super(nodeID, regionID, routingTableName, numConnection, "");
    }

    @Override
    public void receiveMessage(AbstractMessageTask message) {
        // 背景流量只用于占用网络资源；到达 OuterEnd 后业务层直接消费，不改变区块链状态。
        if (ENABLE_BACKGROUND_TRAFFIC_LOG && message instanceof BackgroundTrafficTask) {
            BackgroundTrafficTask trafficTask = (BackgroundTrafficTask) message;
            System.out.println("OuterEnd received background traffic flow:"
                    + trafficTask.getFlowId()
                    + " payload:"
                    + trafficTask.Payload
                    + " time:"
                    + getCurrentTime());
        }
    }
}
