package lab.m08;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import lab.Db;
import lab.Orders;
import lab.Remote;
import lab.Reply;
import lab.Trace;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Project 3: one page that uses everything. An order, how many were sold, the stock, and a receipt.
 * It works, and it is written the way a hurried team would write it. Part of the project is to change it.
 */
@RestController
class Shop {
    private static final String QUEUE = "m08:receipts";
    private final Orders orders;
    private final Db db;
    private final Remote remote;
    private final RestClient patient;
    private final StringRedisTemplate redis;
    private final Reply reply;
    private final AtomicLong receipts = new AtomicLong();

    Shop(Orders orders, Db db, Remote remote, StringRedisTemplate redis, Reply reply) {
        this.orders = orders; this.db = db; this.remote = remote; this.redis = redis; this.reply = reply;
        this.patient = remote.client(Duration.ofSeconds(2));
    }

    /** cache: none or redis. receipt: inline (call the service now) or queue (leave a note for a worker). */
    @GetMapping("/api/m08/shop/{id}")
    ResponseEntity<byte[]> shop(@PathVariable long id, @RequestParam(defaultValue = "none") String cache,
                                @RequestParam(defaultValue = "inline") String receipt) {
        var page = new LinkedHashMap<String, Object>();
        page.put("order", orders.one(id));
        page.put("sold", cache.equals("redis") ? soldCached(1 + id % 200) : sold(1 + id % 200));
        page.put("stock", withRetries(() -> stock(id)));
        if (receipt.equals("queue")) redis.opsForList().leftPush(QUEUE, "" + id);
        else withRetries(() -> remote.call(patient, "payment", id));
        return reply.json(page);
    }

    private String stock(long id) {
        long t0 = System.nanoTime();
        try {
            return patient.get().uri("/api/m08/depot/{id}", id).retrieve().body(String.class);
        } finally {
            Trace.current().remoteNanos += System.nanoTime() - t0;
        }
    }

    private static String withRetries(Supplier<String> call) {
        for (int attempt = 1; ; attempt++) {
            try {
                return call.get();
            } catch (RestClientException e) {
                if (attempt == 3) throw e;
            }
        }
    }

    private String soldCached(long product) {
        String key = "m08:sold:" + product;
        String v = redis.opsForValue().get(key);
        if (v == null) {
            v = sold(product);
            redis.opsForValue().set(key, v, Duration.ofSeconds(30));
        }
        return v;
    }

    private String sold(long product) {
        return db.withConnection(c -> Db.query(c, "SELECT coalesce(sum(quantity), 0) FROM order_items WHERE product_id = ?",
                rs -> rs.getString(1), product)).getFirst();
    }

    /** Starts workers that empty the receipt queue for a while. Nothing runs until you call this. */
    @PostMapping("/api/m08/shop/workers")
    String workers(@RequestParam(defaultValue = "4") int workers, @RequestParam(defaultValue = "60") int seconds) {
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        for (int w = 0; w < workers; w++) Thread.ofVirtual().start(() -> {
            while (System.nanoTime() < end) {
                String id = redis.opsForList().rightPop(QUEUE, Duration.ofSeconds(1));
                if (id == null) continue;
                try { withRetries(() -> remote.call(patient, "payment", Long.parseLong(id))); receipts.incrementAndGet(); }
                catch (RestClientException e) { redis.opsForList().leftPush(QUEUE, id); }
            }
        });
        return workers + " workers for " + seconds + " s\n";
    }

    @GetMapping("/api/m08/shop/queue")
    Map<String, Object> queue() {
        Long waiting = redis.opsForList().size(QUEUE);
        return Map.of("waiting", waiting == null ? 0 : waiting, "sentByThisCopy", receipts.get());
    }
}
