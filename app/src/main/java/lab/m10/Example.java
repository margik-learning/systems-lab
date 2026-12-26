package lab.m10;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.Collections;
import lab.Db;
import lab.Orders;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 10: a request with a known bill, a page that remembers too much, and the meters to read both. */
@RestController
class Example {
    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    private final Db db;
    private final Orders orders;
    private final Reply reply;
    private final com.zaxxer.hikari.HikariDataSource pool;
    private final Map<Integer, Semaphore> rooms = new ConcurrentHashMap<>();

    /** Orders seen by each visit. Nothing ever takes an entry out. */
    private final Map<Long, Orders.Order> seen = new ConcurrentHashMap<>();
    /** The same idea with a limit: the oldest of 10,000 entries makes room for the newest. */
    private final Map<Long, Orders.Order> recent = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Orders.Order> e) { return size() > 10_000; }
    });
    private final AtomicLong visits = new AtomicLong();

    Example(Db db, Orders orders, Reply reply, com.zaxxer.hikari.HikariDataSource pool) {
        this.db = db; this.orders = orders; this.reply = reply; this.pool = pool;
    }

    /**
     * The course's worked example as a real endpoint: 5 queries, 10 ms of CPU, 200 ms in all, 20 KB.
     * limit=70 answers 503 at once when 70 of these requests are already being worked on. 0 means no limit.
     */
    @GetMapping("/api/m10/example")
    ResponseEntity<byte[]> example(@RequestParam(defaultValue = "10") int cpu, @RequestParam(defaultValue = "5") int queries,
            @RequestParam(defaultValue = "200") int total, @RequestParam(defaultValue = "20") int kb,
            @RequestParam(defaultValue = "0") int limit) throws InterruptedException {
        Semaphore room = limit == 0 ? null : rooms.computeIfAbsent(limit, Semaphore::new);
        if (room != null && !room.tryAcquire()) return ResponseEntity.status(503).build();
        try {
            long start = System.nanoTime(), cpuEnd = THREADS.getCurrentThreadCpuTime() + cpu * 1_000_000L;
            db.withConnection(c -> {
                for (int i = 0; i < queries; i++)
                    Db.query(c, "SELECT name FROM products WHERE id = ?", rs -> rs.getString(1), 1 + (start + i) % 1000);
                return null;
            });
            long x = 1;
            while (THREADS.getCurrentThreadCpuTime() < cpuEnd) for (int i = 0; i < 1000; i++) x = x * 31 + i;
            long left = total - (System.nanoTime() - start) / 1_000_000;   // the rest is waiting, like a call to another team
            if (left > 0) Thread.sleep(left);
            return reply.json(Map.of("x", x, "body", "o".repeat(kb * 1024)));
        } finally { if (room != null) room.release(); }
    }

    /** An order page that remembers what each visit looked at. keep=all never forgets; keep=recent keeps 10,000. */
    @GetMapping("/api/m10/visit/{id}")
    ResponseEntity<byte[]> visit(@PathVariable long id, @RequestParam(defaultValue = "all") String keep) {
        Orders.Order o = orders.one(id);
        (keep.equals("all") ? seen : recent).put(visits.incrementAndGet(), o);
        return reply.json(o);
    }

    @PostMapping("/api/m10/forget")
    Map<String, Object> forget() { int n = seen.size(); seen.clear(); recent.clear(); System.gc(); return Map.of("forgot", n); }

    /** Totals since the app started. Read before and after a run, subtract, divide by requests. */
    @GetMapping("/api/m10/usage")
    Map<String, Object> usage() {
        var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        long gcs = 0, gcMs = 0;
        for (GarbageCollectorMXBean g : ManagementFactory.getGarbageCollectorMXBeans()) {
            gcs += Math.max(0, g.getCollectionCount()); gcMs += Math.max(0, g.getCollectionTime());
        }
        var p = pool.getHikariPoolMXBean();
        var out = new LinkedHashMap<String, Object>();
        out.put("cpuMs", os.getProcessCpuTime() / 1_000_000);
        out.put("allocatedKb", THREADS.getTotalThreadAllocatedBytes() / 1024);
        out.put("gcCount", gcs); out.put("gcMs", gcMs);
        out.put("heapUsedMb", ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() >> 20);
        out.put("threads", THREADS.getThreadCount());
        out.put("poolBusy", p == null ? 0 : p.getActiveConnections()); out.put("poolWaiting", p == null ? 0 : p.getThreadsAwaitingConnection());
        out.put("remembered", seen.size() + recent.size());
        return out;
    }
}
