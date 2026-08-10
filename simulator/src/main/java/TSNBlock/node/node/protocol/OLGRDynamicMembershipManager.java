package TSNBlock.node.node.protocol;

import TSNBlock.node.structure.OLGRBFTBlock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntPredicate;

import static TSNBlock.settings.SimulationConfiguration.OLGR_MEMBERSHIP_COOLDOWN_YEARS;
import static TSNBlock.settings.SimulationConfiguration.OLGR_SCALE_DOWN_CONSECUTIVE_YEARS;
import static TSNBlock.settings.SimulationConfiguration.OLGR_SCALE_DOWN_NORMAL_BLOCK_THRESHOLD_EXCLUSIVE;
import static TSNBlock.settings.SimulationConfiguration.OLGR_SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER;
import static TSNBlock.settings.SimulationConfiguration.OLGR_SCALE_UP_TRANSACTION_THRESHOLD;

/**
 * OLGR-BFT 的 JVM 内确定性成员管理器。
 *
 * <p>它只改变 proposal owner/Segment 集合，不改变 100 个 validator 和 2f+1 quorum。仿真器
 * 本身是单 JVM 事件驱动，因此把已经任命好的成员结果保存在一个共享 manager 中，等价于所有
 * 正常节点接收了同一份成员任命结果，同时避免再伪造一个本计划未定义的 leader-election 协议。</p>
 *
 * <p>所有已经创建的 {@link OLGRMembershipView} 都不可修改。扩缩容只能创建下一 Year 的新快照；
 * JOINING/SHRINKING/COOLDOWN 使用同一把全局锁，锁期触发只记诊断、不排队。</p>
 */
public final class OLGRDynamicMembershipManager {
    public enum LockState {
        IDLE,
        JOINING,
        SHRINKING,
        COOLDOWN
    }

    public enum TriggerOutcome {
        NONE,
        JOIN_STARTED,
        SHRINK_STARTED,
        SUPPRESSED
    }

    public enum ActionType {
        NONE,
        WAIT,
        START_FRESH_JOIN,
        START_NEXT_YEAR_FOR_ALL,
        LOCK_RELEASED
    }

    public record TriggerResult(TriggerOutcome outcome, EventSnapshot event) {
    }

    public record MembershipAction(ActionType type, EventSnapshot event, int nextYear) {
        private static MembershipAction none() {
            return new MembershipAction(ActionType.NONE, null, -1);
        }

        private static MembershipAction waitFor(EventSnapshot event) {
            return new MembershipAction(ActionType.WAIT, event, -1);
        }
    }

    public record EventSnapshot(
            long eventId,
            LockState type,
            int triggerYear,
            int triggerSegmentId,
            int triggerBlockId,
            int triggerTransactionCount,
            int oldP,
            int newP,
            int changedSegmentId,
            int ownerNodeId,
            boolean freshJoin,
            int firstNormalYear
    ) {
    }

    /** 当前固定成员锁定期的只读快照；没有 cooldown 时由访问器返回 null。 */
    public record CooldownSnapshot(
            String origin,
            int baselineYear,
            int firstProtectedYear,
            int releaseYear,
            int completedYears,
            int remainingYears
    ) {
    }

    public record DiagnosticRecord(
            long eventId,
            long time,
            String eventType,
            String phase,
            int triggerYear,
            int triggerSegmentId,
            int triggerBlockId,
            int triggerTransactionCount,
            int oldP,
            int newP,
            long membershipVersion,
            int changedSegmentId,
            int ownerNodeId,
            String lockState,
            String reason,
            int ackCount,
            int requiredAckCount,
            int yearReportCount,
            int requiredYearReportCount,
            String cooldownOrigin,
            int cooldownBaselineYear,
            int cooldownFirstProtectedYear,
            int cooldownReleaseYear,
            int cooldownCompletedYears,
            int cooldownRemainingYears,
            int shrinkStreak,
            int requiredShrinkYears,
            int lowNormalBlockThresholdExclusive,
            int yearTotalTxnCount,
            int yearTxnThreshold
    ) {
    }

    public record SequenceSlot(int year, int segmentId) {
    }

    private static final OLGRDynamicMembershipManager INSTANCE = new OLGRDynamicMembershipManager();
    // 扩缩容状态机和 static/diagnosis 输出必须共享同一组配置常量，避免阈值口径漂移。
    public static final int SCALE_UP_THRESHOLD = OLGR_SCALE_UP_TRANSACTION_THRESHOLD;
    public static final int SCALE_DOWN_THRESHOLD_EXCLUSIVE =
            OLGR_SCALE_DOWN_NORMAL_BLOCK_THRESHOLD_EXCLUSIVE;
    public static final int SCALE_DOWN_CONSECUTIVE_YEARS =
            OLGR_SCALE_DOWN_CONSECUTIVE_YEARS;
    public static final int SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER =
            OLGR_SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER;

    private final Map<Integer, OLGRMembershipView> layouts = new LinkedHashMap<>();
    private final LinkedHashMap<Integer, Integer> activeOwnerBySegment = new LinkedHashMap<>();
    private final Map<Integer, Integer> allOwnerBySegment = new LinkedHashMap<>();
    private final Deque<Integer> dormantSegments = new ArrayDeque<>();
    private final List<Integer> dynamicActivationOrder = new ArrayList<>();
    private final Deque<Integer> unusedOwnerCandidates = new ArrayDeque<>();
    private final Set<Integer> observedProposalBlockIds = new HashSet<>();
    private final Set<Integer> suppressedProposalBlockIds = new HashSet<>();
    private final Map<Integer, Set<Integer>> barrierReportsByYear = new HashMap<>();
    private final Map<Integer, YearShrinkLoadState> shrinkLoadByYear = new TreeMap<>();
    private final List<DiagnosticRecord> diagnostics = new ArrayList<>();

    private int defaultP;
    private int validatorCount;
    private int nextSegmentId;
    private long membershipVersion;
    private long nextEventId = 1L;
    private long startedJoinEventCount;
    private long completedJoinEventCount;
    private long startedShrinkEventCount;
    private long completedShrinkEventCount;
    private long suppressedTriggerCount;
    private int consecutiveLowLoadYears;
    private int lastEvaluatedShrinkYear = -1;
    private long shrinkStreakMembershipVersion = -1L;
    private boolean dynamicMembershipEnabled = true;
    private OLGRBFTMode mode = OLGRBFTMode.NORMAL;
    private LockState lockState = LockState.IDLE;
    private LifecycleEvent currentEvent;
    private CooldownState cooldownState;

    private OLGRDynamicMembershipManager() {
    }

