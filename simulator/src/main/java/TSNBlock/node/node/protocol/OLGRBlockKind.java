package TSNBlock.node.node.protocol;

/** OLGR-BFT proposal 在动态 Segment 生命周期中的协议角色。 */
public enum OLGRBlockKind {
    REAL,
    TIMEOUT_PLACEHOLDER,
    SEGMENT_GENESIS,
    JOIN_DUMMY,
    DRAIN_DUMMY,
    /** TS Segment 0 completes its Year REAL QC early and uses this private chain extender. */
    TS_QUOTA_DUMMY;

    public boolean isLifecycleBlock() {
        return this == SEGMENT_GENESIS || this == JOIN_DUMMY || this == DRAIN_DUMMY
                || this == TS_QUOTA_DUMMY;
    }

    public boolean carriesTransactions() {
        return this == REAL;
    }

    public boolean occupiesGlobalSequence() {
        return this == REAL || this == TIMEOUT_PLACEHOLDER;
    }
}
