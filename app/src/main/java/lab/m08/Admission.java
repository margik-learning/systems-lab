package lab.m08;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.lang.management.ManagementFactory;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Work that only 20 requests can do at the same time, and three rules for everybody else. */
@RestController
class Admission {
    private final Semaphore slots = new Semaphore(20, true);
    private final Reply reply;
    private final Counter done;
    private volatile long pausedUntil;

    Admission(Reply reply, MeterRegistry metrics) {
        this.reply = reply;
        this.done = metrics.counter("m08.work.done");
        metrics.gauge("m08.work.waiting", slots, Semaphore::getQueueLength);
    }

    /** line=wait: wait as long as it takes. line=short: wait 100 ms at most. line=none: no waiting. */
    @GetMapping("/api/m08/work")
    ResponseEntity<byte[]> work(@RequestParam(defaultValue = "50") int ms,
                                @RequestParam(defaultValue = "wait") String line) throws InterruptedException {
        boolean in = switch (line) {
            case "wait"  -> { slots.acquire(); yield true; }
            case "short" -> slots.tryAcquire(100, TimeUnit.MILLISECONDS);
            case "none"  -> slots.tryAcquire();
            default -> throw new IllegalArgumentException("unknown line " + line);
        };
        if (!in) return ResponseEntity.status(503).header("Retry-After", "2").build();
        try {
            long pause = (pausedUntil - System.nanoTime()) / 1_000_000;
            if (pausedUntil != 0 && pause > 0) Thread.sleep(pause);
            Thread.sleep(ms);
        } finally {
            slots.release();
        }
        done.increment();
        return reply.json(Map.of("ok", true));
    }

    /** Freezes the work for a while, like a dependency that stops answering. */
    @PostMapping("/api/m08/work/pause")
    String pause(@RequestParam int seconds) {
        pausedUntil = System.nanoTime() + seconds * 1_000_000_000L;
        return "paused for " + seconds + " s\n";
    }

    /** A new session costs CPU, like a TLS handshake plus a password check. */
    @GetMapping("/api/m08/connect")
    ResponseEntity<byte[]> connect(@RequestParam(defaultValue = "5") int cpuMs) {
        var threads = ManagementFactory.getThreadMXBean();
        long end = threads.getCurrentThreadCpuTime() + cpuMs * 1_000_000L, x = 1;
        while (threads.getCurrentThreadCpuTime() < end) for (int i = 0; i < 1000; i++) x = x * 31 + i;
        return reply.json(Map.of("session", x));
    }
}
