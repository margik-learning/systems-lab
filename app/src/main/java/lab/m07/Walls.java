package lab.m07;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import lab.Db;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Separate pools for separate work, and many copies fighting over one row. */
@RestController
class Walls {
    private final Db db;
    private final Pools pools;
    private final Reply reply;
    private final AtomicLong tries = new AtomicLong(), sold = new AtomicLong();

    Walls(Db db, Pools pools, Reply reply) { this.db = db; this.pools = pools; this.reply = reply; }

    /** The heavy report. pool=shared borrows from the pool every page uses; pool=own has 2 connections to itself. */
    @GetMapping("/api/m07/heavy-report")
    ResponseEntity<byte[]> heavy(@RequestParam String pool) {
        Db.Work<List<Long>> work = c -> Db.query(c,
                "SELECT sum(i.quantity) FROM order_items i JOIN products p ON p.id = i.product_id GROUP BY p.name ORDER BY 1 DESC LIMIT 1",
                rs -> rs.getLong(1));
        return reply.json(Map.of("sold", (pool.equals("own") ? pools.walled("reports", 2, work) : db.withConnection(work)).getFirst()));
    }

    /**
     * Takes one unit of stock. way=lock waits for the row; way=check reads, then writes only if nobody
     * changed the row in between, and starts again if somebody did.
     */
    @PostMapping("/api/m07/stock/{id}/take")
    ResponseEntity<byte[]> take(@PathVariable long id, @RequestParam String way) {
        return reply.json(db.withConnection(c -> {
            int n = 0;
            for (boolean done = false; !done; ) {
                n++;
                if (way.equals("lock")) {
                    Db.query(c, "UPDATE m07_stock SET quantity = quantity - 1, version = version + 1 WHERE id = ? RETURNING 1", rs -> 1, id);
                    done = true;
                } else {
                    long v = Db.query(c, "SELECT version FROM m07_stock WHERE id = ?", rs -> rs.getLong(1), id).getFirst();
                    done = !Db.query(c, "UPDATE m07_stock SET quantity = quantity - 1, version = version + 1 WHERE id = ? AND version = ? RETURNING 1",
                            rs -> 1, id, v).isEmpty();
                }
            }
            tries.addAndGet(n); sold.incrementAndGet();
            return Map.of("tries", n);
        }));
    }

    /** Tries per sale since the last time this was asked. */
    @GetMapping("/api/m07/stock/tries")
    Map<String, Object> tries() {
        long t = tries.getAndSet(0), s = sold.getAndSet(0);
        return Map.of("tries", t, "sold", s, "triesPerSale", s == 0 ? 0 : Math.round(100.0 * t / s) / 100.0);
    }
}