    public static OLGRDynamicMembershipManager getInstance() {
        return INSTANCE;
    }

    public synchronized void reset(
            int configuredDefaultP,
            int configuredValidatorCount,
            OLGRBFTMode configuredMode,
            String candidateProperty
    ) {
        reset(configuredDefaultP, configuredValidatorCount, configuredMode, candidateProperty, true);
    }

    /**
     * 初始化本轮成员视图。
     *
     * <p>关闭动态成员时仍复用同一个 manager 来生成固定 P 的 YearLayout。这样静态对照实验
     * 与动态实验共享完全相同的 bucket、sequence 和 barrier 代码，只关闭负载驱动的
     * JOIN/SHRINK 生命周期，避免维护第二套容易漂移的静态状态机。</p>
     */
    public synchronized void reset(
            int configuredDefaultP,
            int configuredValidatorCount,
            OLGRBFTMode configuredMode,
            String candidateProperty,
            boolean configuredDynamicMembershipEnabled
    ) {
        if (configuredDefaultP < 1 || configuredDefaultP > configuredValidatorCount) {
            throw new IllegalArgumentException("Invalid OLGR default P=" + configuredDefaultP);
        }
        defaultP = configuredDefaultP;
        validatorCount = configuredValidatorCount;
        mode = configuredMode;
        dynamicMembershipEnabled = configuredDynamicMembershipEnabled;
        layouts.clear();
        activeOwnerBySegment.clear();
        allOwnerBySegment.clear();
        dormantSegments.clear();
        dynamicActivationOrder.clear();
        unusedOwnerCandidates.clear();
        observedProposalBlockIds.clear();
        suppressedProposalBlockIds.clear();
        barrierReportsByYear.clear();
        shrinkLoadByYear.clear();
        diagnostics.clear();
        membershipVersion = 0L;
        nextEventId = 1L;
        startedJoinEventCount = 0L;
        completedJoinEventCount = 0L;
        startedShrinkEventCount = 0L;
        completedShrinkEventCount = 0L;
        suppressedTriggerCount = 0L;
        consecutiveLowLoadYears = 0;
        lastEvaluatedShrinkYear = -1;
        shrinkStreakMembershipVersion = -1L;
        nextSegmentId = configuredDefaultP;
        lockState = LockState.IDLE;
        currentEvent = null;
        cooldownState = null;

        for (int segmentId = 0; segmentId < defaultP; segmentId++) {
            int ownerNodeId = segmentId + 1;
            activeOwnerBySegment.put(segmentId, ownerNodeId);
            allOwnerBySegment.put(segmentId, ownerNodeId);
        }
        if (dynamicMembershipEnabled) {
            parseOwnerCandidates(candidateProperty);
        }
        layouts.put(0, buildView(0, 0, null, 0));
    }

    private void parseOwnerCandidates(String candidateProperty) {
        LinkedHashSet<Integer> configured = new LinkedHashSet<>();
        if (candidateProperty == null || candidateProperty.trim().isEmpty()) {
            for (int ownerId = defaultP + 1; ownerId <= validatorCount; ownerId++) {
                configured.add(ownerId);
            }
        } else {
            for (String token : candidateProperty.split(",")) {
                String trimmed = token.trim();
                if (trimmed.isEmpty()) {
                    throw new IllegalArgumentException("Empty OLGR dynamic owner id");
                }
                int ownerId = Integer.parseInt(trimmed);
                if (!configured.add(ownerId)) {
                    throw new IllegalArgumentException("Duplicate OLGR dynamic owner id " + ownerId);
                }
            }
        }
        for (Integer ownerId : configured) {
            if (ownerId <= defaultP || ownerId > validatorCount) {
                throw new IllegalArgumentException(
                        "OLGR dynamic owner must be in [" + (defaultP + 1) + "," + validatorCount + "]: " + ownerId
                );
            }
            unusedOwnerCandidates.addLast(ownerId);
        }
    }

    public synchronized OLGRMembershipView layout(int year) {
        if (year < 0) {
            throw new IllegalArgumentException("OLGR Year must be non-negative");
        }
        OLGRMembershipView existing = layouts.get(year);
        if (existing != null) {
            return existing;
        }
        for (int nextYear = layouts.size(); nextYear <= year; nextYear++) {
            if (isTransitionBlockingYear(nextYear)) {
                return null;
            }
            OLGRMembershipView previous = layouts.get(nextYear - 1);
            int sequenceBase = previous.sequenceBase() + previous.sequenceMembers().size();
            Integer draining = drainingSegmentForYear(nextYear);
            int drainStage = draining == null ? 0 : nextYear - currentEvent.triggerYear;
            layouts.put(nextYear, buildView(nextYear, sequenceBase, draining, drainStage));
        }
        return layouts.get(year);
    }

    private boolean isTransitionBlockingYear(int year) {
        return currentEvent != null
                && year == currentEvent.triggerYear + 1
                && !currentEvent.membershipActivated;
    }

    private Integer drainingSegmentForYear(int year) {
        if (currentEvent == null
                || currentEvent.type != LockState.SHRINKING
                || !currentEvent.membershipActivated) {
            return null;
        }
        int stage = year - currentEvent.triggerYear;
        return stage >= 1 && stage <= 3 ? currentEvent.changedSegmentId : null;
    }

    private OLGRMembershipView buildView(int year, int sequenceBase, Integer drainingSegmentId, int drainStage) {
        List<Integer> realMembers = new ArrayList<>(activeOwnerBySegment.keySet());
        List<Integer> barrierMembers = new ArrayList<>(realMembers);
        List<Integer> sequenceMembers = new ArrayList<>(realMembers);
        if (drainingSegmentId != null) {
            // Drain D1-D3 仍然是共识生命周期块：必须广播、投票、形成 QC，并阻塞对应
            // Year barrier，直到退出链完成 D3。它们不承载用户交易，也不占全局提交
            // sequence；否则 Segment 在 D3 后 dormant 时，尚未 Three-Chain commit 的 D1
            // 会永久留下 sequence 空洞，阻塞其它 Segment 已经完成的 logical commit。
            barrierMembers.add(drainingSegmentId);
        }
        return new OLGRMembershipView(
                year,
                membershipVersion,
                sequenceBase,
                realMembers,
                barrierMembers,
                sequenceMembers,
                allOwnerBySegment,
                drainingSegmentId,
                drainStage,
                mode
        );
    }

    public synchronized TriggerResult observeValidatedProposal(OLGRBFTBlock block, long time) {
        if (block == null) {
            return new TriggerResult(TriggerOutcome.NONE, currentLockEventSnapshot());
        }
        return observeValidatedProposal(
                block.getId(),
                block.getYear(),
                block.getSegmentId(),
                block.getBlockKind(),
                block.getTransactionCount(),
                time
        );
    }

