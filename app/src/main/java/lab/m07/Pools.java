package lab.m07;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lab.Db;
import lab.Trace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Extra connection pools: a replica, the shards, and small walled-off pools. Each is opened on first use. */
@Component
class Pools {
    private final Map<String, HikariDataSource> open = new ConcurrentHashMap<>();
    private final String main;
    private final String replica;
    private final List<String> shards;

    Pools(@Value("${spring.datasource.url}") String main,
          @Value("${REPLICA_URL:jdbc:postgresql://localhost:5434/lab}") String replica,
          @Value("${SHARD_URLS:jdbc:postgresql://localhost:5441/lab,jdbc:postgresql://localhost:5442/lab,jdbc:postgresql://localhost:5443/lab}") String shards) {
        this.main = main; this.replica = replica; this.shards = List.of(shards.split(","));
    }

    <T> T onReplica(Db.Work<T> work) { return use("replica", replica, 10, work); }
    <T> T onShard(int n, Db.Work<T> work) { return use("shard" + n, shards.get(n), 10, work); }
    <T> T walled(String name, int size, Db.Work<T> work) { return use(name, main, size, work); }
    int shardCount() { return shards.size(); }

    private <T> T use(String name, String url, int size, Db.Work<T> work) {
        HikariDataSource pool = open.computeIfAbsent(name, k -> {
            var c = new HikariConfig();
            c.setPoolName(name); c.setJdbcUrl(url); c.setUsername("lab"); c.setPassword("lab");
            c.setMaximumPoolSize(size);
            return new HikariDataSource(c);
        });
        long t0 = System.nanoTime();
        try (Connection c = pool.getConnection()) {
            Trace.current().poolNanos += System.nanoTime() - t0;
            return work.run(c);
        } catch (SQLException e) { throw new IllegalStateException(e); }
    }
}
