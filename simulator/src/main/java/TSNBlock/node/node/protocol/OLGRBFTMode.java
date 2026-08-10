package TSNBlock.node.node.protocol;

import java.util.Locale;

/**
 * OLGR-BFT transaction-routing mode selected once when the JVM starts.
 *
 * <p>{@link #NORMAL} preserves the original rotating-bucket behavior. {@link #TS} reserves
 * Segment 0 and bucket 0 for time-sensitive transactions while normal transactions rotate only
 * among the remaining segments.</p>
 */
public enum OLGRBFTMode {
    NORMAL,
    TS;

    /** Parses the public JVM property value and rejects typos instead of silently using NORMAL. */
    public static OLGRBFTMode parse(String configuredValue) {
        if (configuredValue == null) {
            throw new IllegalArgumentException("OLGR mode must not be null");
        }
        String normalized = configuredValue.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "NORMAL" -> NORMAL;
            case "TS" -> TS;
            default -> throw new IllegalArgumentException(
                    "Unsupported -Dtsn.study.olgrMode=" + configuredValue
                            + "; expected NORMAL or TS"
            );
        };
    }
}
