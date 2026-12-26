package lab;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Plain JDBC with a stopwatch, so that waiting for a connection and running SQL are timed separately. */
@Component
public class Db {
    public interface Row<T> { T map(ResultSet rs) throws SQLException; }
    public interface Work<T> { T run(Connection c) throws SQLException; }

    private final DataSource pool;
    /** Set only when OBSERVE=true, so that every query shows up as its own step in a trace. */
    private static volatile ObservationRegistry observations;

    Db(DataSource pool, ObservationRegistry registry, @Value("${lab.observe}") boolean observe) {
        this.pool = pool;
        observations = observe ? registry : null;
    }

    /** Borrow one connection, do the work, give it back. */
    public <T> T withConnection(Work<T> work) {
        Trace t = Trace.current();
        long t0 = System.nanoTime();
        try (Connection c = pool.getConnection()) {
            t.poolNanos += System.nanoTime() - t0;
            return work.run(c);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public static <T> List<T> query(Connection c, String sql, Row<T> row, Object... args) throws SQLException {
        ObservationRegistry reg = observations;
        if (reg == null) return run(c, sql, row, args);
        return Observation.createNotStarted("sql", reg)
                .contextualName("SQL " + sql.strip().split("\\s+")[0])
                .highCardinalityKeyValue("db.statement", sql.strip())
                .observeChecked(() -> run(c, sql, row, args));
    }

    private static <T> List<T> run(Connection c, String sql, Row<T> row, Object... args) throws SQLException {
        Trace t = Trace.current();
        long t0 = System.nanoTime();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            List<T> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(row.map(rs));
            }
            return out;
        } finally {
            t.dbNanos += System.nanoTime() - t0;
            t.queries++;
        }
    }
}