    /** 纯状态机入口，供单元测试在不创建网络节点/区块对象时验证扩缩容边界。 */
    public synchronized TriggerResult observeValidatedProposal(
            int blockId,
            int year,
            int segmentId,
            OLGRBlockKind blockKind,
            int transactionCount,
            long time
    ) {
        // 固定 P 对照实验仍会让每个 validator 完成完整 proposal 校验，但这里必须在
        // 记录 blockId、缩容 Year 样本或诊断之前直接返回。这样满块不会扩容，低负载
        // 不会累计 streak，也不会让长实验为无效触发永久保存 observed blockId。
        if (!dynamicMembershipEnabled) {
            return new TriggerResult(TriggerOutcome.NONE, null);
        }
        if (!observedProposalBlockIds.add(blockId)) {
            return new TriggerResult(TriggerOutcome.NONE, currentLockEventSnapshot());
        }
        OLGRMembershipView view = layout(year);
        if (view == null || !view.isRealMember(segmentId)) {
            return new TriggerResult(TriggerOutcome.NONE, currentLockEventSnapshot());
        }
        if (blockKind != OLGRBlockKind.REAL && blockKind != OLGRBlockKind.TIMEOUT_PLACEHOLDER) {
            return new TriggerResult(TriggerOutcome.NONE, currentLockEventSnapshot());
        }

        // 扩容仍由单个普通满块立即触发，优先级高于 Year 级缩容采样。TS Segment 0
        // 不代表普通交易分片压力，因此即使满块也不能扩容；NORMAL 模式的 Segment 0
        // 则仍是普通 Segment，可以按历史规则触发。
        if (isLoadBearingSegment(view, segmentId)
                && blockKind == OLGRBlockKind.REAL
                && transactionCount >= SCALE_UP_THRESHOLD) {
            if (lockState != LockState.IDLE) {
                recordSuppressed(blockId, year, segmentId, transactionCount, time, "SUPPRESSED_DURING_" + lockState);
                return new TriggerResult(TriggerOutcome.SUPPRESSED, currentLockEventSnapshot());
            }
            resetShrinkTracking(time, year, "FULL_REAL_BLOCK_EXPANSION_PRIORITY");
            LifecycleEvent event = beginJoin(blockId, year, segmentId, transactionCount, time, view.realMemberCount());
            return new TriggerResult(TriggerOutcome.JOIN_STARTED, snapshot(event));
        }

        // 成员锁期间的低负载观察不累计也不排队。锁释放以后必须从新的第一个
        // 完整合格 Year 重新计数，不能使用 JOIN/SHRINK/COOLDOWN 期间的历史报告。
        if (lockState != LockState.IDLE || view.realMemberCount() <= defaultP) {
            resetShrinkTracking(time, year,
                    lockState == LockState.IDLE ? "AT_DEFAULT_P" : "MEMBERSHIP_LOCK_" + lockState);
            return new TriggerResult(TriggerOutcome.NONE, currentLockEventSnapshot());
        }

        YearShrinkLoadState yearState = shrinkLoadByYear.computeIfAbsent(
                year,
                ignored -> new YearShrinkLoadState(view)
        );
        yearState.record(new ProposalLoadReport(blockId, segmentId, blockKind, transactionCount));
        if (!yearState.isComplete()) {
            return new TriggerResult(TriggerOutcome.NONE, currentLockEventSnapshot());
        }

        shrinkLoadByYear.remove(year);
        return evaluateCompleteShrinkYear(yearState, time);
    }

    /**
     * 只有完整收齐同一 YearLayout 的全部 real proposal 后才评价缩容。TS Segment 的
     * 交易仍计入 Year 总量，但不参加“所有普通块都低于阈值”的检查；普通 placeholder
     * 会直接否决本 Year，避免把网络/进度异常误判为持续低业务负载。
     */
    private TriggerResult evaluateCompleteShrinkYear(YearShrinkLoadState yearState, long time) {
        int year = yearState.year;
        if (year <= lastEvaluatedShrinkYear) {
            return new TriggerResult(TriggerOutcome.NONE, currentLockEventSnapshot());
        }
        if (shrinkStreakMembershipVersion != -1L
                && shrinkStreakMembershipVersion != yearState.membershipVersion) {
            resetShrinkTracking(time, year, "MEMBERSHIP_VERSION_CHANGED");
        }
        if (lastEvaluatedShrinkYear >= 0 && year != lastEvaluatedShrinkYear + 1) {
            resetShrinkTracking(time, year, "NON_CONTIGUOUS_YEAR");
        }

        lastEvaluatedShrinkYear = year;
        shrinkStreakMembershipVersion = yearState.membershipVersion;
        int yearTxnThreshold = yearState.expectedSegments.size() * SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER;
        IntPredicate loadBearing = segmentId -> isLoadBearingSegment(yearState.view, segmentId);
        ProposalLoadReport triggerReport = yearState.highestNormalRealReport(loadBearing);
        boolean normalPlaceholder = yearState.hasNormalPlaceholder(loadBearing);
        boolean allNormalRealBlocksBelowThreshold =
                yearState.allNormalRealBlocksBelowThreshold(loadBearing);
        boolean qualified = !normalPlaceholder
                && triggerReport != null
                && allNormalRealBlocksBelowThreshold
                && yearState.totalTransactionCount() < yearTxnThreshold;

        if (!qualified) {
            String reason;
            if (normalPlaceholder) {
                reason = "NORMAL_PLACEHOLDER_DISQUALIFIED";
            } else if (triggerReport == null) {
                reason = "NO_NORMAL_REAL_BLOCK";
            } else if (!allNormalRealBlocksBelowThreshold) {
                reason = "NORMAL_REAL_BLOCK_AT_OR_ABOVE_" + SCALE_DOWN_THRESHOLD_EXCLUSIVE;
            } else {
                reason = "YEAR_TOTAL_NOT_BELOW_P_TIMES_" + SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER;
            }
            resetShrinkTracking(time, year, reason, yearState.totalTransactionCount(), yearTxnThreshold);
            // 当前 Year 已完成评价；保留 lastEvaluatedYear，确保下一 Year 才能重新从 1 开始。
            lastEvaluatedShrinkYear = year;
            shrinkStreakMembershipVersion = yearState.membershipVersion;
            return new TriggerResult(TriggerOutcome.NONE, currentLockEventSnapshot());
        }

        consecutiveLowLoadYears++;
        recordShrinkStreak(
                yearState,
                triggerReport,
                time,
                "SHRINK_STREAK_YEAR_" + consecutiveLowLoadYears + "_OF_" + SCALE_DOWN_CONSECUTIVE_YEARS,
                "ALL_NORMAL_REAL_BLOCKS_BELOW_" + SCALE_DOWN_THRESHOLD_EXCLUSIVE
                        + "_AND_YEAR_TOTAL_BELOW_P_TIMES_" + SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER,
                yearTxnThreshold
        );
        if (consecutiveLowLoadYears < SCALE_DOWN_CONSECUTIVE_YEARS) {
            return new TriggerResult(TriggerOutcome.NONE, currentLockEventSnapshot());
        }

        LifecycleEvent event = beginShrink(
                triggerReport.blockId,
                year,
                triggerReport.segmentId,
                triggerReport.transactionCount,
                time,
                yearState.expectedSegments.size()
        );
        recordShrinkStreak(
                yearState,
                triggerReport,
                time,
                "SHRINK_TRIGGERED",
                "FIVE_CONSECUTIVE_LOW_LOAD_YEARS",
                yearTxnThreshold
        );
        clearShrinkTrackingState();
        return new TriggerResult(TriggerOutcome.SHRINK_STARTED, snapshot(event));
    }

