package lab.m03;

import java.lang.management.ManagementFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import lab.Db;
import lab.Remote;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Small endpoints for module 3. Each one has exactly one thing that can fill up. */
@RestController
@RequestMapping("/api/m03")
class Workload {
    private final Reply reply;
    private final Db db;
    private final Remote remote;

    Workload(Reply reply, Db db, Remote remote) { this.reply = reply; this.db = db; this.remote = remote; }

    // One cashier. Everyone else stands in line, in order.
    private final Semaphore cashier = new Semaphore(1, true);

    /** Serves one request at a time. With vary=true a service takes `us` on average, sometimes far more. */
    @GetMapping("/cashier")
    ResponseEntity<byte[]> cashier(@RequestParam(defaultValue = "10000") long us,
                                   @RequestParam(defaultValue = "false") boolean vary) throws InterruptedException {
        long serve = vary ? (long) (-Math.log(1 - ThreadLocalRandom.current().nextDouble()) * us) : us;
        cashier.acquire();
        try { pause(serve); } finally { cashier.release(); }
        return reply.json(Map.of("served", "yes"));
    }

    private final Object lock = new Object();

    /** Works for `ms` while holding one lock that every request needs. The work is a wait, so it uses no CPU. */
    @GetMapping("/locked")
    ResponseEntity<byte[]> locked(@RequestParam(defaultValue = "10") int ms) throws InterruptedException {
        synchronized (lock) { Thread.sleep(ms); }
        return reply.json(Map.of("did", "locked", "ms", ms));
    }

    private volatile long frozenUntil;

    /** Answers in 5 ms, unless the endpoint is frozen. */
    @GetMapping("/steady")
    ResponseEntity<byte[]> steady() throws InterruptedException {
        long left = frozenUntil - System.nanoTime();
        if (left > 0) Thread.sleep(left / 1_000_000);
        Thread.sleep(5);
        return reply.json(Map.of("did", "steady"));
    }

    /** Freezes /steady for a while, like a long pause or a locked table. */
    @PostMapping("/freeze")
    Map<String, Object> freeze(@RequestParam(defaultValue = "2000") int ms) {
        frozenUntil = System.nanoTime() + ms * 1_000_000L;
        return Map.of("frozenForMs", ms);
    }

    // ---- The checkout from "The bottleneck moves". fixed=0 is the original; each number adds one fix.
    private final Object receiptLock = new Object();
    private final AtomicLong receipts = new AtomicLong();
    private long receipt;

    @GetMapping("/checkout/{id}")
    ResponseEntity<byte[]> checkout(@PathVariable long id, @RequestParam(defaultValue = "0") int fixed) {
        String customer;
        if (fixed < 1) {
            customer = db.withConnection(c -> { String name = customerOf(c, id); remote.call("risk", id); return name; });
        } else {
            customer = db.withConnection(c -> customerOf(c, id));   // fix 1: give the connection back first
            remote.call("risk", id);
        }
        if (fixed < 2) synchronized (receiptLock) { pause(2_000); receipt++; }
        else { pause(2_000); receipts.incrementAndGet(); }          // fix 2: the slow part no longer holds a lock
        long checksum = sign(fixed < 3 ? 2_000 : 200);              // fix 3: a cheaper signature
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("order", id); out.put("customer", customer); out.put("signed", checksum != 0);
        return reply.json(out);
    }

    private static String customerOf(Connection c, long id) throws SQLException {
        return Db.query(c, "SELECT c.name FROM orders o JOIN customers c ON c.id = o.customer_id WHERE o.id = ?",
                rs -> rs.getString(1), id).getFirst();
    }

    /** Uses about `us` microseconds of CPU. */
    private static long sign(long us) {
        var threads = ManagementFactory.getThreadMXBean();
        long end = threads.getCurrentThreadCpuTime() + us * 1000, x = 1;
        while (threads.getCurrentThreadCpuTime() < end) for (int i = 0; i < 1000; i++) x = x * 31 + i;
        return x | 1;
    }

    /** Waits without using the CPU, more exactly than Thread.sleep does for short times. */
    private static void pause(long us) {
        long until = System.nanoTime() + us * 1000, left;
        while ((left = until - System.nanoTime()) > 0) LockSupport.parkNanos(left);
    }
}
