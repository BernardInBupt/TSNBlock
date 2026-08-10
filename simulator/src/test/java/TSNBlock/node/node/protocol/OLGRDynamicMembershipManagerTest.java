package TSNBlock.node.node.protocol;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static TSNBlock.settings.SimulationConfiguration.OLGR_MEMBERSHIP_COOLDOWN_YEARS;

class OLGRDynamicMembershipManagerTest {
    private static final int SHRINK_THRESHOLD_EXCLUSIVE =
            OLGRDynamicMembershipManager.SCALE_DOWN_THRESHOLD_EXCLUSIVE;
    private static final int FULL_BLOCK_TXN_COUNT =
            OLGRDynamicMembershipManager.SCALE_UP_THRESHOLD;
    private final OLGRDynamicMembershipManager manager = OLGRDynamicMembershipManager.getInstance();
    private int nextProposalBlockId;

    @BeforeEach
    void reset() {
        manager.reset(2, 6, OLGRBFTMode.NORMAL, "3,4,5,6");
        nextProposalBlockId = 10_000;
    }

    @Test
    void fixedMembershipPreservesHistoricalSequenceFormula() {
        OLGRMembershipView year0 = manager.layout(0);
        OLGRMembershipView year1 = manager.layout(1);

        assertEquals(1, year0.sequenceNumber(0));
        assertEquals(2, year0.sequenceNumber(1));
        assertEquals(3, year1.sequenceNumber(0));
        assertEquals(4, year1.sequenceNumber(1));
        assertEquals(2, year1.sequenceBase());
    }

    @Test
    void fullBlockStartsOneJoinAndLockedTriggerIsDiscarded() {
        OLGRDynamicMembershipManager.TriggerResult first = manager.observeValidatedProposal(
                100,
                0,
                0,
                OLGRBlockKind.REAL,
                FULL_BLOCK_TXN_COUNT,
                10L
        );
        assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.JOIN_STARTED, first.outcome());
        assertEquals(2, first.event().changedSegmentId());
        assertEquals(3, first.event().ownerNodeId());
        assertNull(manager.layout(1), "join must freeze the next Year until D3 QC");