    private boolean isLoadBearingSegment(OLGRMembershipView view, int segmentId) {
        return view.isRealMember(segmentId)
                && (mode != OLGRBFTMode.TS || segmentId != 0);
    }

    private LifecycleEvent beginJoin(
            int triggerBlockId,
            int triggerYear,
            int triggerSegmentId,
            int triggerTransactionCount,
            long time,
            int oldP
    ) {
        int segmentId;
        int ownerNodeId;
        boolean fresh;
        if (!dormantSegments.isEmpty()) {
            segmentId = dormantSegments.removeLast();
            ownerNodeId = allOwnerBySegment.get(segmentId);
            fresh = false;
        } else {
            Integer candidate = unusedOwnerCandidates.pollFirst();
            if (candidate == null) {
                diagnostics.add(new DiagnosticRecord(
                        -1L,
                        time,
                        "CAPACITY_EXHAUSTED",
                        "TRIGGER_REJECTED",
                        triggerYear,
                        triggerSegmentId,
                        triggerBlockId,
                        triggerTransactionCount,
                        oldP,
                        oldP,
                        membershipVersion,
                        -1,
                        -1,
                        lockState.name(),
                        "NO_UNUSED_DYNAMIC_OWNER",
                        0,
                        0,
                        barrierReportsByYear.getOrDefault(triggerYear, Collections.emptySet()).size(),
                        oldP,
                        "",
                        -1,
                        -1,
                        -1,
                        0,
                        0,
                        consecutiveLowLoadYears,
                        SCALE_DOWN_CONSECUTIVE_YEARS,
                        SCALE_DOWN_THRESHOLD_EXCLUSIVE,
                        -1,
                        oldP * SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER
                ));
                throw new IllegalStateException(
                        "OLGR dynamic owner capacity exhausted after full block " + triggerBlockId
                );
            }
            segmentId = nextSegmentId++;
            ownerNodeId = candidate;
            allOwnerBySegment.put(segmentId, ownerNodeId);
            fresh = true;
        }
        currentEvent = new LifecycleEvent(
                nextEventId++,
                LockState.JOINING,
                triggerYear,
                triggerSegmentId,
                triggerBlockId,
                triggerTransactionCount,
                oldP,
                oldP + 1,
                segmentId,
                ownerNodeId,
                fresh
        );
        lockState = LockState.JOINING;
        startedJoinEventCount++;
        record(currentEvent, time, "JOIN", "LOCK_ACQUIRED", "FULL_REAL_BLOCK");
        return currentEvent;
    }

    private LifecycleEvent beginShrink(
            int triggerBlockId,
            int triggerYear,
            int triggerSegmentId,
            int triggerTransactionCount,
            long time,
            int oldP
    ) {
        if (dynamicActivationOrder.isEmpty()) {
            throw new IllegalStateException("OLGR cannot shrink below the configured default P=" + defaultP);
        }
        int segmentId = dynamicActivationOrder.get(dynamicActivationOrder.size() - 1);
        int ownerNodeId = allOwnerBySegment.get(segmentId);
        if (mode == OLGRBFTMode.TS && segmentId == 0) {
            throw new IllegalStateException("OLGR TS Segment 0 must never be removed");
        }
        currentEvent = new LifecycleEvent(
                nextEventId++,
                LockState.SHRINKING,
                triggerYear,
                triggerSegmentId,
                triggerBlockId,
                triggerTransactionCount,
                oldP,
                oldP - 1,
                segmentId,
                ownerNodeId,
                false
        );
        lockState = LockState.SHRINKING;
        startedShrinkEventCount++;
        record(currentEvent, time, "SHRINK", "LOCK_ACQUIRED", "FIVE_CONSECUTIVE_LOW_LOAD_YEARS");
        return currentEvent;
    }

    private void resetShrinkTracking(long time, int year, String reason) {
        resetShrinkTracking(time, year, reason, -1, -1);
    }

    private void resetShrinkTracking(
            long time,
            int year,
            String reason,
            int yearTotalTxnCount,
            int yearTxnThreshold
    ) {
        if (consecutiveLowLoadYears > 0 || !shrinkLoadByYear.isEmpty()) {
            diagnostics.add(shrinkDiagnostic(
                    time,
                    "SHRINK_STREAK_RESET",
                    year,
                    null,
                    reason,
                    yearTotalTxnCount,
                    yearTxnThreshold
            ));
        }
        clearShrinkTrackingState();
    }

    private void clearShrinkTrackingState() {
        shrinkLoadByYear.clear();
        consecutiveLowLoadYears = 0;
        lastEvaluatedShrinkYear = -1;
        shrinkStreakMembershipVersion = -1L;
    }

    private void recordShrinkStreak(
            YearShrinkLoadState yearState,
            ProposalLoadReport triggerReport,
            long time,
            String phase,
            String reason,
            int yearTxnThreshold
    ) {
        diagnostics.add(shrinkDiagnostic(
                time,
                phase,
                yearState.year,
                triggerReport,
                reason,
                yearState.totalTransactionCount(),
                yearTxnThreshold
        ));
    }

