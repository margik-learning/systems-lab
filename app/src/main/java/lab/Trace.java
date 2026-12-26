package lab;

import java.lang.management.ManagementFactory;
import java.util.Locale;

/** The bill for one request: where its time went and what it used. One per request thread. */
public final class Trace {
    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final ThreadLocal<Trace> CURRENT = ThreadLocal.withInitial(Trace::new);

    private final long wallStart = System.nanoTime();
    private final long cpuStart = THREADS.getCurrentThreadCpuTime();
    private final long allocStart = THREADS.getCurrentThreadAllocatedBytes();

    public long poolNanos;   // waiting for a free database connection
    public long dbNanos;     // sending SQL and reading the rows
    public long remoteNanos; // waiting for another service
    public long jsonNanos;   // turning objects into JSON
    public int queries;
    public long bytesOut;

    static Trace start() { Trace t = new Trace(); CURRENT.set(t); return t; }
    public static Trace current() { return CURRENT.get(); }
    static void end() { CURRENT.remove(); }

    double wallMs() { return (System.nanoTime() - wallStart) / 1e6; }
    /** -1 on a virtual thread: Java 21 has no CPU clock for those. */
    double cpuMs() { return cpuStart < 0 ? -1 : (THREADS.getCurrentThreadCpuTime() - cpuStart) / 1e6; }
    long allocKb() { return (THREADS.getCurrentThreadAllocatedBytes() - allocStart) / 1024; }

    /** The standard Server-Timing header. Browser developer tools draw it for you. */
    public String header() {
        return String.format(Locale.ROOT,
            "total;dur=%.2f, pool;dur=%.2f, db;dur=%.2f;desc=\"%d queries\", remote;dur=%.2f, json;dur=%.2f, cpu;dur=%.2f",
            wallMs(), poolNanos / 1e6, dbNanos / 1e6, queries, remoteNanos / 1e6, jsonNanos / 1e6, cpuMs());
    }

    String logLine(String what) {
        return String.format(Locale.ROOT,
            "%s total=%.2fms pool=%.2fms db=%.2fms(%d queries) remote=%.2fms json=%.2fms cpu=%.2fms alloc=%dKB out=%dB thread=%s",
            what, wallMs(), poolNanos / 1e6, dbNanos / 1e6, queries, remoteNanos / 1e6, jsonNanos / 1e6,
            cpuMs(), allocKb(), bytesOut, Thread.currentThread().getName());
    }
}
