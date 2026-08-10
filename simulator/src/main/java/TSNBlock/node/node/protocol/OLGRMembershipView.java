package TSNBlock.node.node.protocol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 某个 OLGR Year 的不可变成员与日志布局。
 *
 * <p>real、barrier、sequence 三个集合必须分开：退出中的 Segment 不再打包交易，但它的
 * drain dummy 仍然需要 QC 并参加 Year barrier；drain lifecycle block 不占全局 sequence，
 * 避免 dormant 后未提交的 dummy 阻塞用户可见提交前缀。所有节点只按该快照验证 proposal，
 * 运行中的 manager 绝不能回写已经开始的 Year。</p>
 */
public final class OLGRMembershipView {
    private final int year;
    private final long membershipVersion;
    private final int sequenceBase;
    private final List<Integer> realMembers;
    private final List<Integer> barrierMembers;
    private final List<Integer> sequenceMembers;
    private final Map<Integer, Integer> ownerBySegment;
    private final Map<Integer, Integer> sequenceIndexBySegment;
    private final Integer drainingSegmentId;
    private final int drainStage;
    private final OLGRBFTMode mode;

    public OLGRMembershipView(
            int year,
            long membershipVersion,
            int sequenceBase,
            List<Integer> realMembers,
            List<Integer> barrierMembers,
            List<Integer> sequenceMembers,
            Map<Integer, Integer> ownerBySegment,
            Integer drainingSegmentId,
            int drainStage,
            OLGRBFTMode mode
    ) {
        if (year < 0 || sequenceBase < 0 || realMembers == null || realMembers.isEmpty()) {
            throw new IllegalArgumentException("Invalid OLGR membership view year=" + year);
        }
        this.year = year;
        this.membershipVersion = membershipVersion;
        this.sequenceBase = sequenceBase;
        this.realMembers = immutableDistinct(realMembers, "realMembers");
        this.barrierMembers = immutableDistinct(barrierMembers, "barrierMembers");
        this.sequenceMembers = immutableDistinct(sequenceMembers, "sequenceMembers");
        this.ownerBySegment = Collections.unmodifiableMap(new LinkedHashMap<>(ownerBySegment));
        this.drainingSegmentId = drainingSegmentId;
        this.drainStage = drainStage;
        this.mode = mode;
        if (!this.barrierMembers.containsAll(this.realMembers)
                || !this.sequenceMembers.containsAll(this.realMembers)) {
            throw new IllegalArgumentException("OLGR real members must be barrier and sequence members");
        }
        if (drainingSegmentId == null) {
            if (drainStage != 0) {
                throw new IllegalArgumentException("OLGR non-drain Year cannot have drainStage=" + drainStage);
            }
        } else if (!this.barrierMembers.contains(drainingSegmentId)
                || this.realMembers.contains(drainingSegmentId)
                || this.sequenceMembers.contains(drainingSegmentId)
                || drainStage < 1
                || drainStage > 3) {
            // Drain D1-D3 必须只占 barrier：放回 real 会重新取得交易职责，放回 sequence
            // 会在 D3 后 dormant 时留下无法自然提交的永久全局序列空洞。
            throw new IllegalArgumentException(
                    "Invalid OLGR drain layout year=" + year
                            + " segment=" + drainingSegmentId
                            + " stage=" + drainStage
            );
        }
        Map<Integer, Integer> indexes = new LinkedHashMap<>();
        for (int index = 0; index < this.sequenceMembers.size(); index++) {
            indexes.put(this.sequenceMembers.get(index), index);
        }
        this.sequenceIndexBySegment = Collections.unmodifiableMap(indexes);
        for (Integer segmentId : this.barrierMembers) {
            if (!this.ownerBySegment.containsKey(segmentId)) {
                throw new IllegalArgumentException("Missing owner for OLGR Segment " + segmentId);
            }
        }
        if (mode == OLGRBFTMode.TS && !this.realMembers.contains(0)) {
            throw new IllegalArgumentException("OLGR TS membership must retain Segment 0");
        }
    }

    private static List<Integer> immutableDistinct(List<Integer> values, String label) {
        LinkedHashSet<Integer> distinct = new LinkedHashSet<>(values);
        if (distinct.size() != values.size()) {
            throw new IllegalArgumentException("Duplicate OLGR " + label + ": " + values);
        }
        return Collections.unmodifiableList(new ArrayList<>(values));
    }