    private DiagnosticRecord shrinkDiagnostic(
            long time,
            String phase,
            int year,
            ProposalLoadReport triggerReport,
            String reason,
            int yearTotalTxnCount,
            int yearTxnThreshold
    ) {
        LifecycleEvent event = activeLockEvent();
        CooldownSnapshot cooldown = currentCooldown();
        return new DiagnosticRecord(
                event == null ? -1L : event.eventId,
                time,
                "SHRINK",
                phase,
                year,
                triggerReport == null ? -1 : triggerReport.segmentId,
                triggerReport == null ? -1 : triggerReport.blockId,
                triggerReport == null ? -1 : triggerReport.transactionCount,
                activeOwnerBySegment.size(),
                activeOwnerBySegment.size(),
                membershipVersion,
                event == null ? -1 : event.changedSegmentId,
                event == null ? -1 : event.ownerNodeId,
                lockState.name(),
                reason,
                event == null ? 0 : event.shrinkAcks.size(),
                event != null && event.type == LockState.SHRINKING ? validatorCount : 0,
                barrierReportsByYear.getOrDefault(year, Collections.emptySet()).size(),
                layouts.containsKey(year) ? layouts.get(year).realMemberCount() : 0,
                cooldown == null ? "" : cooldown.origin(),
                cooldown == null ? -1 : cooldown.baselineYear(),
                cooldown == null ? -1 : cooldown.firstProtectedYear(),
                cooldown == null ? -1 : cooldown.releaseYear(),
                cooldown == null ? 0 : cooldown.completedYears(),
                cooldown == null ? 0 : cooldown.remainingYears(),
                consecutiveLowLoadYears,
                SCALE_DOWN_CONSECUTIVE_YEARS,
                SCALE_DOWN_THRESHOLD_EXCLUSIVE,
                yearTotalTxnCount,
                yearTxnThreshold
        );
    }

    private void recordSuppressed(
            int blockId,
            int year,
            int segmentId,
            int transactionCount,
            long time,
            String reason
    ) {
        if (!suppressedProposalBlockIds.add(blockId)) {
            return;
        }
        suppressedTriggerCount++;
        LifecycleEvent event = activeLockEvent();
        CooldownSnapshot cooldown = currentCooldown();
        diagnostics.add(new DiagnosticRecord(
                event == null ? -1L : event.eventId,
                time,
                "SUPPRESSED",
                "TRIGGER_REJECTED",
                year,
                segmentId,
                blockId,
                transactionCount,
                activeOwnerBySegment.size(),
                activeOwnerBySegment.size(),
                membershipVersion,
                event == null ? -1 : event.changedSegmentId,
                event == null ? -1 : event.ownerNodeId,
                lockState.name(),
                reason,
                event == null ? 0 : event.shrinkAcks.size(),
                event != null && event.type == LockState.SHRINKING ? validatorCount : 0,
                event == null ? 0 : barrierReportsByYear
                        .getOrDefault(event.triggerYear, Collections.emptySet()).size(),
                event == null ? 0 : event.oldP,
                cooldown == null ? "" : cooldown.origin(),
                cooldown == null ? -1 : cooldown.baselineYear(),
                cooldown == null ? -1 : cooldown.firstProtectedYear(),
                cooldown == null ? -1 : cooldown.releaseYear(),
                cooldown == null ? 0 : cooldown.completedYears(),
                cooldown == null ? 0 : cooldown.remainingYears(),
                consecutiveLowLoadYears,
                SCALE_DOWN_CONSECUTIVE_YEARS,
                SCALE_DOWN_THRESHOLD_EXCLUSIVE,
                -1,
                activeOwnerBySegment.size() * SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER
        ));
    }

    public synchronized MembershipAction recordBarrierComplete(int year, int reportingSegmentId, long time) {
        OLGRMembershipView view = layout(year);
        if (view == null || !view.isBarrierMember(reportingSegmentId)) {
            throw new IllegalStateException(
                    "Invalid OLGR barrier report year=" + year + " segment=" + reportingSegmentId
            );
        }
        barrierReportsByYear.computeIfAbsent(year, ignored -> new LinkedHashSet<>()).add(reportingSegmentId);
        if (cooldownState != null) {
            return handleCooldownBarrierComplete(year, time);
        }
        if (currentEvent == null) {
            return MembershipAction.none();
        }
        LifecycleEvent event = currentEvent;
        if (event.type == LockState.JOINING && year == event.triggerYear && !event.membershipActivated) {
            if (!reportsContainAllRealMembers(year)) {
                return MembershipAction.waitFor(snapshot(event));
            }
            if (event.freshJoin) {
                if (!event.bootstrapStarted) {
                    event.bootstrapStarted = true;
                    record(event, time, "JOIN", "BOOTSTRAP_START", "ALL_OLD_YEAR_REPORTS_MATCH");
                    return new MembershipAction(ActionType.START_FRESH_JOIN, snapshot(event), -1);
                }
                return MembershipAction.waitFor(snapshot(event));
            }
            activateJoin(event, time);
            return new MembershipAction(ActionType.START_NEXT_YEAR_FOR_ALL, snapshot(event), event.firstNormalYear);
        }
        if (event.type == LockState.SHRINKING && year == event.triggerYear && !event.membershipActivated) {
            if (!reportsContainAllRealMembers(year) || event.shrinkAcks.size() < validatorCount) {
                return MembershipAction.waitFor(snapshot(event));
            }
            activateShrink(event, time);
            return new MembershipAction(ActionType.START_NEXT_YEAR_FOR_ALL, snapshot(event), event.firstNormalYear);
        }
        if (event.type == LockState.JOINING
                && event.membershipActivated
                && year == event.firstNormalYear
                && reportsContainAllRealMembers(year)) {
            return startCooldown(event, year, time, "AFTER_JOIN_FIRST_NORMAL_YEAR");
        }
        return MembershipAction.none();
    }

    /**
     * lifecycle 已经安全完成后进入独立 cooldown。这里必须清空 currentEvent：
     * currentEvent 还会影响 drain owner/barrier 计算，而 cooldown 只负责禁止下一次成员变化，
     * 不能让已经 dormant 的 Segment 在后续固定 cooldown Year 中继续伪装成活动成员。
     */
    private MembershipAction startCooldown(
            LifecycleEvent event,
            int baselineYear,
            long time,
            String reason
    ) {
        if (event == null || cooldownState != null || lockState == LockState.IDLE) {
            throw new IllegalStateException("Invalid OLGR cooldown transition at Year " + baselineYear);
        }
        cooldownState = new CooldownState(event, baselineYear);
        currentEvent = null;
        lockState = LockState.COOLDOWN;
        clearShrinkTrackingState();
        record(event, time, eventType(event), "COOLDOWN_STARTED", reason);
        return MembershipAction.none();
    }