        OLGRDynamicMembershipManager.TriggerResult second = manager.observeValidatedProposal(
                101,
                0,
                1,
                OLGRBlockKind.REAL,
                FULL_BLOCK_TXN_COUNT,
                11L
        );
        assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.SUPPRESSED, second.outcome());
        assertEquals(OLGRDynamicMembershipManager.LockState.JOINING, manager.lockState());
        assertEquals(1L, manager.startedJoinEventCount());
        assertEquals(1L, manager.suppressedTriggerCount());
    }

    @Test
    void scaleUpUsesTheConfiguredMaximumBlockSizeBoundary() {
        assertEquals(256, FULL_BLOCK_TXN_COUNT);
        assertEquals(
                OLGRDynamicMembershipManager.TriggerOutcome.NONE,
                manager.observeValidatedProposal(
                        150, 0, 0, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT - 1, 1L
                ).outcome()
        );
        assertEquals(
                OLGRDynamicMembershipManager.TriggerOutcome.JOIN_STARTED,
                manager.observeValidatedProposal(
                        151, 0, 1, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 2L
                ).outcome()
        );
    }

    @Test
    void disabledDynamicMembershipKeepsFixedPForFullAndLowLoadBlocks() {
        manager.reset(2, 6, OLGRBFTMode.NORMAL, "3,4,5,6", false);

        assertFalse(manager.dynamicMembershipEnabled());
        assertEquals(
                OLGRDynamicMembershipManager.TriggerOutcome.NONE,
                manager.observeValidatedProposal(
                        160, 0, 0, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 1L
                ).outcome()
        );

        for (int year = 1; year <= OLGRDynamicMembershipManager.SCALE_DOWN_CONSECUTIVE_YEARS + 1; year++) {
            assertEquals(
                    OLGRDynamicMembershipManager.TriggerOutcome.NONE,
                    manager.observeValidatedProposal(
                            160 + year * 2, year, 0, OLGRBlockKind.REAL, 1, year * 10L
                    ).outcome()
            );
            assertEquals(
                    OLGRDynamicMembershipManager.TriggerOutcome.NONE,
                    manager.observeValidatedProposal(
                            161 + year * 2, year, 1, OLGRBlockKind.REAL, 1, year * 10L + 1L
                    ).outcome()
            );
        }

        assertEquals(2, manager.currentP());
        assertEquals(0L, manager.membershipVersion());
        assertEquals(OLGRDynamicMembershipManager.LockState.IDLE, manager.lockState());
        assertEquals(0L, manager.startedJoinEventCount());
        assertEquals(0L, manager.startedShrinkEventCount());
        assertEquals(0, manager.currentShrinkStreak());
        assertTrue(manager.drainDiagnostics().isEmpty());
        assertEquals(2, manager.layout(100).realMemberCount());
    }

    @Test
    void freshJoinStartsTenFullYearCooldownAfterFirstNormalBarrier() {
        OLGRDynamicMembershipManager.EventSnapshot event = startJoin();
        assertEquals(
                OLGRDynamicMembershipManager.ActionType.WAIT,
                manager.recordBarrierComplete(0, 0, 20L).type()
        );
        assertEquals(
                OLGRDynamicMembershipManager.ActionType.START_FRESH_JOIN,
                manager.recordBarrierComplete(0, 1, 21L).type()
        );

        OLGRDynamicMembershipManager.MembershipAction activated =
                manager.completeFreshJoin(event.eventId(), event.changedSegmentId(), 30L);
        assertEquals(OLGRDynamicMembershipManager.ActionType.START_NEXT_YEAR_FOR_ALL, activated.type());
        OLGRMembershipView year1 = manager.layout(1);
        assertNotNull(year1);
        assertEquals(3, year1.realMemberCount());
        assertEquals(5, year1.sequenceNumber(2));
        assertEquals(OLGRDynamicMembershipManager.LockState.JOINING, manager.lockState());

        manager.recordBarrierComplete(1, 0, 40L);
        manager.recordBarrierComplete(1, 1, 41L);
        assertEquals(
                OLGRDynamicMembershipManager.ActionType.NONE,
                manager.recordBarrierComplete(1, 2, 42L).type()
        );
        assertEquals(OLGRDynamicMembershipManager.LockState.COOLDOWN, manager.lockState());
        assertEquals(0L, manager.completedJoinEventCount());
        OLGRDynamicMembershipManager.CooldownSnapshot cooldown = manager.currentCooldown();
        assertNotNull(cooldown);
        assertEquals("JOIN", cooldown.origin());
        assertEquals(1, cooldown.baselineYear());
        assertEquals(2, cooldown.firstProtectedYear());
        assertEquals(1 + OLGR_MEMBERSHIP_COOLDOWN_YEARS, cooldown.releaseYear());

        for (int year = cooldown.firstProtectedYear(); year < cooldown.releaseYear(); year++) {
            completeBarrier(year, 3, 100L + year * 10L);
            assertEquals(OLGRDynamicMembershipManager.LockState.COOLDOWN, manager.lockState());
        }
        int releaseYear = cooldown.releaseYear();
        manager.recordBarrierComplete(releaseYear, 0, 200L);
        manager.recordBarrierComplete(releaseYear, 1, 201L);
        // 重复报告必须幂等，不能把第 10 个 cooldown Year 提前计数两次。
        manager.recordBarrierComplete(releaseYear, 1, 202L);
        assertEquals(
                OLGRDynamicMembershipManager.ActionType.LOCK_RELEASED,
                manager.recordBarrierComplete(releaseYear, 2, 203L).type()
        );
        assertEquals(OLGRDynamicMembershipManager.LockState.IDLE, manager.lockState());
        assertEquals(1L, manager.completedJoinEventCount());
        assertNull(manager.currentCooldown());
        List<OLGRDynamicMembershipManager.DiagnosticRecord> diagnostics = manager.drainDiagnostics();
        assertEquals(1L, diagnostics.stream().filter(row -> "COOLDOWN_STARTED".equals(row.phase())).count());
        assertEquals(
                OLGR_MEMBERSHIP_COOLDOWN_YEARS,
                diagnostics.stream().filter(row -> "COOLDOWN_YEAR_COMPLETED".equals(row.phase())).count()
        );
        assertEquals(1L, diagnostics.stream().filter(row -> "LOCK_RELEASED".equals(row.phase())).count());
    }

    @Test
    void fifthConsecutiveQualifiedYearStartsShrinkAndDrainDoesNotOccupySequence() {
        activateAndUnlockFreshJoin();
        int firstYear = firstYearAfterJoinCooldown();
        for (int offset = 0; offset < 4; offset++) {
            OLGRDynamicMembershipManager.TriggerResult result = observeRealYear(
                    firstYear + offset,
                    10L + offset * 10L,
                    8, 10, 10
            );
            assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.NONE, result.outcome());
            assertEquals(offset + 1, manager.currentShrinkStreak());
        }
        int year = firstYear + 4;
        OLGRDynamicMembershipManager.TriggerResult shrink = observeRealYear(year, 50L, 8, 10, 10);
        assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.SHRINK_STARTED, shrink.outcome());
        assertEquals(1, shrink.event().triggerSegmentId());
        assertEquals(10, shrink.event().triggerTransactionCount());
        assertEquals(2, shrink.event().changedSegmentId());

        for (int nodeId = 1; nodeId <= 6; nodeId++) {
            manager.recordShrinkAck(nodeId, shrink.event().eventId(), 60L + nodeId);
        }
        manager.recordBarrierComplete(year, 0, 70L);
        manager.recordBarrierComplete(year, 1, 71L);
        OLGRDynamicMembershipManager.MembershipAction transition = manager.recordBarrierComplete(year, 2, 72L);
        assertEquals(OLGRDynamicMembershipManager.ActionType.START_NEXT_YEAR_FOR_ALL, transition.type());

        OLGRMembershipView drainYear1 = manager.layout(year + 1);
        OLGRMembershipView drainYear2 = manager.layout(year + 2);
        OLGRMembershipView drainYear3 = manager.layout(year + 3);
        assertEquals(2, drainYear1.realMemberCount());
        assertEquals(3, drainYear1.barrierMemberCount());
        assertEquals(3, manager.currentBarrierMemberCount());
        assertTrue(drainYear1.isDrainingMember(2));
        assertFalse(drainYear1.isSequenceBearingMember(2));
        assertEquals(-1, drainYear1.sequenceNumber(2));
        assertEquals(2, drainYear1.sequenceMembers().size());
        assertFalse(OLGRBlockKind.DRAIN_DUMMY.occupiesGlobalSequence());
        assertEquals(1, drainYear1.drainStage());
        assertEquals(2, drainYear2.drainStage());
        assertEquals(3, drainYear3.drainStage());
        assertEquals(
                drainYear1.sequenceBase() + drainYear1.sequenceMembers().size(),
                drainYear2.sequenceBase(),
                "drain dummy must not reserve a global sequence slot"
        );

        manager.completeDrainD3(shrink.event().eventId(), 2, 80L);
        assertEquals(OLGRDynamicMembershipManager.LockState.COOLDOWN, manager.lockState());
        assertEquals(1L, manager.startedShrinkEventCount());
        assertEquals(0L, manager.completedShrinkEventCount());
        OLGRDynamicMembershipManager.CooldownSnapshot cooldown = manager.currentCooldown();
        assertNotNull(cooldown);
        assertEquals("SHRINK", cooldown.origin());
        assertEquals(year + 3, cooldown.baselineYear());
        assertEquals(year + 4, cooldown.firstProtectedYear());
        assertEquals(year + 3 + OLGR_MEMBERSHIP_COOLDOWN_YEARS, cooldown.releaseYear());
        OLGRMembershipView postDrain = manager.layout(cooldown.firstProtectedYear());
        assertEquals(2, postDrain.barrierMemberCount());
        assertEquals(2, manager.currentBarrierMemberCount());
        assertFalse(postDrain.isBarrierMember(2));
        assertFalse(manager.isCurrentOwnerNode(3));

        for (int protectedYear = cooldown.firstProtectedYear(); protectedYear < cooldown.releaseYear(); protectedYear++) {
            completeBarrier(protectedYear, 2, 300L + protectedYear * 10L);
            assertEquals(OLGRDynamicMembershipManager.LockState.COOLDOWN, manager.lockState());
        }
        completeBarrier(cooldown.releaseYear(), 2, 500L);
        assertEquals(OLGRDynamicMembershipManager.LockState.IDLE, manager.lockState());
        assertEquals(1L, manager.completedShrinkEventCount());
    }

    @Test
    void strictBlockAndYearThresholdsResetTheConsecutiveStreak() {
        assertEquals(20, SHRINK_THRESHOLD_EXCLUSIVE);
        assertEquals(20, OLGRDynamicMembershipManager.SCALE_DOWN_YEAR_TRANSACTION_MULTIPLIER);
        activateAndUnlockFreshJoin();
        int year = firstYearAfterJoinCooldown();
        observeRealYear(year, 1L, 8, 10, 10);
        assertEquals(1, manager.currentShrinkStreak());

        // 所有普通 REAL 都必须严格小于 20；任意一个等于 20 就否决整轮。
        observeRealYear(year + 1, 10L, SHRINK_THRESHOLD_EXCLUSIVE, 10, 10);
        assertEquals(0, manager.currentShrinkStreak());

        observeRealYear(year + 2, 20L, 8, 10, 10);
        assertEquals(1, manager.currentShrinkStreak());

        observeRealYear(year + 3, 30L, 19, 19, 19);
        assertEquals(2, manager.currentShrinkStreak());

        // 普通 placeholder 会否决该 Year，而不是按 0 笔帮助缩容。
        observeYear(
                year + 4,
                40L,
                new OLGRBlockKind[]{OLGRBlockKind.REAL, OLGRBlockKind.TIMEOUT_PLACEHOLDER, OLGRBlockKind.REAL},
                new int[]{8, 0, 1}
        );
        assertEquals(0, manager.currentShrinkStreak());
        assertEquals(OLGRDynamicMembershipManager.LockState.IDLE, manager.lockState());
    }

    @Test
    void missingYearAndConflictingSegmentReportAreRejectedOrReset() {
        activateAndUnlockFreshJoin();
        int year = firstYearAfterJoinCooldown();
        observeRealYear(year, 1L, 8, 10, 10);
        assertEquals(1, manager.currentShrinkStreak());

        // 跳过一个 Year 后，即使下一轮合格也只能重新成为第 1 轮。
        observeRealYear(year + 2, 20L, 8, 10, 10);
        assertEquals(1, manager.currentShrinkStreak());

        int conflictYear = year + 3;
        manager.observeValidatedProposal(
                nextProposalBlockId++, conflictYear, 0, OLGRBlockKind.REAL, 8, 30L
        );
        assertThrows(
                IllegalStateException.class,
                () -> manager.observeValidatedProposal(
                        nextProposalBlockId++, conflictYear, 0, OLGRBlockKind.REAL, 7, 31L
                )
        );
    }

    @Test
    void defaultMembershipDoesNotAccumulateAndFullBlockClearsExistingStreak() {
        observeRealYear(0, 1L, 1, 1);
        assertEquals(0, manager.currentShrinkStreak());

        activateAndUnlockFreshJoin();
        int year = firstYearAfterJoinCooldown();
        observeRealYear(year, 10L, 8, 10, 10);
        observeRealYear(year + 1, 20L, 8, 10, 10);
        assertEquals(2, manager.currentShrinkStreak());

        OLGRDynamicMembershipManager.TriggerResult join = manager.observeValidatedProposal(
                nextProposalBlockId++, year + 2, 0, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 30L
        );
        assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.JOIN_STARTED, join.outcome());
        assertEquals(0, manager.currentShrinkStreak());
    }

    @Test
    void capacityExhaustionFailsFast() {
        manager.reset(2, 2, OLGRBFTMode.NORMAL, "");
        assertThrows(
                IllegalStateException.class,
                () -> manager.observeValidatedProposal(
                        400, 0, 0, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 1L
                )
        );
        assertEquals("CAPACITY_EXHAUSTED", manager.drainDiagnostics().get(0).eventType());
    }

    @Test
    void invalidDynamicOwnerConfigurationFailsFast() {
        assertThrows(
                IllegalArgumentException.class,
                () -> manager.reset(2, 6, OLGRBFTMode.NORMAL, "3,3")
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> manager.reset(2, 6, OLGRBFTMode.NORMAL, "2")
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> manager.reset(2, 6, OLGRBFTMode.NORMAL, "7")
        );
    }

    @Test
    void fullBlockDuringShrinkIsSuppressedInsteadOfQueued() {
        activateAndUnlockFreshJoin();
        int firstYear = firstYearAfterJoinCooldown();
        OLGRDynamicMembershipManager.EventSnapshot shrink = qualifyFiveYears(
                firstYear,
                new int[]{8, 10, 10}
        ).event();
        int year = firstYear + 4;
        for (int nodeId = 1; nodeId <= 6; nodeId++) {
            manager.recordShrinkAck(nodeId, shrink.eventId(), 10L + nodeId);
        }
        manager.recordBarrierComplete(year, 0, 20L);
        manager.recordBarrierComplete(year, 1, 21L);
        manager.recordBarrierComplete(year, 2, 22L);

        OLGRDynamicMembershipManager.TriggerResult suppressed = manager.observeValidatedProposal(
                803, year + 1, 0, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 30L
        );
        assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.SUPPRESSED, suppressed.outcome());
        assertEquals(OLGRDynamicMembershipManager.LockState.SHRINKING, manager.lockState());
        assertEquals(1L, manager.startedShrinkEventCount());
        assertEquals(0L, manager.startedJoinEventCount() - manager.completedJoinEventCount());
        assertEquals(1L, manager.suppressedTriggerCount());
    }

    @Test
    void tsLayoutKeepsDedicatedBucketZeroAndRemapsNormalBuckets() {
        manager.reset(2, 4, OLGRBFTMode.TS, "3,4");
        OLGRMembershipView initial = manager.layout(0);
        assertEquals(0, initial.bucketId(99, true));
        assertEquals(0, initial.ownerSegmentForBucket(0));
        assertEquals(1, initial.ownerSegmentForBucket(1));

        OLGRDynamicMembershipManager.EventSnapshot event = manager.observeValidatedProposal(
                500, 0, 1, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 1L
        ).event();
        manager.recordBarrierComplete(0, 0, 2L);
        manager.recordBarrierComplete(0, 1, 3L);
        manager.completeFreshJoin(event.eventId(), event.changedSegmentId(), 4L);
        OLGRMembershipView expanded = manager.layout(1);
        assertEquals(0, expanded.ownerSegmentForBucket(0));
        assertTrue(expanded.ownerSegmentForBucket(1) != 0);
        assertTrue(expanded.ownerSegmentForBucket(2) != 0);

        completeBarrier(1, 3, 5L);
        assertEquals(OLGRDynamicMembershipManager.LockState.COOLDOWN, manager.lockState());
        OLGRMembershipView protectedYear = manager.layout(2);
        assertEquals(0, protectedYear.ownerSegmentForBucket(0));
        assertEquals(3, protectedYear.realMemberCount());
        assertEquals(
                OLGRDynamicMembershipManager.TriggerOutcome.NONE,
                manager.observeValidatedProposal(
                        501, 2, 0, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 10L
                ).outcome()
        );
    }

    @Test
    void tsSegmentFullBlockDoesNotExpandButNormalSegmentStillDoes() {
        manager.reset(2, 4, OLGRBFTMode.TS, "3,4");

        assertEquals(
                OLGRDynamicMembershipManager.TriggerOutcome.NONE,
                manager.observeValidatedProposal(
                        1000, 0, 0, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 1L
                ).outcome()
        );
        assertEquals(OLGRDynamicMembershipManager.LockState.IDLE, manager.lockState());

        OLGRDynamicMembershipManager.TriggerResult normalFullBlock = manager.observeValidatedProposal(
                1001, 0, 1, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 2L
        );
        assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.JOIN_STARTED, normalFullBlock.outcome());
        assertEquals(1, normalFullBlock.event().triggerSegmentId());
    }

    @Test
    void tsLoadCountsTowardYearTotalAndAllNormalBlocksMustBeBelowThreshold() {
        activateAndUnlockTsFreshJoin();
        int firstYear = firstYearAfterJoinCooldown();

        // 任一普通块达到 20 都会否决整轮，不能由另一个更小的普通块代表全部普通 Segment。
        for (int offset = 0; offset < 5; offset++) {
            observeRealYear(firstYear + offset, 10L + offset * 10L, 1, 19, 19, 20);
            assertEquals(0, manager.currentShrinkStreak());
        }

        // TS 交易数计入 Year 总量。P=4 时阈值为 80；23+19+19+19=80，
        // 等于阈值不满足严格小于条件。
        observeRealYear(firstYear + 5, 60L, 23, 19, 19, 19);
        assertEquals(0, manager.currentShrinkStreak());

        // 20+19+19+19=77<80，且全部普通 REAL 都严格小于 20；连续第 5 年才缩容。
        OLGRDynamicMembershipManager.TriggerResult shrink = null;
        for (int offset = 0; offset < 5; offset++) {
            shrink = observeRealYear(firstYear + 6 + offset, 100L + offset * 10L, 20, 19, 19, 19);
        }
        assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.SHRINK_STARTED, shrink.outcome());
        assertEquals(1, shrink.event().triggerSegmentId());
        assertEquals(19, shrink.event().triggerTransactionCount());
        assertEquals(3, shrink.event().changedSegmentId());
    }

    @Test
    void normalPlaceholderDisqualifiesYearWhileTsPlaceholderCanStillBeEvaluated() {
        activateAndUnlockTsFreshJoin();
        int year = firstYearAfterJoinCooldown();

        observeRealYear(year, 1L, 1, 8, 6, 5);
        assertEquals(1, manager.currentShrinkStreak());
        observeYear(
                year + 1,
                10L,
                new OLGRBlockKind[]{OLGRBlockKind.REAL, OLGRBlockKind.REAL,
                        OLGRBlockKind.TIMEOUT_PLACEHOLDER, OLGRBlockKind.REAL},
                new int[]{1, 8, 0, 5}
        );
        assertEquals(0, manager.currentShrinkStreak());

        // TS placeholder 不提供普通低块，但也不否决 Segment 1 的普通 REAL 低块。
        observeYear(
                year + 2,
                20L,
                new OLGRBlockKind[]{OLGRBlockKind.TIMEOUT_PLACEHOLDER, OLGRBlockKind.REAL,
                        OLGRBlockKind.REAL, OLGRBlockKind.REAL},
                new int[]{0, 8, 6, 5}
        );
        assertEquals(1, manager.currentShrinkStreak());
    }

    @Test
    void dormantSegmentResumesWithoutFreshBootstrap() {
        activateAndUnlockFreshJoin();
        int firstYear = firstYearAfterJoinCooldown();
        OLGRDynamicMembershipManager.EventSnapshot shrink = qualifyFiveYears(
                firstYear,
                new int[]{8, 10, 10}
        ).event();
        int year = firstYear + 4;
        for (int nodeId = 1; nodeId <= 6; nodeId++) {
            manager.recordShrinkAck(nodeId, shrink.eventId(), 10L + nodeId);
        }
        manager.recordBarrierComplete(year, 0, 20L);
        manager.recordBarrierComplete(year, 1, 21L);
        manager.recordBarrierComplete(year, 2, 22L);
        manager.layout(year + 1);
        manager.layout(year + 2);
        manager.layout(year + 3);
        manager.completeDrainD3(shrink.eventId(), shrink.changedSegmentId(), 30L);
        int releaseYear = year + 3 + OLGR_MEMBERSHIP_COOLDOWN_YEARS;
        for (int protectedYear = year + 4; protectedYear <= releaseYear; protectedYear++) {
            completeBarrier(protectedYear, 2, 30L + protectedYear * 10L);
        }
        int resumeYear = releaseYear + 1;
        manager.layout(resumeYear);

        OLGRDynamicMembershipManager.TriggerResult resume = manager.observeValidatedProposal(
                700, resumeYear, 0, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 240L
        );
        assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.JOIN_STARTED, resume.outcome());
        assertFalse(resume.event().freshJoin());
        assertEquals(shrink.changedSegmentId(), resume.event().changedSegmentId());
        assertEquals(OLGRDynamicMembershipManager.ActionType.WAIT,
                manager.recordBarrierComplete(resumeYear, 0, 241L).type());
        OLGRDynamicMembershipManager.MembershipAction resumed = manager.recordBarrierComplete(resumeYear, 1, 242L);
        assertEquals(OLGRDynamicMembershipManager.ActionType.START_NEXT_YEAR_FOR_ALL, resumed.type());
        assertEquals(3, manager.layout(resumeYear + 1).realMemberCount());
    }

    @Test
    void cooldownSuppressesBothDirectionsWithoutQueueAndAcceptsOnlyNewPostReleaseTrigger() {
        OLGRDynamicMembershipManager.EventSnapshot join = startJoin();
        manager.recordBarrierComplete(0, 0, 2L);
        manager.recordBarrierComplete(0, 1, 3L);
        manager.completeFreshJoin(join.eventId(), join.changedSegmentId(), 4L);
        completeBarrier(1, 3, 10L);
        assertEquals(OLGRDynamicMembershipManager.LockState.COOLDOWN, manager.lockState());
        long lockedVersion = manager.membershipVersion();

        assertEquals(
                OLGRDynamicMembershipManager.TriggerOutcome.SUPPRESSED,
                manager.observeValidatedProposal(
                        900, 2, 0, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 20L
                ).outcome()
        );
        manager.observeValidatedProposal(910, 3, 0, OLGRBlockKind.REAL, 8, 30L);
        assertEquals(
                OLGRDynamicMembershipManager.TriggerOutcome.NONE,
                manager.observeValidatedProposal(
                        911, 3, 1, OLGRBlockKind.REAL, 8, 31L
                ).outcome()
        );
        assertEquals(0, manager.currentShrinkStreak());
        assertEquals(lockedVersion, manager.membershipVersion());
        assertEquals(1L, manager.startedJoinEventCount());
        assertEquals(0L, manager.startedShrinkEventCount());

        for (int year = 2; year < 1 + OLGR_MEMBERSHIP_COOLDOWN_YEARS; year++) {
            completeBarrier(year, 3, 40L + year * 10L);
        }
        // 第 10 个保护 Year 尚未完成 barrier 时，满块仍必须被抑制。
        assertEquals(
                OLGRDynamicMembershipManager.TriggerOutcome.SUPPRESSED,
                manager.observeValidatedProposal(
                        920,
                        1 + OLGR_MEMBERSHIP_COOLDOWN_YEARS,
                        0,
                        OLGRBlockKind.REAL,
                        FULL_BLOCK_TXN_COUNT,
                        100L
                ).outcome()
        );
        completeBarrier(1 + OLGR_MEMBERSHIP_COOLDOWN_YEARS, 3, 110L);
        assertEquals(OLGRDynamicMembershipManager.LockState.IDLE, manager.lockState());
        assertEquals(lockedVersion, manager.membershipVersion());

        OLGRDynamicMembershipManager.TriggerResult postRelease = manager.observeValidatedProposal(
                930,
                2 + OLGR_MEMBERSHIP_COOLDOWN_YEARS,
                0,
                OLGRBlockKind.REAL,
                FULL_BLOCK_TXN_COUNT,
                120L
        );
        assertEquals(OLGRDynamicMembershipManager.TriggerOutcome.JOIN_STARTED, postRelease.outcome());
        assertEquals(2L, manager.startedJoinEventCount());
        assertTrue(manager.drainDiagnostics().stream().anyMatch(
                row -> "SUPPRESSED_DURING_COOLDOWN".equals(row.reason())
        ));
    }

    private OLGRDynamicMembershipManager.EventSnapshot startJoin() {
        return manager.observeValidatedProposal(
                1,
                0,
                0,
                OLGRBlockKind.REAL,
                FULL_BLOCK_TXN_COUNT,
                1L
        ).event();
    }

    private void activateAndUnlockFreshJoin() {
        OLGRDynamicMembershipManager.EventSnapshot event = startJoin();
        manager.recordBarrierComplete(0, 0, 2L);
        manager.recordBarrierComplete(0, 1, 3L);
        manager.completeFreshJoin(event.eventId(), event.changedSegmentId(), 4L);
        for (int year = 1; year <= 1 + OLGR_MEMBERSHIP_COOLDOWN_YEARS; year++) {
            completeBarrier(year, 3, 5L + year * 10L);
        }
        assertEquals(OLGRDynamicMembershipManager.LockState.IDLE, manager.lockState());
    }

    private void activateAndUnlockTsFreshJoin() {
        manager.reset(3, 6, OLGRBFTMode.TS, "4,5,6");
        OLGRDynamicMembershipManager.EventSnapshot event = manager.observeValidatedProposal(
                1300, 0, 1, OLGRBlockKind.REAL, FULL_BLOCK_TXN_COUNT, 1L
        ).event();
        manager.recordBarrierComplete(0, 0, 2L);
        manager.recordBarrierComplete(0, 1, 3L);
        manager.recordBarrierComplete(0, 2, 4L);
        manager.completeFreshJoin(event.eventId(), event.changedSegmentId(), 5L);
        for (int year = 1; year <= 1 + OLGR_MEMBERSHIP_COOLDOWN_YEARS; year++) {
            completeBarrier(year, 4, 10L + year * 10L);
        }
        assertEquals(OLGRDynamicMembershipManager.LockState.IDLE, manager.lockState());
    }

    private void completeBarrier(int year, int memberCount, long startTime) {
        for (int segmentId = 0; segmentId < memberCount; segmentId++) {
            manager.recordBarrierComplete(year, segmentId, startTime + segmentId);
        }
    }

    private OLGRDynamicMembershipManager.TriggerResult qualifyFiveYears(
            int firstYear,
            int[] transactionCounts
    ) {
        OLGRDynamicMembershipManager.TriggerResult result = null;
        for (int offset = 0; offset < OLGRDynamicMembershipManager.SCALE_DOWN_CONSECUTIVE_YEARS; offset++) {
            result = observeRealYear(firstYear + offset, 1_000L + offset * 10L, transactionCounts);
        }
        return result;
    }

    private OLGRDynamicMembershipManager.TriggerResult observeRealYear(
            int year,
            long startTime,
            int... transactionCounts
    ) {
        OLGRBlockKind[] kinds = new OLGRBlockKind[transactionCounts.length];
        for (int index = 0; index < kinds.length; index++) {
            kinds[index] = OLGRBlockKind.REAL;
        }
        return observeYear(year, startTime, kinds, transactionCounts);
    }

    private OLGRDynamicMembershipManager.TriggerResult observeYear(
            int year,
            long startTime,
            OLGRBlockKind[] kinds,
            int[] transactionCounts
    ) {
        assertEquals(kinds.length, transactionCounts.length);
        assertEquals(manager.layout(year).realMemberCount(), transactionCounts.length);
        OLGRDynamicMembershipManager.TriggerResult result = null;
        for (int segmentId = 0; segmentId < transactionCounts.length; segmentId++) {
            result = manager.observeValidatedProposal(
                    nextProposalBlockId++,
                    year,
                    segmentId,
                    kinds[segmentId],
                    transactionCounts[segmentId],
                    startTime + segmentId
            );
        }
        return result;
    }

    private int firstYearAfterJoinCooldown() {
        // Join 的首个正常 Year 为 Y1；Y1 不计入 cooldown，保护 Y2..Y(1+N)，
        // 因而 cooldown 解锁后可触发新成员事件的第一个 Year 是 Y(N+2)。
        return 2 + OLGR_MEMBERSHIP_COOLDOWN_YEARS;
    }
}
