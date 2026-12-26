package lab.m05;

import java.io.FileInputStream;
import java.io.IOException;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 5: endpoints that use memory, threads, files and CPU in a controlled way. Nothing runs until you call it. */
@RestController
class Memory {
    private static final long MB = 1024 * 1024;
    private final Reply reply;

    Memory(Reply reply) { this.reply = reply; }

    // ---- where the memory is -------------------------------------------------------------

    /** What the process uses right now. gc=true collects first, so heapUsedMb is then close to live memory. */
    @GetMapping("/api/m05/memory")
    Map<String, Object> memory(@RequestParam(defaultValue = "false") boolean gc) throws IOException {
        if (gc) System.gc();
        var m = ManagementFactory.getMemoryMXBean();
        var os = (com.sun.management.UnixOperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        var out = new LinkedHashMap<String, Object>();
        out.put("heapUsedMb", m.getHeapMemoryUsage().getUsed() / MB);
        out.put("heapCommittedMb", m.getHeapMemoryUsage().getCommitted() / MB);
        out.put("heapMaxMb", m.getHeapMemoryUsage().getMax() / MB);
        out.put("classesAndCodeMb", m.getNonHeapMemoryUsage().getCommitted() / MB);
        out.put("directBuffersMb", ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class).stream()
                .filter(b -> b.getName().equals("direct")).mapToLong(BufferPoolMXBean::getMemoryUsed).sum() / MB);
        out.put("threads", ManagementFactory.getThreadMXBean().getThreadCount());
        out.put("processMb", procStatus("VmRSS") / 1024);
        out.put("reservedMb", procStatus("VmSize") / 1024);
        out.put("openFiles", os.getOpenFileDescriptorCount());
        out.put("maxFiles", os.getMaxFileDescriptorCount());
        long runs = 0, ms = 0;
        for (GarbageCollectorMXBean g : ManagementFactory.getGarbageCollectorMXBeans()) {
            runs += Math.max(0, g.getCollectionCount());
            ms += Math.max(0, g.getCollectionTime());
        }
        out.put("gcRuns", runs);
        out.put("gcMs", ms);
        out.put("allocatedMb", ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean())
                .getTotalThreadAllocatedBytes() / MB);
        out.put("processCpuMs", os.getProcessCpuTime() / 1_000_000);
        out.put("cpus", Runtime.getRuntime().availableProcessors());
        return out;
    }

    private static long procStatus(String key) throws IOException {
        Path p = Path.of("/proc/self/status");
        if (!Files.exists(p)) return 0; // macOS and Windows have no /proc
        for (String l : Files.readAllLines(p))
            if (l.startsWith(key + ":")) return Long.parseLong(l.replaceAll("\\D", ""));
        return 0;
    }

    /** The CPU limit of this container and how often it was hit. Works for cgroup v2 and v1. */
    @GetMapping("/api/m05/throttling")
    Map<String, Object> throttling() throws IOException {
        for (String f : List.of("/sys/fs/cgroup/cpu.stat", "/sys/fs/cgroup/cpu/cpu.stat")) {
            if (!Files.exists(Path.of(f))) continue;
            var out = new LinkedHashMap<String, Object>();
            for (String l : Files.readAllLines(Path.of(f))) {
                String[] kv = l.split(" ");
                if (kv[0].equals("nr_periods") || kv[0].equals("nr_throttled")) out.put(kv[0], Long.parseLong(kv[1]));
                if (kv[0].equals("throttled_usec")) out.put("throttledMs", Long.parseLong(kv[1]) / 1000);
                if (kv[0].equals("throttled_time")) out.put("throttledMs", Long.parseLong(kv[1]) / 1_000_000);
            }
            return out;
        }
        return Map.of("note", "no cgroup files on this system");
    }

    // ---- allocation and lifetime ---------------------------------------------------------

    private record Kept(long until, List<byte[]> data) {}
    private final Queue<Kept> kept = new ConcurrentLinkedQueue<>();

    /** Makes `kb` of 1 KB objects. They are garbage at once, or stay reachable for `keepMs`. */
    @GetMapping("/api/m05/alloc")
    ResponseEntity<byte[]> alloc(@RequestParam(defaultValue = "100") int kb, @RequestParam(defaultValue = "0") int keepMs) {
        var data = new ArrayList<byte[]>(kb);
        long sum = 0;
        for (int i = 0; i < kb; i++) {
            byte[] b = new byte[1008]; // 1,024 bytes with the object header
            b[i % 1008] = 1;
            data.add(b);
            sum += b[0];
        }
        long now = System.nanoTime();
        if (keepMs > 0) kept.add(new Kept(now + keepMs * 1_000_000L, data));
        for (Kept k; (k = kept.peek()) != null && k.until() < now; ) kept.remove(k);
        return reply.json(Map.of("kb", kb, "keepMs", keepMs, "sum", sum));
    }

    private final List<byte[]> ballast = Collections.synchronizedList(new ArrayList<>());

    /** Live memory that stays, like a cache that is full. mb=0 lets it go. */
    @PostMapping("/api/m05/hold")
    Map<String, Object> hold(@RequestParam int mb) {
        ballast.clear();
        for (int i = 0; i < mb * 1024; i++) ballast.add(new byte[1008]);
        return Map.of("heldMb", mb);
    }

    // ---- "recently viewed": a leak and its repair ----------------------------------------

    private final Map<String, byte[]> forever = new ConcurrentHashMap<>();
    private final Map<String, byte[]> latest = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) { return size() > 1000; }
    });
    private final AtomicLong visit = new AtomicLong();

    /** Builds a 20 KB product page. remember=no, forever (never removed) or latest (the 1,000 newest). */
    @GetMapping("/api/m05/products/{id}/view")
    ResponseEntity<byte[]> view(@PathVariable long id, @RequestParam(defaultValue = "no") String remember) {
        byte[] page = new byte[20 * 1024];
        page[(int) (id % page.length)] = 1;
        String visitKey = "visit-" + visit.incrementAndGet();
        if (remember.equals("forever")) forever.put(visitKey, page);
        if (remember.equals("latest")) latest.put(visitKey, page);
        return reply.json(Map.of("product", id, "pageBytes", page.length, "remembered", forever.size() + latest.size()));
    }

    // ---- threads, native memory, files ---------------------------------------------------

    private volatile boolean release;

    /** Starts `count` threads that only wait. `depth` nested calls make each one use more of its stack. count=0 ends them all. */
    @PostMapping("/api/m05/threads")
    Map<String, Object> threads(@RequestParam int count, @RequestParam(defaultValue = "0") int depth) {
        release = count == 0;
        for (int i = 0; i < count; i++) {
            Thread t = new Thread(() -> deep(depth), "parked-" + i);
            t.setDaemon(true);
            t.start();
        }
        return Map.of("started", count);
    }

    private long deep(int n) {
        if (n > 0) return deep(n - 1) + n;
        while (!release) LockSupport.parkNanos(200_000_000L);
        return 0;
    }

    private final List<ByteBuffer> direct = Collections.synchronizedList(new ArrayList<>());

    /** Memory outside the heap, as network and file libraries use it. mb=0 lets it go. */
    @PostMapping("/api/m05/direct")
    Map<String, Object> direct(@RequestParam int mb) {
        if (mb == 0) direct.clear(); else direct.add(ByteBuffer.allocateDirect(mb * (int) MB));
        return Map.of("addedMb", mb);
    }

    private static final Path EXPORT = Path.of(System.getProperty("java.io.tmpdir"), "m05-export.csv");

    /** Reads the first line of a small export file. close=false forgets to close it. */
    @GetMapping("/api/m05/export")
    ResponseEntity<byte[]> export(@RequestParam(defaultValue = "true") boolean close) throws IOException {
        if (!Files.exists(EXPORT)) Files.writeString(EXPORT, "order,total\n1,10.00\n");
        if (close) {
            try (var in = new FileInputStream(EXPORT.toFile())) { return firstByte(in); }
        }
        return firstByte(new FileInputStream(EXPORT.toFile()));
    }

    private ResponseEntity<byte[]> firstByte(FileInputStream in) throws IOException {
        return reply.json(Map.of("first", in.read()));
    }

    // ---- CPU with a gate -----------------------------------------------------------------

    private final Map<Integer, Semaphore> gates = new ConcurrentHashMap<>();

    /** A calculation that uses `ms` of CPU. gate=N lets only N of them run at once; the rest wait without using a core. */
    @GetMapping("/api/m05/price-check")
    ResponseEntity<byte[]> priceCheck(@RequestParam(defaultValue = "50") int ms, @RequestParam(defaultValue = "0") int gate)
            throws InterruptedException {
        if (gate == 0) return reply.json(Map.of("x", burn(ms)));
        Semaphore s = gates.computeIfAbsent(gate, Semaphore::new);
        s.acquire();
        try { return reply.json(Map.of("x", burn(ms))); } finally { s.release(); }
    }

    private static long burn(int ms) {
        var t = ManagementFactory.getThreadMXBean();
        long end = t.getCurrentThreadCpuTime() + ms * 1_000_000L, x = 1;
        while (t.getCurrentThreadCpuTime() < end) for (int i = 0; i < 1000; i++) x = x * 31 + i;
        return x;
    }
}