    private MembershipAction handleCooldownBarrierComplete(int year, long time) {
        CooldownState cooldown = cooldownState;
        if (cooldown == null) {
            return MembershipAction.none();
        }
        if (year <= cooldown.baselineYear || !reportsContainAllRealMembers(year)) {
            return MembershipAction.none();
        }
        if (year > cooldown.releaseYear) {
            throw new IllegalStateException(
                    "OLGR cooldown skipped release Year " + cooldown.releaseYear + " and reached " + year
            );
        }
        if (cooldown.completedYears.contains(year)) {
            return MembershipAction.none();
        }
        int expectedYear = cooldown.firstProtectedYear + cooldown.completedYears.size();
        if (year != expectedYear) {
            throw new IllegalStateException(
                    "OLGR cooldown Year completion is not contiguous: expected=" + expectedYear + " actual=" + year
            );
        }
        if (!cooldown.completedYears.add(year)) {
            return MembershipAction.none();
        }
        int completedCount = cooldown.completedYears.size();
        record(
                cooldown.sourceEvent,
                time,
                eventType(cooldown.sourceEvent),
                "COOLDOWN_YEAR_COMPLETED",
                "YEAR_" + completedCount + "_OF_" + OLGR_MEMBERSHIP_COOLDOWN_YEARS
        );
        if (year < cooldown.releaseYear) {
            return MembershipAction.none();
        }

        LifecycleEvent completedEvent = cooldown.sourceEvent;
        EventSnapshot completed = snapshot(completedEvent);
        record(
                completedEvent,
                time,
                eventType(completedEvent),
                "LOCK_RELEASED",
                OLGR_MEMBERSHIP_COOLDOWN_YEARS + "_FULL_YEARS_COMPLETE"
        );
        if (completedEvent.type == LockState.JOINING) {
            completedJoinEventCount++;
        } else if (completedEvent.type == LockState.SHRINKING) {
            completedShrinkEventCount++;
        } else {
            throw new IllegalStateException("Unsupported cooldown origin " + completedEvent.type);
        }
        cooldownState = null;
        lockState = LockState.IDLE;
        clearShrinkTrackingState();
        return new MembershipAction(ActionType.LOCK_RELEASED, completed, -1);
    }

    private boolean reportsContainAllRealMembers(int year) {
        OLGRMembershipView view = layouts.get(year);
        Set<Integer> reports = barrierReportsByYear.getOrDefault(year, Collections.emptySet());
        return view != null && reports.containsAll(view.realMembers());
    }

    public synchronized MembershipAction recordShrinkAck(int nodeId, long eventId, long time) {
        if (currentEvent == null
                || currentEvent.type != LockState.SHRINKING
                || currentEvent.eventId != eventId) {
            return MembershipAction.none();
        }
        if (nodeId < 1 || nodeId > validatorCount || !currentEvent.shrinkAcks.add(nodeId)) {
            return MembershipAction.none();
        }
        if (currentEvent.shrinkAcks.size() == validatorCount) {
            record(currentEvent, time, "SHRINK", "ALL_ACKS_RECEIVED", "VALIDATORS=" + validatorCount);
        }
        if (!currentEvent.membershipActivated
                && currentEvent.shrinkAcks.size() == validatorCount
                && reportsContainAllRealMembers(currentEvent.triggerYear)) {
            activateShrink(currentEvent, time);
            return new MembershipAction(
                    ActionType.START_NEXT_YEAR_FOR_ALL,
                    snapshot(currentEvent),
                    currentEvent.firstNormalYear
            );
        }
        return MembershipAction.none();
    }

    public synchronized MembershipAction completeFreshJoin(long eventId, int segmentId, long time) {
        if (currentEvent == null
                || currentEvent.type != LockState.JOINING
                || currentEvent.eventId != eventId
                || currentEvent.changedSegmentId != segmentId
                || !currentEvent.freshJoin) {
            return MembershipAction.none();
        }
        activateJoin(currentEvent, time);
        record(currentEvent, time, "JOIN", "JOIN_READY", "D3_QC_BUILT");
        return new MembershipAction(
                ActionType.START_NEXT_YEAR_FOR_ALL,
                snapshot(currentEvent),
                currentEvent.firstNormalYear
        );
    }

    private void activateJoin(LifecycleEvent event, long time) {
        if (event.membershipActivated) {
            return;
        }
        activeOwnerBySegment.put(event.changedSegmentId, event.ownerNodeId);
        dynamicActivationOrder.remove((Integer) event.changedSegmentId);
        dynamicActivationOrder.add(event.changedSegmentId);
        membershipVersion++;
        clearShrinkTrackingState();
        event.membershipActivated = true;
        event.firstNormalYear = event.triggerYear + 1;
        materializeTransitionYear(event.firstNormalYear);
        record(event, time, "JOIN", "MEMBERSHIP_ACTIVATED", event.freshJoin ? "FRESH" : "RESUME");
    }

    private void activateShrink(LifecycleEvent event, long time) {
        if (event.membershipActivated) {
            return;
        }
        activeOwnerBySegment.remove(event.changedSegmentId);
        dynamicActivationOrder.remove((Integer) event.changedSegmentId);
        membershipVersion++;
        clearShrinkTrackingState();
        event.membershipActivated = true;
        event.firstNormalYear = event.triggerYear + 1;
        materializeTransitionYear(event.firstNormalYear);
        record(event, time, "SHRINK", "MEMBERSHIP_ACTIVATED", "DRAIN_D1_SCHEDULED");
    }

    private void materializeTransitionYear(int year) {
        OLGRMembershipView previous = layouts.get(year - 1);
        if (previous == null || layouts.containsKey(year)) {
            throw new IllegalStateException("OLGR transition Year cannot be materialized: " + year);
        }
        int sequenceBase = previous.sequenceBase() + previous.sequenceMembers().size();
        Integer draining = drainingSegmentForYear(year);
        layouts.put(year, buildView(year, sequenceBase, draining, draining == null ? 0 : 1));
    }

    public synchronized MembershipAction completeDrainD3(long eventId, int segmentId, long time) {
        if (currentEvent == null
                || currentEvent.type != LockState.SHRINKING
                || currentEvent.eventId != eventId
                || currentEvent.changedSegmentId != segmentId) {
            return MembershipAction.none();
        }
        dormantSegments.addLast(segmentId);
        int drainD3Year = currentEvent.triggerYear + 3;
        return startCooldown(currentEvent, drainD3Year, time, "AFTER_SHRINK_D3_QC");
    }

    public synchronized boolean blocksAdvanceAfter(int completedYear) {
        return currentEvent != null
                && completedYear == currentEvent.triggerYear
                && !currentEvent.membershipActivated;
    }

    public synchronized EventSnapshot currentEvent() {
        return snapshot(currentEvent);
    }

