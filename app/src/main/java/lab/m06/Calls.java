package lab.m06;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import lab.Remote;
import lab.Reply;
import lab.Trace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/** Module 6: one page, many calls. */
@RestController("m06Calls")
@RequestMapping("/api/m06")
class Calls {
    private final Remote remote;
    private final Reply reply;
    private final RestClient other;
    private final String otherUrl;
    /** One cheap thread for each call that has to wait. */
    private final ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor();

    Calls(Remote remote, Reply reply, @Value("${lab.services-url}") String otherUrl) {
        this.remote = remote; this.reply = reply; this.otherUrl = otherUrl;
        this.other = remote.client(null);
    }

    private String get(String path, Object... args) { return other.get().uri(path, args).retrieve().body(String.class); }

    /** Lets the waiting be seen in the bill when the calls run on other threads. */
    private <T> T timed(Callable<T> work) throws Exception {
        long t0 = System.nanoTime();
        try { return work.call(); } finally { Trace.current().remoteNanos += System.nanoTime() - t0; }
    }

    // --- Distance or size? ---
    @GetMapping("/blob")
    ResponseEntity<byte[]> blob(@RequestParam(defaultValue = "10") int kb) {
        return ResponseEntity.ok().header("Content-Type", "application/octet-stream").body(new byte[kb * 1024]);
    }

    // --- The cost of saying hello ---
    @GetMapping("/quote")
    ResponseEntity<byte[]> quote(@RequestParam(defaultValue = "shared") String client) throws Exception {
        String body = timed(() -> {
            if (client.equals("shared")) return get("/svc/price?id=1");
            var fresh = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
            return RestClient.builder().baseUrl(otherUrl).requestFactory(new JdkClientHttpRequestFactory(fresh)).build()
                    .get().uri("/svc/price?id=1").retrieve().body(String.class);
        });
        return reply.json(Map.of("price", body));
    }

    // --- A function call that crosses a network ---
    @GetMapping("/basket")
    ResponseEntity<byte[]> basket(@RequestParam(defaultValue = "20") int items, @RequestParam(defaultValue = "local") String how)
            throws Exception {
        long total = switch (how) {
            case "each" -> timed(() -> {
                long sum = 0;
                for (long id = 1; id <= items; id++) { get("/svc/price?id={id}", id); sum += OtherTeams.price(id); }
                return sum;
            });
            case "batch" -> timed(() -> {
                String ids = LongStream.rangeClosed(1, items).mapToObj(Long::toString).collect(Collectors.joining(","));
                Map<?, ?> prices = other.get().uri("/api/m06/out/prices?ids={ids}", ids).retrieve().body(Map.class);
                return prices.values().stream().mapToLong(v -> ((Number) v).longValue()).sum();
            });
            default -> {
                long t0 = System.nanoTime(), sum = 0;
                for (long id = 1; id <= items; id++) sum += OtherTeams.price(id);
                localNanos = System.nanoTime() - t0;
                yield sum;
            }
        };
        return reply.json(how.equals("local") ? Map.of("total", total, "localMicros", localNanos / 1000.0) : Map.of("total", total));
    }
    private volatile long localNanos;

    // --- One after another or all at once ---
    /** seq: one by one. all: everything at once. staged: checks at once, then the payment. */
    @GetMapping("/checkout")
    ResponseEntity<byte[]> checkout(@RequestParam(defaultValue = "1") long id, @RequestParam(defaultValue = "seq") String how)
            throws Exception {
        List<String> checks = List.of("risk", "stock", "price");
        timed(() -> {
            switch (how) {
                case "all" -> together(List.of("risk", "stock", "price", "payment"), id);
                case "staged" -> { together(checks, id); get("/svc/payment?id={id}", id); }
                default -> { for (String s : checks) get("/svc/{s}?id={id}", s, id); get("/svc/payment?id={id}", id); }
            }
            return null;
        });
        return reply.json(Map.of("order", id, "how", how));
    }

