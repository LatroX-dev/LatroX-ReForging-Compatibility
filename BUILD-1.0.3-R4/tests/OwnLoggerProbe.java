package net.latrox.reforging.loggingtest;

/** Regression fixture only: must never ship in the Companion. */
public final class OwnLoggerProbe {
    public static void run() {
        if (!OwnLoggerProbe.class.getModule().isNamed()) throw new AssertionError("Probe is not in the early named module");
        var log = org.slf4j.LoggerFactory.getLogger("ReForgingLoggingProbe");
        log.info("REFORGING_SLF4J_INFO_ROUTE_PROBE");
        log.warn("REFORGING_SLF4J_WARN_ROUTE_PROBE");
        log.error("REFORGING_SLF4J_ERROR_ROUTE_PROBE", new IllegalStateException("expected regression throwable"));
    }
}