    /** 当前 cooldown 只读状态，供 CSV/static stop summary 和测试使用。 */
    public synchronized CooldownSnapshot currentCooldown() {
        if (cooldownState == null) {
            return null;
        }
        return new CooldownSnapshot(
                eventType(cooldownState.sourceEvent),
                cooldownState.baselineYear,
                cooldownState.firstProtectedYear,
                cooldownState.releaseYear,
                cooldownState.completedYears.size(),
                OLGR_MEMBERSHIP_COOLDOWN_YEARS - cooldownState.completedYears.size()
        );
    }

    public synchronized LockState lockState() {
        return lockState;
    }

    public synchronized int defaultP() {
        return defaultP;
    }

    public synchronized int currentP() {
        return activeOwnerBySegment.size();
    }

    public synchronized boolean dynamicMembershipEnabled() {
        return dynamicMembershipEnabled;
    }

    public synchronized boolean isCurrentOwnerNode(int nodeId) {
        if (activeOwnerBySegment.containsValue(nodeId)) {
            return true;
        }
        return currentEvent != null
                && currentEvent.type == LockState.SHRINKING
                && currentEvent.ownerNodeId == nodeId;
    }

    public synchronized int currentSegmentForOwner(int nodeId) {
        for (Map.Entry<Integer, Integer> entry : activeOwnerBySegment.entrySet()) {
            if (entry.getValue() == nodeId) {
                return entry.getKey();
            }
        }
        if (currentEvent != null
                && currentEvent.type == LockState.SHRINKING
                && currentEvent.ownerNodeId == nodeId) {
            return currentEvent.changedSegmentId;
        }
        return -1;
    }

    public synchronized int ownerForSegment(int segmentId) {
        Integer owner = allOwnerBySegment.get(segmentId);
        if (owner == null) {
            throw new IllegalArgumentException("Unknown OLGR Segment " + segmentId);
        }
        return owner;
    }

    public synchronized long membershipVersion() {
        return membershipVersion;
    }

    /** 当前正在推进的 barrier 成员数；drain 期间比真实出块成员多一个。 */
    public synchronized int currentBarrierMemberCount() {
        return activeOwnerBySegment.size()
                + (currentEvent != null
                && currentEvent.type == LockState.SHRINKING
                && currentEvent.membershipActivated ? 1 : 0);
    }

    public synchronized long startedJoinEventCount() {
        return startedJoinEventCount;
    }

    public synchronized long completedJoinEventCount() {
        return completedJoinEventCount;
    }

    public synchronized long startedShrinkEventCount() {
        return startedShrinkEventCount;
    }

    public synchronized long completedShrinkEventCount() {
        return completedShrinkEventCount;
    }

    public synchronized long suppressedTriggerCount() {
        return suppressedTriggerCount;
    }

    public synchronized int currentShrinkStreak() {
        return consecutiveLowLoadYears;
    }

    public synchronized int lastEvaluatedShrinkYear() {
        return lastEvaluatedShrinkYear;
    }