    public int year() {
        return year;
    }

    public long membershipVersion() {
        return membershipVersion;
    }

    public int sequenceBase() {
        return sequenceBase;
    }

    public List<Integer> realMembers() {
        return realMembers;
    }

    public List<Integer> barrierMembers() {
        return barrierMembers;
    }

    public List<Integer> sequenceMembers() {
        return sequenceMembers;
    }

    public int realMemberCount() {
        return realMembers.size();
    }

    public int barrierMemberCount() {
        return barrierMembers.size();
    }

    public boolean isRealMember(int segmentId) {
        return realMembers.contains(segmentId);
    }

    public boolean isBarrierMember(int segmentId) {
        return barrierMembers.contains(segmentId);
    }

    public boolean isSequenceBearingMember(int segmentId) {
        return sequenceMembers.contains(segmentId);
    }

    public boolean isDrainingMember(int segmentId) {
        return drainingSegmentId != null && drainingSegmentId == segmentId;
    }

    public int drainStage() {
        return drainStage;
    }

    public int ownerNodeId(int segmentId) {
        Integer owner = ownerBySegment.get(segmentId);
        if (owner == null) {
            throw new IllegalArgumentException("Unknown OLGR Segment " + segmentId + " in Year " + year);
        }
        return owner;
    }

    public int segmentOwnedBy(int ownerNodeId) {
        for (Integer segmentId : barrierMembers) {
            if (ownerBySegment.get(segmentId) == ownerNodeId) {
                return segmentId;
            }
        }
        return -1;
    }

    public int sequenceNumber(int segmentId) {
        Integer index = sequenceIndexBySegment.get(segmentId);
        if (index == null) {
            return -1;
        }
        return sequenceBase + index + 1;
    }

    public OLGRTransactionRouter.SegmentType segmentType(int segmentId) {
        return mode == OLGRBFTMode.TS && segmentId == 0
                ? OLGRTransactionRouter.SegmentType.TS
                : OLGRTransactionRouter.SegmentType.NORMAL;
    }

    public int bucketCount() {
        return realMembers.size();
    }

    public int bucketId(int transactionId, boolean timeSensitive) {
        int p = realMembers.size();
        if (mode == OLGRBFTMode.TS) {
            if (timeSensitive) {
                return 0;
            }
            return 1 + Math.floorMod(transactionId, p - 1);
        }
        return Math.floorMod(transactionId, p);
    }

    public int ownerSegmentForBucket(int bucketId) {
        int p = realMembers.size();
        if (bucketId < 0 || bucketId >= p) {
            throw new IllegalArgumentException("Invalid OLGR bucket " + bucketId + " for P=" + p);
        }
        if (mode == OLGRBFTMode.TS) {
            if (bucketId == 0) {
                return 0;
            }
            List<Integer> normalSegments = new ArrayList<>();
            for (Integer segmentId : realMembers) {
                if (segmentId != 0) {
                    normalSegments.add(segmentId);
                }
            }
            return normalSegments.get(Math.floorMod(bucketId - 1 + year, normalSegments.size()));
        }
        return realMembers.get(Math.floorMod(bucketId + year, p));
    }

    public boolean belongsToSegment(int segmentId, int transactionId, boolean timeSensitive) {
        return isRealMember(segmentId)
                && ownerSegmentForBucket(bucketId(transactionId, timeSensitive)) == segmentId;
    }

    public int primaryAssignedBucket(int segmentId) {
        if (!isRealMember(segmentId)) {
            return -1;
        }
        for (int bucketId = 0; bucketId < bucketCount(); bucketId++) {
            if (ownerSegmentForBucket(bucketId) == segmentId) {
                return bucketId;
            }
        }
        throw new IllegalStateException("No OLGR bucket for Segment " + segmentId + " in Year " + year);
    }

    public Set<Integer> ownerNodeIds() {
        LinkedHashSet<Integer> owners = new LinkedHashSet<>();
        for (Integer segmentId : barrierMembers) {
            owners.add(ownerBySegment.get(segmentId));
        }
        return Collections.unmodifiableSet(owners);
    }
}
