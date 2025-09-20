package TSNBlock.math.HeuristicAlgorithms;
public class messageFlow implements Comparable<messageFlow> {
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

	@Override
	public int compareTo(messageFlow other) {
		// 首先按phase排序
		int phaseCompare = Integer.compare(this.Phase, other.Phase);
		if (phaseCompare != 0) {
			return phaseCompare;
		}
		
		// phase相同时按from_node_id排序
		int fromCompare = Integer.compare(this.FromNodeId, other.FromNodeId);
		if (fromCompare != 0) {
			return fromCompare;
		}
		
		// 最后按to_node_id排序
		return Integer.compare(this.ToNodeId, other.ToNodeId);
	}
}
