package TSNBlock.node.task;

/**
 * 共识节点本地处理阶段。
 *
 * 这组枚举值表达的是“节点 CPU / 本地执行”的处理开销，
 * 不是网络传输、交换机转发或链路排队开销。
 *
 * 当前只覆盖本轮需求里需要显式模拟的阶段：
 * 1. leader 构造区块；
 * 2. replica 处理 proposal；
 * 3. HotStuff / ISSHotStuff leader 聚合 QC；
 * 4. replica commit/执行区块；
 * 5. PBFT replica 处理 prepare / commit 投票。
 */
public enum ConsensusProcessingStage {
    LEADER_BUILD_BLOCK,
    REPLICA_PROCESS_PROPOSAL,
    LEADER_BUILD_QC,
    REPLICA_COMMIT_EXECUTE,
    PBFT_REPLICA_PROCESS_VOTE
}
