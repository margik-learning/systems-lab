package lab;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stand-ins for services owned by other teams: risk, stock, payment, price.
 * Each waits a set time and answers. Change how one behaves while it runs:
 *   curl -X POST 'localhost:8090/svc-faults/payment?delayMs=2000&errorPercent=10'
 */
@RestController
class Services {
    record Behaviour(int delayMs, int errorPercent) {}

    private final Map<String, Behaviour> behaviour = new ConcurrentHashMap<>(Map.of(
            "risk", new Behaviour(20, 0), "stock", new Behaviour(10, 0),
            "payment", new Behaviour(50, 0), "price", new Behaviour(5, 0)));
    private final Map<String, AtomicLong> calls = new ConcurrentHashMap<>();

    @GetMapping("/svc/{name}")
    ResponseEntity<Map<String, Object>> answer(@PathVariable String name, @RequestParam(defaultValue = "0") long id)
            throws InterruptedException {
        calls.computeIfAbsent(name, k -> new AtomicLong()).incrementAndGet();
        Behaviour b = behaviour.get(name);
        if (b == null) return ResponseEntity.notFound().build();
        if (b.delayMs() > 0) Thread.sleep(b.delayMs());
        if (ThreadLocalRandom.current().nextInt(100) < b.errorPercent())
            return ResponseEntity.status(503).body(Map.of("service", name, "ok", false));
        return ResponseEntity.ok(Map.of("service", name, "id", id, "ok", true));
    }

    @PostMapping("/svc-faults/{name}")
    Behaviour set(@PathVariable String name, @RequestParam(defaultValue = "0") int delayMs,
                  @RequestParam(defaultValue = "0") int errorPercent) {
        Behaviour b = new Behaviour(delayMs, errorPercent);
        behaviour.put(name, b);
        return b;
    }

    /** How many calls each service has received since it started. */
    @GetMapping("/svc-calls")
    Map<String, AtomicLong> calls() { return calls; }
}
