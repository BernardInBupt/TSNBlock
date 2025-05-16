package simblock.math.HeuristicAlgorithms;
public class messageFlow{
	public int FromNodeId;
	public int ToNodeId;
	public int Phase;
	public messageFlow(int fromNodeId, int toNodeId, int phase) {
		this.FromNodeId = fromNodeId;
		this.ToNodeId = toNodeId;
		this.Phase = phase;
	}
	// 重写 equals 方法
	@Override
	public boolean equals(Object obj) {
		if (this == obj) return true;
		if (obj == null || getClass() != obj.getClass()) return false;
		messageFlow MESSAGEFLOW = (messageFlow) obj;
		return Phase == MESSAGEFLOW.Phase && (FromNodeId == MESSAGEFLOW.FromNodeId) && (ToNodeId == MESSAGEFLOW.ToNodeId);
	}
	// 自定义深拷贝方法
	public messageFlow deepCopy() {
		return new messageFlow(this.FromNodeId, this.ToNodeId, this.Phase);
	}

	@Override
	public String toString() {
		return "{" +
				"From" + FromNodeId +
				", To" + ToNodeId +
				", Phase" + Phase +
				'}';
	}
}
