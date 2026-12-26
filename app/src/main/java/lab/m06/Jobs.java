package lab.m06;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lab.Db;
import lab.Remote;
import lab.Reply;
import lab.Trace;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/** Module 6: work done now, work done later, and the queue in between. No worker runs until you start one. */
@RestController("m06Jobs")
@RequestMapping("/api/m06")
class Jobs {
    record Job(long id, String kind, long order) {}

    private final Db db;
    private final Reply reply;
    private final RestClient other;
    private final ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor();
    /** A queue that lives only in this process. */
    private ExecutorService memory;

    Jobs(Db db, Remote remote, Reply reply) { this.db = db; this.reply = reply; this.other = remote.client(null); }

    private void mail(long order) {
        other.get().uri("/api/m06/out/limited/mail?order={o}", order).retrieve().body(String.class);
    }

    /** mail: now, memory or later. limit: refuse new orders when this many jobs are already waiting. */
    @PostMapping("/orders")
    ResponseEntity<byte[]> place(@RequestParam(defaultValue = "now") String mail, @RequestParam(defaultValue = "0") int limit) {
        if (limit > 0 && waitingUpTo(limit) >= limit) return ResponseEntity.status(503).header("Retry-After", "10").build();
        long order = db.withConnection(c -> {
            c.setAutoCommit(false);
            try {
                long id = Db.query(c, "INSERT INTO m06_orders DEFAULT VALUES RETURNING id", rs -> rs.getLong(1)).getFirst();
                // The order and its job are saved together: both or neither.
                if (mail.equals("later")) Sql.update(c, "INSERT INTO m06_jobs (kind, order_id) VALUES ('mail', ?)", id);
                c.commit();
                return id;
            } finally { c.rollback(); c.setAutoCommit(true); }
        });
        if (mail.equals("now")) {
            long t0 = System.nanoTime();
            mail(order);
            Trace.current().remoteNanos += System.nanoTime() - t0;
        }
        if (mail.equals("memory")) inMemory().submit(() -> mail(order));
        return reply.json(Map.of("order", order));
    }
    private synchronized ExecutorService inMemory() {
        if (memory == null) memory = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());
        return memory;
    }
    private int waitingUpTo(int limit) {
        return db.withConnection(c -> Db.query(c,
                "SELECT count(*) FROM (SELECT 1 FROM m06_jobs WHERE done_at IS NULL LIMIT ?) w", rs -> rs.getInt(1), limit)).getFirst();
    }

    @GetMapping("/queue")
    ResponseEntity<byte[]> queue() {
        return reply.json(db.withConnection(c -> Db.query(c, """
            SELECT (SELECT count(*) FROM m06_jobs WHERE done_at IS NULL),
                   (SELECT coalesce(round(extract(epoch FROM clock_timestamp() - min(created_at)), 1), 0) FROM m06_jobs WHERE done_at IS NULL),
                   (SELECT count(*) FROM m06_jobs WHERE done_at IS NOT NULL)""",
            rs -> Map.of("waiting", rs.getInt(1), "oldestSeconds", rs.getDouble(2), "done", rs.getInt(3)))).getFirst());
    }

    // --- Workers ---
    private volatile int generation;

    /** Sets how many workers run. leaseSeconds: when a job is given to someone else because nobody finished it. */
    @PostMapping("/workers")
    Map<String, Integer> workers(@RequestParam int count, @RequestParam(defaultValue = "30") int leaseSeconds) {
        int mine = ++generation;   // workers of an older generation stop after their current job
        for (int i = 0; i < count; i++) Thread.ofVirtual().name("worker-" + i).start(() -> run(mine, leaseSeconds));
        return Map.of("workers", count);
    }

    private void run(int mine, int lease) {
        try {
            while (generation == mine) {
                List<Job> got = db.withConnection(c -> Db.query(c, """
                    UPDATE m06_jobs SET taken_at = clock_timestamp(), tries = tries + 1
                    WHERE id = (SELECT id FROM m06_jobs
                                WHERE done_at IS NULL AND (taken_at IS NULL OR taken_at < clock_timestamp() - ? * interval '1 second')
                                ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED)
                    RETURNING id, kind, order_id""", rs -> new Job(rs.getLong(1), rs.getString(2), rs.getLong(3)), lease));
                if (got.isEmpty()) { Thread.sleep(50); continue; }
                Job j = got.getFirst();
                try {
                    if (j.kind().equals("mail")) mail(j.order()); else remoteSteps(List.of("stock", "invoice", "points"), 2);
                    db.withConnection(c -> Sql.update(c, "UPDATE m06_jobs SET done_at = clock_timestamp() WHERE id = ?", j.id()));
                } catch (Exception e) {   // not marked done, so it comes back when the lease ends
                    LoggerFactory.getLogger("worker").warn("job {} failed: {}", j.id(), e.getMessage());
                }
            }
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    // --- The module experiment: one operation, split in four ways ---
    private static final List<String> STEPS = List.of("price", "stock", "invoice", "points");

    /** local: four functions. seq, par: four remote calls. later: one call now, three from a queue. */
    @GetMapping("/split")
    ResponseEntity<byte[]> split(@RequestParam(defaultValue = "local") String how, @RequestParam(defaultValue = "2") int cpuMs)
            throws Exception {
        long t0 = System.nanoTime();
        switch (how) {
            case "local" -> { for (String s : STEPS) OtherTeams.work(s, cpuMs); }
            case "par" -> {
                var calls = STEPS.stream().<Callable<String>>map(s -> () -> step(s, cpuMs)).toList();
                for (var f : callers.invokeAll(calls)) f.get();
            }
            case "later" -> {
                step("price", cpuMs);
                Trace.current().remoteNanos += System.nanoTime() - t0;
                db.withConnection(c -> Sql.update(c, "INSERT INTO m06_jobs (kind, order_id) VALUES ('split', 0)"));
            }
            default -> remoteSteps(STEPS, cpuMs);
        }
        if (how.equals("seq") || how.equals("par")) Trace.current().remoteNanos += System.nanoTime() - t0;
        return reply.json(Map.of("how", how));
    }
    private void remoteSteps(List<String> steps, int cpuMs) { for (String s : steps) step(s, cpuMs); }
    private String step(String name, int cpuMs) {
        return other.get().uri("/api/m06/out/step/{n}?cpuMs={c}", name, cpuMs).retrieve().body(String.class);
    }

    /** Empties the module's tables, so that each run starts from nothing. */
    @PostMapping("/reset")
    String reset() {
        db.withConnection(c -> Sql.update(c, "TRUNCATE m06_orders, m06_jobs, m06_emails, m06_payments, m06_payments_once"));
        return "empty\n";
    }
}
