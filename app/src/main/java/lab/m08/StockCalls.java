package lab.m08;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import lab.Remote;
import lab.Trace;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** One call to the stock service, protected in different ways. */
@Component
class StockCalls {
    static final int TRIES = 3;
    private final Remote remote;
    private final RestClient patient;
    private final Map<Integer, RestClient> clients = new ConcurrentHashMap<>();
    final Breaker breaker = new Breaker();
    private final Semaphore limit = new Semaphore(20);
    private final RetryBudget budget = new RetryBudget();
    private final Counter sent;

    StockCalls(Remote remote, MeterRegistry metrics) {
        this.remote = remote;
        this.patient = remote.client(null);
        this.sent = metrics.counter("m08.stock.sent");
        Gauge.builder("m08.breaker.open", breaker, b -> b.state() == Breaker.State.CLOSED ? 0 : 1).register(metrics);
    }

    String ask(long id, String guard, int timeoutMs) {
        return switch (guard) {
            case "none"    -> send(patient, id);
            case "timeout" -> once(id, timeoutMs);
            case "retry"   -> retry(id, timeoutMs, false, false);
            case "backoff" -> retry(id, timeoutMs, true, false);
            case "budget"  -> retry(id, timeoutMs, true, true);
            case "limit"   -> limited(() -> once(id, timeoutMs));
            case "breaker" -> breaker.call(() -> once(id, timeoutMs));
            case "both"    -> breaker.call(() -> limited(() -> once(id, timeoutMs)));
            default -> throw new IllegalArgumentException("unknown guard " + guard);
        };
    }

    private String once(long id, int timeoutMs) {
        return send(clients.computeIfAbsent(timeoutMs, t -> remote.client(Duration.ofMillis(t))), id);
    }

    private String send(RestClient client, long id) {
        sent.increment();
        long t0 = System.nanoTime();
        try {
            return client.get().uri("/api/m08/depot/{id}", id).retrieve().body(String.class);
        } finally {
            Trace.current().remoteNanos += System.nanoTime() - t0;
        }
    }

    private String retry(long id, int timeoutMs, boolean backoff, boolean useBudget) {
        if (useBudget) budget.normalCall();
        for (int attempt = 1; ; attempt++) {
            try {
                return once(id, timeoutMs);
            } catch (RestClientException e) {
                if (attempt == TRIES || (useBudget && !budget.mayRetry())) throw e;
                if (backoff) pause(ThreadLocalRandom.current().nextLong(100L << attempt)); // up to 200, then 400 ms
            }
        }
    }

    private <T> T limited(Supplier<T> work) {
        if (!limit.tryAcquire()) throw new Breaker.Refused("20 stock calls already running");
        try { return work.get(); } finally { limit.release(); }
    }

    static void pause(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
    }
}
