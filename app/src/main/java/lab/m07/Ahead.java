package lab.m07;

import jakarta.annotation.PreDestroy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import lab.Db;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Work done early (a summary table) and work done together (batches). */
@RestController
class Ahead {
    private final Db db;
    private final Reply reply;
    Ahead(Db db, Reply reply) { this.db = db; this.reply = reply; }

    @GetMapping("/api/m07/top-products")
    ResponseEntity<byte[]> top() {
        return reply.json(db.withConnection(c -> Db.query(c, """
            SELECT p.name, s.sold FROM m07_product_sales s JOIN products p ON p.id = s.product_id
            ORDER BY s.sold DESC, p.name LIMIT 10
            """, rs -> Map.of("product", rs.getString(1), "sold", rs.getLong(2)))));
    }

    /** Rebuilds the whole summary from the order items. */
    @PostMapping("/api/m07/top-products/refresh")
    ResponseEntity<byte[]> refresh() {
        return reply.json(db.withConnection(c -> Map.of("rows", Db.query(c, """
            INSERT INTO m07_product_sales SELECT product_id, sum(quantity) FROM order_items GROUP BY product_id
            ON CONFLICT (product_id) DO UPDATE SET sold = excluded.sold RETURNING 1
            """, rs -> 1).size())));
    }

    /** Records one sale. keep=true also corrects the summary in the same transaction. Product 1 is the bestseller. */
    @PostMapping("/api/m07/sale")
    ResponseEntity<byte[]> sale(@RequestParam long product, @RequestParam(defaultValue = "false") boolean keep) {
        return reply.json(db.withConnection(c -> {
            c.setAutoCommit(false);
            try {
                if (keep) Db.query(c, "UPDATE m07_product_sales SET sold = sold + 1 WHERE product_id = ? RETURNING 1", rs -> 1, product);
                Db.query(c, "INSERT INTO m07_sales (product_id) VALUES (?) RETURNING 1", rs -> 1, product);
                c.commit();
            } catch (SQLException e) { c.rollback(); throw e; } finally { c.setAutoCommit(true); }
            return Map.of("ok", true);
        }));
    }

    // ---- batches ----
    private record Waiting(String payload, CompletableFuture<Void> saved) {}
    private final LinkedBlockingQueue<Waiting> queue = new LinkedBlockingQueue<>(10_000);
    private final AtomicLong commits = new AtomicLong(), rows = new AtomicLong();
    private Thread writer;
    private volatile int lingerMs;

    /** linger=-1: one row, one commit. Otherwise wait up to `linger` ms for company, then save up to 500 rows in one commit. */
    @PostMapping("/api/m07/event")
    ResponseEntity<byte[]> event(@RequestParam(defaultValue = "-1") int linger) throws Exception {
        if (linger < 0) { db.withConnection(c -> { save(c, List.of("x".repeat(100))); return 0; }); }
        else {
            lingerMs = linger; startWriter();
            var w = new Waiting("x".repeat(100), new CompletableFuture<>());
            queue.put(w);
            w.saved.get(10, TimeUnit.SECONDS);
        }
        return reply.json(Map.of("saved", true));
    }

    /** Average rows per commit since the last time this was asked. */
    @GetMapping("/api/m07/event")
    Map<String, Object> batchSize() {
        long c = commits.getAndSet(0), r = rows.getAndSet(0);
        return Map.of("commits", c, "rows", r, "rowsPerCommit", c == 0 ? 0 : Math.round(10.0 * r / c) / 10.0);
    }

    private synchronized void startWriter() {
        if (writer != null) return;
        writer = Thread.ofPlatform().daemon().name("m07-batch").start(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                List<Waiting> batch = new ArrayList<>();
                try {
                    batch.add(queue.take());
                    if (lingerMs > 0) Thread.sleep(lingerMs);
                    queue.drainTo(batch, 499);
                    db.withConnection(c -> { save(c, batch.stream().map(Waiting::payload).toList()); return 0; });
                    batch.forEach(w -> w.saved.complete(null));
                } catch (InterruptedException e) { return;
                } catch (RuntimeException e) { batch.forEach(w -> w.saved.completeExceptionally(e)); }
            }
        });
    }
    @PreDestroy void stop() { if (writer != null) writer.interrupt(); }

    private void save(Connection c, List<String> payloads) throws SQLException {
        try (var ps = c.prepareStatement("INSERT INTO m07_events (payload) SELECT unnest(?)")) {
            ps.setArray(1, c.createArrayOf("text", payloads.toArray()));
            ps.executeUpdate();
        }
        commits.incrementAndGet(); rows.addAndGet(payloads.size());
    }
}
