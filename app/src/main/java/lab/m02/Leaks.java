package lab.m02;

import java.io.FileInputStream;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 2: things that are borrowed and never given back. Restart the app to get them back. */
@RestController
class Leaks {
    private static final List<byte[]> SEEN = Collections.synchronizedList(new ArrayList<>());
    private static final List<FileInputStream> OPEN = Collections.synchronizedList(new ArrayList<>());
    private final DataSource pool;

    Leaks(DataSource pool) { this.pool = pool; }

    /** Cancels nothing: it only checks the order. how=leaky forgets the connection when the order is not found. */
    @PostMapping("/api/m02/orders/{id}/cancel-check")
    ResponseEntity<Map<String, Object>> check(@PathVariable long id, @RequestParam(defaultValue = "leaky") String how)
            throws SQLException {
        String status = how.equals("leaky") ? leaky(id) : closed(id);
        return status == null ? ResponseEntity.status(404).body(Map.of("error", "no such order"))
                : ResponseEntity.ok(Map.of("id", id, "status", status));
    }

    private String leaky(long id) throws SQLException {
        Connection c = pool.getConnection();
        PreparedStatement ps = c.prepareStatement("SELECT status FROM orders WHERE id = ?");
        ps.setLong(1, id);
        var rs = ps.executeQuery();
        if (!rs.next()) return null;
        String status = rs.getString(1);
        c.close();
        return status;
    }

    private String closed(long id) throws SQLException {
        try (Connection c = pool.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT status FROM orders WHERE id = ?")) {
            ps.setLong(1, id);
            var rs = ps.executeQuery();
            return rs.next() ? rs.getString(1) : null;
        }
    }

    /** Leaks one thing of a kind: thread, file or memory. */
    @PostMapping("/api/m02/leak/{kind}")
    Map<String, Object> leak(@PathVariable String kind, @RequestParam(defaultValue = "100") int kb) throws IOException {
        switch (kind) {
            case "thread" -> Executors.newFixedThreadPool(1).submit(() -> { }); // never shut down
            case "file" -> OPEN.add(new FileInputStream("/etc/hostname"));      // never closed
            case "memory" -> SEEN.add(new byte[kb * 1024]);                     // never removed
            default -> throw new IllegalArgumentException(kind);
        }
        return Map.of("leaked", kind);
    }
}
