package lab.m08;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The stock service of this module. Run it as the second copy of the app, with few threads, so that it can be overloaded:
 *   PORT=8090 TOMCAT_THREADS=10 java -jar app/target/systems-lab.jar
 * 10 threads and 50 ms per answer make 200 answers per second.
 * A fault can end by itself. That matters: when the line is long, a request that ends the fault would wait in the same line.
 */
@RestController
class Depot {
    record Behaviour(int delayMs, int errorPercent) {}
    private volatile Behaviour normal = new Behaviour(50, 0), fault = normal;
    private volatile long faultUntil = System.nanoTime();
    private final AtomicLong calls = new AtomicLong();

    @GetMapping("/api/m08/depot/{id}")
    ResponseEntity<Map<String, Object>> stock(@PathVariable long id) throws InterruptedException {
        calls.incrementAndGet();
        Behaviour b = System.nanoTime() < faultUntil ? fault : normal;
        Thread.sleep(b.delayMs());
        if (ThreadLocalRandom.current().nextInt(100) < b.errorPercent()) return ResponseEntity.status(503).build();
        return ResponseEntity.ok(Map.of("id", id, "inStock", id % 7));
    }

    /** Without seconds, this becomes the normal behaviour. With seconds, it is a fault that ends by itself. */
    @PostMapping("/api/m08/depot")
    String behave(@RequestParam(defaultValue = "50") int delayMs, @RequestParam(defaultValue = "0") int errorPercent,
                  @RequestParam(defaultValue = "0") int seconds) {
        var b = new Behaviour(delayMs, errorPercent);
        if (seconds == 0) { normal = b; faultUntil = System.nanoTime(); }
        else { fault = b; faultUntil = System.nanoTime() + seconds * 1_000_000_000L; }
        return b + (seconds == 0 ? "\n" : " for " + seconds + " s\n");
    }

    @GetMapping("/api/m08/depot-calls")
    long calls() { return calls.get(); }
}
