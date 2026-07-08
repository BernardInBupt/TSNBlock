package TSNBlock.node.task;

import TSNBlock.node.node.Node;
import TSNBlock.node.traffic.BackgroundTrafficFlow;
import TSNBlock.node.traffic.BackgroundTrafficManager;

import static TSNBlock.settings.SimulationConfiguration.BACKGROUND_TRAFFIC_END_TIME;
import static TSNBlock.settings.SimulationConfiguration.ENABLE_BACKGROUND_TRAFFIC;
import static TSNBlock.simulator.Timer.getCurrentTime;
import static TSNBlock.simulator.Timer.putTaskAbsoluteTime;

/**
 * 单条泊松背景流的生成器任务。
 * 每次触发生成一个请求，然后按当前 lambda(t) 采样下一次到达时间。
 */
public class BackgroundTrafficGeneratorTask extends AbstractScheduledTask {
    private final BackgroundTrafficFlow flow;

    public BackgroundTrafficGeneratorTask(Node scheduledNode, BackgroundTrafficFlow flow, long scheduledTime) {
        super(scheduledNode, 0, scheduledTime);
        this.flow = flow;
    }

    @Override
    public void run() {
        if (!ENABLE_BACKGROUND_TRAFFIC || getCurrentTime() > BACKGROUND_TRAFFIC_END_TIME) {
            return;
        }
        BackgroundTrafficManager.emit(flow);
        long nextArrivalTime = flow.sampleNextArrivalTime(getCurrentTime());
        if (nextArrivalTime <= BACKGROUND_TRAFFIC_END_TIME) {
            putTaskAbsoluteTime(new BackgroundTrafficGeneratorTask(flow.getSource(), flow, nextArrivalTime), nextArrivalTime);
        }
    }
}