    private void together(List<String> services, long id) throws Exception {
        List<Future<String>> running = new ArrayList<>();
        for (String s : services) running.add(callers.submit(() -> get("/svc/{s}?id={id}", s, id)));
        for (var f : running) f.get();
    }

    // --- One request becomes fifty ---
    private static final String LEAF = "/api/m06/out/leaf?fastMs=10&slowMs=500&slowPercent={p}";

    /** Calls n services at once. deadlineMs: answer with what has arrived. hedgeMs: ask again after this long. */
    @GetMapping("/fanout")
    ResponseEntity<byte[]> fanout(@RequestParam(defaultValue = "10") int n, @RequestParam(defaultValue = "1") double slowPercent,
                                  @RequestParam(defaultValue = "0") int deadlineMs, @RequestParam(defaultValue = "0") int hedgeMs)
            throws Exception {
        var got = new AtomicInteger();
        timed(() -> {
            List<CompletableFuture<?>> running = new ArrayList<>();
            for (int i = 0; i < n; i++) running.add(leaf(slowPercent, hedgeMs).thenRun(got::incrementAndGet));
            var all = CompletableFuture.allOf(running.toArray(CompletableFuture[]::new));
            if (deadlineMs > 0) all.completeOnTimeout(null, deadlineMs, TimeUnit.MILLISECONDS).join(); else all.join();
            return null;
        });
        return reply.json(Map.of("asked", n, "answered", got.get()));
    }

    private CompletableFuture<Object> leaf(double p, int hedgeMs) {
        CompletableFuture<Object> first = CompletableFuture.supplyAsync(() -> get(LEAF, p), callers);
        if (hedgeMs == 0) return first;
        var second = CompletableFuture.supplyAsync(() -> first.isDone() ? first.join() : get(LEAF, p),
                CompletableFuture.delayedExecutor(hedgeMs, TimeUnit.MILLISECONDS, callers));
        return CompletableFuture.anyOf(first, second);
    }

    // --- Waiting too long, trying too often ---
    private final Map<Integer, RestClient> byTimeout = new java.util.concurrent.ConcurrentHashMap<>();

    /** Calls the stock service. Gives up after timeoutMs, at most `tries` times. from=busy has few places, from=flaky can fail. */
    @GetMapping("/careful")
    ResponseEntity<byte[]> careful(@RequestParam(defaultValue = "busy") String from,
                                   @RequestParam(defaultValue = "0") int timeoutMs, @RequestParam(defaultValue = "1") int tries)
            throws Exception {
        RestClient client = byTimeout.computeIfAbsent(timeoutMs, ms -> remote.client(ms == 0 ? null : Duration.ofMillis(ms)));
        String path = from.equals("flaky") ? "/svc/stock" : "/api/m06/out/limited/stock";
        for (int i = 1; ; i++) {
            try {
                timed(() -> client.get().uri(path).retrieve().body(String.class));
                return reply.json(Map.of("ok", true, "tries", i));
            } catch (Exception e) {
                if (i >= tries) return ResponseEntity.status(503).build();
            }
        }
    }

    /** Pays through the payment service, and tries again when no answer comes in time. */
    @PostMapping("/pay")
    ResponseEntity<byte[]> pay(@RequestParam long order, @RequestParam(defaultValue = "none") String guard,
                               @RequestParam(defaultValue = "200") int timeoutMs, @RequestParam(defaultValue = "3") int tries,
                               @RequestParam(defaultValue = "0") int answerMs) {
        RestClient client = byTimeout.computeIfAbsent(timeoutMs, ms -> remote.client(Duration.ofMillis(ms)));
        String key = "order-" + order;   // the same for every try of the same payment
        for (int i = 1; ; i++) {
            try {
                String said = client.post().uri("/api/m06/out/charge?order={o}&amount=100&key={k}&guard={g}&answerMs={a}",
                        order, key, guard, answerMs).retrieve().body(String.class);
                return reply.json(Map.of("result", said, "tries", i));
            } catch (Exception e) {
                if (i >= tries) return ResponseEntity.status(504).body(("no answer after " + i + " tries\n").getBytes());
            }
        }
    }
}
