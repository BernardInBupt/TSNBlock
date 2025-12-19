package TSNBlock.node.structure;
import static TSNBlock.settings.SimulationConfiguration.QueuingConfidenceLevel;

public class QueueTime {
	public ConfidenceTime StartQueueTime; // 传输时延
	public ConfidenceTime EndQueueTime; // 上一个发送节点，可以是终端
	public QueueTime() {
		this.StartQueueTime = new ConfidenceTime();
		this.EndQueueTime = new ConfidenceTime();
	}
	public int toNumber() {
		if(StartQueueTime.LastTime == -1 || StartQueueTime.FinalTime == -1){
			System.out.println("StartQueueTime Error" );
			return 0;
		}
		if(EndQueueTime.LastTime == -1 || EndQueueTime.FinalTime == -1){
			System.out.println("EndQueueTime Error" );
			return 0;
		}

		if(StartQueueTime.FinalTime > EndQueueTime.FinalTime){
			System.out.println("StartQueueTime>EndQueueTime Error" );
			return 0;
		}

		if(EndQueueTime.Probability < (1-QueuingConfidenceLevel)){
			System.out.println("End Probability Queue Error");
			return 0;
		}
		return (int) (EndQueueTime.FinalTime - StartQueueTime.FinalTime);
	}
	public static class ConfidenceTime {
		public double Probability; // 记录的置信时间
		public long LastTime; // 上一次时间记录
		public long FinalTime; // 上一次时间记录
		public ConfidenceTime() {
			this.Probability = 0;
			this.LastTime = -1;
			this.FinalTime = -1;
		}
	}
}