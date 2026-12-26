package lab.m08;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import lab.Db;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Two things that build up until the app stops. Both look healthy for a long time. */
@RestController
class Leaks {
    private final DataSource pool;
    private final Reply reply;
    private final AtomicLong visits = new AtomicLong();
    private final Map<Long, byte[]> recentlyViewed = new ConcurrentHashMap<>();

    Leaks(DataSource pool, Reply reply) { this.pool = pool; this.reply = reply; }

    /** Orders whose id ends in 000 are "locked for audit". That path returns early. */
    @GetMapping("/api/m08/status/{id}")
    ResponseEntity<byte[]> status(@PathVariable long id, @RequestParam(defaultValue = "false") boolean fixed)
            throws SQLException {
        if (fixed) {
            try (Connection c = pool.getConnection()) {
                if (id % 1000 == 0) return ResponseEntity.status(423).build();
                return reply.json(read(c, id));
            }
        }
        Connection c = pool.getConnection();
        if (id % 1000 == 0) return ResponseEntity.status(423).build();
        List<String> s = read(c, id);
        c.close();
        return reply.json(s);
    }

    private static List<String> read(Connection c, long id) throws SQLException {
        return Db.query(c, "SELECT status FROM orders WHERE id = ?", rs -> rs.getString(1), id);
    }

    /** Remembers every visit so that a "recently viewed" list could be shown one day. */
    @GetMapping("/api/m08/view/{id}")
    ResponseEntity<byte[]> view(@PathVariable long id, @RequestParam(defaultValue = "2") int kb,
                                @RequestParam(defaultValue = "0") int keep) {
        long n = visits.incrementAndGet();
        recentlyViewed.put(n, new byte[kb * 1024]);
        if (keep > 0) recentlyViewed.remove(n - keep);
        return reply.json(Map.of("order", id, "remembered", recentlyViewed.size()));
    }
}
