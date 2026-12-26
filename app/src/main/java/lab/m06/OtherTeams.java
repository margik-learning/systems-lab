package lab.m06;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import lab.Db;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 6: services that belong to other teams. They run in the second copy of the app, on port 8090. */
@RestController("m06OtherTeams")
@RequestMapping("/api/m06/out")
class OtherTeams {
    private final Db db;
    OtherTeams(Db db) { this.db = db; }

    static int price(long id) { return 5 + (int) (id % 95); }

    /** Many prices in one answer. Takes 5 ms, like one price from /svc/price. */
    @GetMapping("/prices")
    Map<Long, Integer> prices(@RequestParam List<Long> ids) throws InterruptedException {
        Thread.sleep(5);
        Map<Long, Integer> out = new ConcurrentHashMap<>();
        for (long id : ids) out.put(id, price(id));
        return out;
    }

    /** Usually quick, sometimes slow, like most real services. */
    @GetMapping("/leaf")
    String leaf(@RequestParam(defaultValue = "10") int fastMs, @RequestParam(defaultValue = "500") int slowMs,
                @RequestParam(defaultValue = "1") double slowPercent) throws InterruptedException {
        leafCalls.incrementAndGet();
        Thread.sleep(ThreadLocalRandom.current().nextDouble(100) < slowPercent ? slowMs : fastMs);
        return "ok";
    }
    private final AtomicInteger leafCalls = new AtomicInteger();
    @GetMapping("/leaf-calls") int leafCalls() { return leafCalls.get(); }

    /** A piece of real work: uses the CPU for `cpuMs`. */
    @GetMapping("/step/{name}")
    String step(@PathVariable String name, @RequestParam(defaultValue = "2") int cpuMs) { return work(name, cpuMs); }

    static String work(String name, int cpuMs) {
        long end = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() + cpuMs * 1_000_000L, x = 1;
        while (ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() < end) for (int i = 0; i < 1000; i++) x = x * 31 + i;
        return name + (x == 0 ? "!" : "");
    }

    /** A service with a fixed number of places. Anyone else waits in line, even if the caller has given up. */
    static class Limited {
        volatile Semaphore places = new Semaphore(10, true);
        volatile int ms = 50;
        final AtomicInteger received = new AtomicInteger(), finished = new AtomicInteger();
    }
    private final Map<String, Limited> limited = new ConcurrentHashMap<>();
    private Limited of(String name) { return limited.computeIfAbsent(name, k -> new Limited()); }

    @PostMapping("/limited/{name}")
    Map<String, Object> set(@PathVariable String name, @RequestParam int places, @RequestParam int ms) {
        Limited l = of(name);
        l.places = new Semaphore(places, true); l.ms = ms; l.received.set(0); l.finished.set(0);
        return state(name);
    }
    @GetMapping("/limited/{name}/state")
    Map<String, Object> state(@PathVariable String name) {
        Limited l = of(name);
        return Map.of("received", l.received.get(), "finished", l.finished.get(), "inLine", l.places.getQueueLength());
    }
    @GetMapping("/limited/{name}")
    String limited(@PathVariable String name, @RequestParam(defaultValue = "0") long order) throws InterruptedException {
        Limited l = of(name);
        l.received.incrementAndGet();
        Semaphore s = l.places;
        s.acquire();
        try { Thread.sleep(l.ms); } finally { s.release(); }
        l.finished.incrementAndGet();
        if (name.equals("mail")) db.withConnection(c -> Sql.update(c, "INSERT INTO m06_emails (order_id) VALUES (?)", order));
        return "ok";
    }

    /** Takes the money, then answers after `answerMs`. guard: none, check (look first, then insert), unique. */
    @PostMapping("/charge")
    ResponseEntity<String> charge(@RequestParam long order, @RequestParam int amount, @RequestParam String key,
                                  @RequestParam(defaultValue = "none") String guard,
                                  @RequestParam(defaultValue = "0") int answerMs) throws InterruptedException {
        String result = db.withConnection(c -> switch (guard) {
            case "check" -> {
                var seen = Db.query(c, "SELECT id FROM m06_payments WHERE key = ?", rs -> rs.getLong(1), key);
                if (!seen.isEmpty()) yield "already charged";
                Sql.update(c, "INSERT INTO m06_payments (order_id, amount, key) VALUES (?, ?, ?)", order, amount, key);
                yield "charged";
            }
            case "unique" -> Sql.update(c, """
                INSERT INTO m06_payments_once (order_id, amount, key) VALUES (?, ?, ?)
                ON CONFLICT (key) DO NOTHING""", order, amount, key) == 1 ? "charged" : "already charged";
            default -> {
                Sql.update(c, "INSERT INTO m06_payments (order_id, amount, key) VALUES (?, ?, ?)", order, amount, key);
                yield "charged";
            }
        });
        if (result.equals("charged")) Thread.sleep(answerMs);   // taking the money is the slow part
        return ResponseEntity.ok(result);
    }
}
