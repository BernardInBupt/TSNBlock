package TSNBlock.node.task;

/**
 * 共识本地处理任务所服务的 proposal 类型。
 *
 * 这个枚举只用于诊断统计，不参与协议状态转移，也不会改变任务的调度时间：
 * - REAL：普通 HotStuff proposal，或 ISS 中携带真实 sequence slot 的 proposal；
 * - TAIL_DUMMY：ISS 为 segment 尾部补 3-chain 深度而追加的 dummy；
 * - TIMEOUT_PLACEHOLDER：ISS progress timeout 后用于决定空值的占位 proposal；
 * - OTHER：PBFT 或未来没有细分语义的处理任务。
 */
public enum ConsensusProcessingSubject {
    REAL,
    TAIL_DUMMY,
    TIMEOUT_PLACEHOLDER,
    OTHER
}
