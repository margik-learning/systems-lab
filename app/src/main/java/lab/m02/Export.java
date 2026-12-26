package lab.m02;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import lab.Db;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 2: the same CSV export, once with every row in memory and once row by row. */
@RestController
class Export {
    record Line(long id, long orderId, long productId, int quantity, BigDecimal price) {}

    private static final String SQL = "SELECT id, order_id, product_id, quantity, price FROM order_items ORDER BY id LIMIT ?";
    private final Db db;

    Export(Db db) { this.db = db; }

    @GetMapping("/api/m02/export")
    void export(@RequestParam(defaultValue = "10000") int rows, @RequestParam(defaultValue = "all") String how,
                HttpServletResponse res) throws IOException {
        res.setContentType("text/csv");
        if (how.equals("stream")) stream(rows, res); else all(rows, res);
    }

    private void all(int rows, HttpServletResponse res) throws IOException {
        List<Line> lines = db.withConnection(c -> Db.query(c, SQL, Export::line, rows));
        StringBuilder text = new StringBuilder();
        for (Line l : lines) text.append(csv(l));
        res.getOutputStream().write(text.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** PostgreSQL sends rows in portions only inside a transaction and with a fetch size. */
    private void stream(int rows, HttpServletResponse res) throws IOException {
        Writer out = new OutputStreamWriter(res.getOutputStream(), StandardCharsets.UTF_8);
        db.withConnection(c -> {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(SQL)) {
                ps.setFetchSize(500);
                ps.setInt(1, rows);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) out.write(csv(line(rs)));
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } finally {
                c.rollback();
            }
            return null;
        });
        out.flush();
    }

    private static Line line(ResultSet rs) throws java.sql.SQLException {
        return new Line(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getInt(4), rs.getBigDecimal(5));
    }

    private static String csv(Line l) {
        return l.id() + "," + l.orderId() + "," + l.productId() + "," + l.quantity() + "," + l.price() + "\n";
    }
}
