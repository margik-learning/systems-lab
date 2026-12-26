package lab.m08;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import lab.Db;
import lab.Orders;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A cache inside the app, with three ways to refill it. */
@RestController
class Caches {
    private record Entry(Object value, long freshUntil) {}
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Object>> loading = new ConcurrentHashMap<>();
    private final Orders orders;
    private final Db db;
    private final Reply reply;
    private final Counter loads;

    Caches(Orders orders, Db db, Reply reply, MeterRegistry metrics) {
        this.orders = orders; this.db = db; this.reply = reply;
        this.loads = metrics.counter("m08.cache.loads");
    }

    /** One popular entry that takes a heavy query to build. */
    @GetMapping("/api/m08/top")
    ResponseEntity<byte[]> top(@RequestParam(defaultValue = "naive") String fill,
                               @RequestParam(defaultValue = "5000") int ttlMs) {
        return reply.json(get("top", fill, ttlMs, 0, orders::topProducts));
    }

    /** 1,000 entries, one per product. Each takes a scan of all order items to build. */
    @GetMapping("/api/m08/sold/{product}")
    ResponseEntity<byte[]> sold(@PathVariable long product, @RequestParam(defaultValue = "single") String fill,
                                @RequestParam(defaultValue = "60000") int ttlMs,
                                @RequestParam(defaultValue = "0") int jitterMs) {
        long p = 1 + product % 200;
        return reply.json(Map.of("product", p, "sold", get("sold" + p, fill, ttlMs, jitterMs, () -> soldFromDb(p))));
    }

    @PostMapping("/api/m08/cache/clear")
    String clear() { int n = cache.size(); cache.clear(); return n + " entries removed\n"; }

    private Object get(String key, String fill, int ttlMs, int jitterMs, Supplier<Object> load) {
        Entry e = cache.get(key);
        if (e != null && System.nanoTime() < e.freshUntil()) return e.value();
        return switch (fill) {
            case "naive"  -> store(key, ttlMs, jitterMs, load);
            case "single" -> single(key, ttlMs, jitterMs, load);
            case "stale"  -> {
                if (e == null) yield single(key, ttlMs, jitterMs, load);
                // One caller refreshes in the background. Everybody gets the old value now.
                if (!loading.containsKey(key))
                    Thread.ofVirtual().start(() -> single(key, ttlMs, jitterMs, load));
                yield e.value();
            }
            default -> throw new IllegalArgumentException("unknown fill " + fill);
        };
    }

    /** The first caller loads. Callers that arrive meanwhile wait for the same answer. */
    private Object single(String key, int ttlMs, int jitterMs, Supplier<Object> load) {
        var mine = new CompletableFuture<Object>();
        var other = loading.putIfAbsent(key, mine);
        if (other != null) return other.join();
        try {
            Entry e = cache.get(key); // somebody may have filled it a moment ago
            Object v = e != null && System.nanoTime() < e.freshUntil() ? e.value() : store(key, ttlMs, jitterMs, load);
            mine.complete(v);
            return v;
        } catch (RuntimeException ex) {
            mine.completeExceptionally(ex);
            throw ex;
        } finally {
            loading.remove(key);
        }
    }

    private Object store(String key, int ttlMs, int jitterMs, Supplier<Object> load) {
        loads.increment();
        Object v = load.get();
        long ttl = ttlMs + (jitterMs > 0 ? ThreadLocalRandom.current().nextInt(jitterMs) : 0);
        cache.put(key, new Entry(v, System.nanoTime() + ttl * 1_000_000L));
        return v;
    }

    private Object soldFromDb(long product) {
        List<Long> r = db.withConnection(c -> Db.query(c,
                "SELECT coalesce(sum(quantity), 0) FROM order_items WHERE product_id = ?", rs -> rs.getLong(1), product));
        return r.getFirst();
    }
}
