package lab.m08;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import lab.Db;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A nightly export that lives in the same app as the users. It starts only when you call it. */
@RestController
class Jobs {
    private static final String WORK = """
        SELECT product_id, sum(quantity * price) FROM order_items
        WHERE order_id BETWEEN ? AND ? GROUP BY product_id
        """;
    private final DataSource shared;
    private final String url, user, password;

    Jobs(DataSource shared, @Value("${spring.datasource.url}") String url,
         @Value("${spring.datasource.username}") String user, @Value("${spring.datasource.password}") String password) {
        this.shared = shared; this.url = url; this.user = user; this.password = password;
    }

    /** pool=shared borrows the connections that users need. pool=own opens separate ones. */
    @PostMapping("/api/m08/export")
    String export(@RequestParam(defaultValue = "10") int workers, @RequestParam(defaultValue = "20") int seconds,
                  @RequestParam(defaultValue = "shared") String pool) {
        DataSource from = shared;
        if (pool.equals("own")) {
            var h = new HikariDataSource();
            h.setJdbcUrl(url); h.setUsername(user); h.setPassword(password); h.setMaximumPoolSize(workers);
            from = h;
        }
        final DataSource source = from;
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        var done = new AtomicInteger();
        var alive = new AtomicInteger(workers);
        for (int w = 0; w < workers; w++) Thread.ofVirtual().start(() -> {
            try (Connection c = source.getConnection()) {   // kept until the job ends, like many real jobs
                while (System.nanoTime() < end) {
                    long first = 1 + (done.getAndIncrement() * 50_000L) % 200_000;
                    Db.query(c, WORK, rs -> rs.getLong(1), first, first + 49_999);
                }
            } catch (Exception e) {
                System.out.println("export worker failed: " + e);
            } finally {
                if (alive.decrementAndGet() == 0) {
                    System.out.println("export finished, parts done: " + done.get());
                    if (source instanceof HikariDataSource h && source != shared) h.close();
                }
            }
        });
        return "export started with " + workers + " workers, pool=" + pool + "\n";
    }
}