    public synchronized List<Integer> configuredOwnerCandidatesSnapshot() {
        List<Integer> owners = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry : allOwnerBySegment.entrySet()) {
            if (entry.getKey() >= defaultP) {
                owners.add(entry.getValue());
            }
        }
        owners.addAll(unusedOwnerCandidates);
        return Collections.unmodifiableList(owners);
    }

    public synchronized List<DiagnosticRecord> drainDiagnostics() {
        List<DiagnosticRecord> snapshot = new ArrayList<>(diagnostics);
        diagnostics.clear();
        return snapshot;
    }

    public synchronized void recordLifecyclePhase(long eventId, long time, String phase, String reason) {
        if (currentEvent == null || currentEvent.eventId != eventId) {
            return;
        }
        record(currentEvent, time, currentEvent.type == LockState.JOINING ? "JOIN" : "SHRINK", phase, reason);
    }

    public synchronized SequenceSlot sequenceSlot(int sequenceNumber) {
        if (sequenceNumber <= 0) {
            return null;
        }
        for (OLGRMembershipView view : layouts.values()) {
            int first = view.sequenceBase() + 1;
            int last = view.sequenceBase() + view.sequenceMembers().size();
            if (sequenceNumber < first || sequenceNumber > last) {
                continue;
            }
            int index = sequenceNumber - first;
            return new SequenceSlot(view.year(), view.sequenceMembers().get(index));
        }
        return null;
    }

    private void record(LifecycleEvent event, long time, String type, String phase, String reason) {
        CooldownSnapshot cooldown = currentCooldown();
        diagnostics.add(new DiagnosticRecord(
                event.eventId,
                time,
                type,
                phase,
                event.triggerYear,
                event.triggerSegmentId,
                event.triggerBlockId,
                event.triggerTransactionCount,
                event.oldP,
                event.newP,
                membershipVersion,
                event.changedSegmentId,
                event.ownerNodeId,
                lockState.name(),
                reason,
                event.shrinkAcks.size(),
                event.type == LockState.SHRINKING ? validatorCount : 0,
                barrierReportsByYear.getOrDefault(event.triggerYear, Collections.emptySet()).size(),
                event.oldP,
                cooldown == null ? "" : cooldown.origin(),
                cooldown == null ? -1 : cooldown.baselineYear(),
                cooldown == null ? -1 : cooldown.firstProtectedYear(),
                cooldown == null ? -1 : cooldown.releaseYear(),
                cooldown == null ? 0 : cooldown.completedYears(),
                cooldown == null ? 0 : cooldown.remainingYears(),
                consecutiveLowLoadYears,
                SCALE_DOWN_CONSECUTIVE_YEARS,
                SCALE_DOWN_THRESHOLD_EXCLUSIVE,
                -1,
                activeOwnerBySegment.size() * SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER
        ));
    }

    private LifecycleEvent activeLockEvent() {
        return currentEvent != null
                ? currentEvent
                : cooldownState == null ? null : cooldownState.sourceEvent;
    }

    private EventSnapshot currentLockEventSnapshot() {
        return snapshot(activeLockEvent());
    }

    private String eventType(LifecycleEvent event) {
        if (event == null) {
            return "";
        }
        if (event.type == LockState.JOINING) {
            return "JOIN";
        }
        if (event.type == LockState.SHRINKING) {
            return "SHRINK";
        }
        throw new IllegalStateException("Unsupported lifecycle event type " + event.type);
    }

    private EventSnapshot snapshot(LifecycleEvent event) {
        if (event == null) {
            return null;
        }
        return new EventSnapshot(
                event.eventId,
                event.type,
                event.triggerYear,
                event.triggerSegmentId,
                event.triggerBlockId,
                event.triggerTransactionCount,
                event.oldP,
                event.newP,
                event.changedSegmentId,
                event.ownerNodeId,
                event.freshJoin,
                event.firstNormalYear
        );
    }

    private static final class ProposalLoadReport {
        private final int blockId;
        private final int segmentId;
        private final OLGRBlockKind blockKind;
        private final int transactionCount;

        private ProposalLoadReport(
                int blockId,
                int segmentId,
                OLGRBlockKind blockKind,
                int transactionCount
        ) {
            this.blockId = blockId;
            this.segmentId = segmentId;
            this.blockKind = blockKind;
            this.transactionCount = transactionCount;
        }

        private boolean sameProposal(ProposalLoadReport other) {
            return other != null
                    && blockId == other.blockId
                    && segmentId == other.segmentId
                    && blockKind == other.blockKind
                    && transactionCount == other.transactionCount;
        }
    }

    /**
     * 单个不可变 YearLayout 的负载汇总。这里按 Segment 保存唯一 proposal，而不是按
     * validator 保存；manager 是 JVM 内共享状态，100 个副本验证同一 block 时会先由
     * observedProposalBlockIds 幂等去重。若同一 Segment 出现第二个不同 proposal，说明
     * “每 Segment 每 Year 一个 proposal”的协议不变量已经破坏，必须立即失败而不能取后者覆盖。
     */
    private static final class YearShrinkLoadState {
        private final OLGRMembershipView view;
        private final int year;
        private final long membershipVersion;
        private final Set<Integer> expectedSegments;
        private final Map<Integer, ProposalLoadReport> reportsBySegment = new LinkedHashMap<>();

        private YearShrinkLoadState(OLGRMembershipView view) {
            this.view = view;
            this.year = view.year();
            this.membershipVersion = view.membershipVersion();
            this.expectedSegments = new LinkedHashSet<>(view.realMembers());
        }

        private void record(ProposalLoadReport report) {
            if (!expectedSegments.contains(report.segmentId)) {
                throw new IllegalStateException(
                        "OLGR shrink load report is not a real member: year=" + year
                                + " segment=" + report.segmentId
                );
            }
            ProposalLoadReport existing = reportsBySegment.get(report.segmentId);
            if (existing == null) {
                reportsBySegment.put(report.segmentId, report);
                return;
            }
            if (!existing.sameProposal(report)) {
                throw new IllegalStateException(
                        "Conflicting OLGR proposal reports for year=" + year
                                + " segment=" + report.segmentId
                                + " existingBlock=" + existing.blockId
                                + " newBlock=" + report.blockId
                );
            }
        }

        private boolean isComplete() {
            return reportsBySegment.keySet().containsAll(expectedSegments);
        }

        private int totalTransactionCount() {
            int total = 0;
            for (ProposalLoadReport report : reportsBySegment.values()) {
                total += report.transactionCount;
            }
            return total;
        }

        private boolean hasNormalPlaceholder(IntPredicate isLoadBearingSegment) {
            for (ProposalLoadReport report : reportsBySegment.values()) {
                if (isLoadBearingSegment.test(report.segmentId)
                        && report.blockKind == OLGRBlockKind.TIMEOUT_PLACEHOLDER) {
                    return true;
                }
            }
            return false;
        }

        private boolean allNormalRealBlocksBelowThreshold(IntPredicate isLoadBearingSegment) {
            boolean foundNormal = false;
            for (ProposalLoadReport report : reportsBySegment.values()) {
                if (!isLoadBearingSegment.test(report.segmentId)) {
                    continue;
                }
                foundNormal = true;
                if (report.blockKind != OLGRBlockKind.REAL
                        || report.transactionCount >= SCALE_DOWN_THRESHOLD_EXCLUSIVE) {
                    return false;
                }
            }
            return foundNormal;
        }

        /**
         * 选择本 Year 交易数最大的普通真实块作为诊断触发块。它最接近严格上界，
         * 因而一条记录即可直接证明“最重的普通块仍小于 20”；并列时取最小 SegmentId。
         */
        private ProposalLoadReport highestNormalRealReport(IntPredicate isLoadBearingSegment) {
            ProposalLoadReport selected = null;
            for (ProposalLoadReport report : reportsBySegment.values()) {
                if (!isLoadBearingSegment.test(report.segmentId)
                        || report.blockKind != OLGRBlockKind.REAL) {
                    continue;
                }
                if (selected == null
                        || report.transactionCount > selected.transactionCount
                        || (report.transactionCount == selected.transactionCount
                        && report.segmentId < selected.segmentId)) {
                    selected = report;
                }
            }
            return selected;
        }
    }

    /**
     * 生命周期事件完成后的成员稳定窗口。sourceEvent 仅用于保持同一个 EventId 和诊断上下文，
     * 不再参与 owner、drain 或 YearLayout 计算。
     */
    private static final class CooldownState {
        private final LifecycleEvent sourceEvent;
        private final int baselineYear;
        private final int firstProtectedYear;
        private final int releaseYear;
        private final Set<Integer> completedYears = new LinkedHashSet<>();

        private CooldownState(LifecycleEvent sourceEvent, int baselineYear) {
            this.sourceEvent = sourceEvent;
            this.baselineYear = baselineYear;
            this.firstProtectedYear = baselineYear + 1;
            this.releaseYear = baselineYear + OLGR_MEMBERSHIP_COOLDOWN_YEARS;
        }
    }

    private static final class LifecycleEvent {
        private final long eventId;
        private final LockState type;
        private final int triggerYear;
        private final int triggerSegmentId;
        private final int triggerBlockId;
        private final int triggerTransactionCount;
        private final int oldP;
        private final int newP;
        private final int changedSegmentId;
        private final int ownerNodeId;
        private final boolean freshJoin;
        private final Set<Integer> shrinkAcks = new LinkedHashSet<>();
        private boolean bootstrapStarted;
        private boolean membershipActivated;
        private int firstNormalYear = -1;

        private LifecycleEvent(
                long eventId,
                LockState type,
                int triggerYear,
                int triggerSegmentId,
                int triggerBlockId,
                int triggerTransactionCount,
                int oldP,
                int newP,
                int changedSegmentId,
                int ownerNodeId,
                boolean freshJoin
        ) {
            this.eventId = eventId;
            this.type = type;
            this.triggerYear = triggerYear;
            this.triggerSegmentId = triggerSegmentId;
            this.triggerBlockId = triggerBlockId;
            this.triggerTransactionCount = triggerTransactionCount;
            this.oldP = oldP;
            this.newP = newP;
            this.changedSegmentId = changedSegmentId;
            this.ownerNodeId = ownerNodeId;
            this.freshJoin = freshJoin;
        }
    }
}
