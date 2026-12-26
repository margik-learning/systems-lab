package lab.m09;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import lab.Db;
import lab.Orders;
import lab.Remote;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The app for the module 9 experiment. STOP: reading this file spoils the experiment.
 * Collect evidence from the running app first, and open this file only to check your diagnosis.
 */
@RestController
class Shop {
    record Step(long order, String page, byte[] copy) {}

    private final Orders orders; private final Db db; private final Remote remote; private final Reply reply;
    private final Map<Long, List<Step>> steps = new ConcurrentHashMap<>();
    private final AtomicInteger fixes = new AtomicInteger();

    Shop(Orders orders, Db db, Remote remote, Reply reply) {
        this.orders = orders; this.db = db; this.remote = remote; this.reply = reply;
    }

    @GetMapping("/api/m09/shop/{id}")
    ResponseEntity<byte[]> page(@PathVariable long id) {
        int fix = fixes.get();
        if (fix < 1) countAndPrice(id); else { remote.call("price", id); if (fix < 3) count(); else countLater(); }
        Orders.Order o = orders.one(id);
        if (fix < 2) steps.computeIfAbsent(id % 500, k -> java.util.Collections.synchronizedList(new ArrayList<>()))
                .add(new Step(id, "order", new byte[2048]));
        return reply.json(o);
    }

    private void countAndPrice(long id) {
        db.withConnection(c -> {
            c.setAutoCommit(false);
            try (var s = c.createStatement()) {
                s.executeUpdate("UPDATE m09_page_views SET views = views + 1 WHERE page = 'order'");
                remote.call("price", id);
                c.commit();
            } finally { c.setAutoCommit(true); }
            return null;
        });
    }

    private void count() { add(1); }

    private final AtomicInteger waiting = new AtomicInteger();
    /** Counts in memory and writes every 100 views. A crash can lose up to 99 views. */
    private void countLater() { if (waiting.incrementAndGet() % 100 == 0) add(100); }

    private void add(int n) {
        db.withConnection(c -> {
            try (var ps = c.prepareStatement("UPDATE m09_page_views SET views = views + ? WHERE page = 'order'")) {
                ps.setInt(1, n); return ps.executeUpdate();
            }
        });
    }

    /** Applies the first n fixes from the answer: 0 is the degraded app, 3 also adds an optional change. */
    @PostMapping("/api/m09/shop-fixes")
    Map<String, Integer> fixes(@RequestParam int n) { fixes.set(n); return Map.of("fixes", n); }
}
