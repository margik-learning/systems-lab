package lab.m04;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lab.Db;
import lab.Remote;
import lab.Reply;
import lab.Trace;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 4 in plain SQL: paging, importing, long transactions, and one table that grows. */
@RestController
class DataApi {
    record Event(long id, long orderId, String place, LocalDateTime at) {}
    record Sale(long id, long customerId, String status, LocalDateTime placedAt) {}
    record Named(Sale sale, String customer) {}

    private static final Db.Row<Event> EVENT = rs -> new Event(rs.getLong(1), rs.getLong(2), rs.getString(3),
            rs.getTimestamp(4).toLocalDateTime());
    private static final Db.Row<Sale> SALE = rs -> new Sale(rs.getLong(1), rs.getLong(2), rs.getString(3),
            rs.getTimestamp(4).toLocalDateTime());
    private static final String SALES = "SELECT id, customer_id, status, placed_at FROM m04_sales ";

    private final Db db;
    private final Reply reply;
    private final Remote remote;

    DataApi(Db db, Reply reply, Remote remote) { this.db = db; this.reply = reply; this.remote = remote; }

    /** Tracking events of one order. Slow until there is an index on order_id. */
    @GetMapping("/api/m04/orders/{id}/tracking")
    ResponseEntity<byte[]> tracking(@PathVariable long id) {
        return reply.json(db.withConnection(c -> Db.query(c,
                "SELECT id, order_id, place, happened_at FROM m04_tracking WHERE order_id = ? ORDER BY id", EVENT, id)));
    }

    /** All events, newest first, 20 to a page. Give `page` to count from the start, or `before` to go on from an id. */
    @GetMapping("/api/m04/tracking")
    ResponseEntity<byte[]> feed(@RequestParam(defaultValue = "1") long page, @RequestParam(required = false) Long before) {
        String select = "SELECT id, order_id, place, happened_at FROM m04_tracking ";
        return reply.json(db.withConnection(c -> before == null
                ? Db.query(c, select + "ORDER BY id DESC LIMIT 20 OFFSET ?", EVENT, (page - 1) * 20)
                : Db.query(c, select + "WHERE id < ? ORDER BY id DESC LIMIT 20", EVENT, before)));
    }

    /**
     * Inserts `rows` rows into an empty table.
     * mode = each: one statement and one commit per row.  onetx: one statement per row, one commit.
     * batch: 1,000 rows sent together.  multi: 1,000 rows in one INSERT.
     */
    @PostMapping("/api/m04/import")
    ResponseEntity<byte[]> imports(@RequestParam(defaultValue = "10000") int rows, @RequestParam(defaultValue = "each") String mode) {
        return reply.json(db.withConnection(c -> {
            try (Statement s = c.createStatement()) { s.execute("TRUNCATE m04_imports"); }
            long t0 = System.nanoTime();
            c.setAutoCommit(mode.equals("each"));
            try {
                if (mode.equals("multi")) insertMany(c, rows); else insert(c, rows, mode.equals("batch"));
                if (!c.getAutoCommit()) c.commit();
            } catch (SQLException e) {
                if (!c.getAutoCommit()) c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
            long ms = (System.nanoTime() - t0) / 1_000_000;
            return Map.of("mode", mode, "rows", rows, "ms", ms);
        }));
    }

    private void insert(Connection c, int rows, boolean together) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO m04_imports VALUES (?, ?, ?, ?, ?)")) {
            for (int i = 1; i <= rows; i++) {
                fill(ps, 0, i);
                if (!together) ps.executeUpdate();
                else { ps.addBatch(); if (i % 1000 == 0 || i == rows) ps.executeBatch(); }
            }
        }
    }

    private void insertMany(Connection c, int rows) throws SQLException {
        for (int from = 1; from <= rows; from += 1000) {
            int n = Math.min(1000, rows - from + 1);
            String values = "(?, ?, ?, ?, ?), ".repeat(n);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO m04_imports VALUES " + values.substring(0, values.length() - 2))) {
                for (int i = 0; i < n; i++) fill(ps, i * 5, from + i);
                ps.executeUpdate();
            }
        }
    }

    private static void fill(PreparedStatement ps, int at, int i) throws SQLException {
        ps.setLong(at + 1, i); ps.setLong(at + 2, 1 + i * 7919L % 200_000); ps.setLong(at + 3, 1 + i % 1000);
        ps.setString(at + 4, "Depot " + i % 300); ps.setString(at + 5, "imported row number " + i);
    }

    // ---- the table that grows ----

    /** One sale by its key: the small request that everything else can hurt. */
    @GetMapping("/api/m04/sales/{id}")
    ResponseEntity<byte[]> sale(@PathVariable long id) {
        return reply.json(db.withConnection(c -> Db.query(c, SALES + "WHERE id = ?", SALE, id)));
    }

    /** The 10 sales of one customer. */
    @GetMapping("/api/m04/sales/by-customer/{id}")
    ResponseEntity<byte[]> byCustomer(@PathVariable long id) {
        return reply.json(db.withConnection(c -> Db.query(c, SALES + "WHERE customer_id = ? ORDER BY id", SALE, id)));
    }

    /** The newest 100 sales with the customer's name. mode = nplus1 | join. */
    @GetMapping("/api/m04/sales/newest")
    ResponseEntity<byte[]> newest(@RequestParam(defaultValue = "nplus1") String mode) {
        return reply.json(db.withConnection(c -> {
            if (mode.equals("join")) return Db.query(c, """
                SELECT s.id, s.customer_id, s.status, s.placed_at, c.name
                FROM m04_sales s LEFT JOIN customers c ON c.id = 1 + s.customer_id % 20000
                ORDER BY s.id DESC LIMIT 100""", rs -> new Named(SALE.map(rs), rs.getString(5)));
            List<Named> out = new ArrayList<>();
            for (Sale s : Db.query(c, SALES + "ORDER BY id DESC LIMIT 100", SALE))
                out.add(new Named(s, Db.query(c, "SELECT name FROM customers WHERE id = ?",
                        rs -> rs.getString(1), 1 + s.customerId() % 20000).getFirst()));
            return out;
        }));
    }

    /** Marks a sale as shipped, and calls the risk service. call = inside | outside the transaction. */
    @PostMapping("/api/m04/sales/{id}/ship")
    ResponseEntity<byte[]> ship(@PathVariable long id, @RequestParam(defaultValue = "inside") String call) {
        boolean inside = call.equals("inside");
        if (!inside) remote.call("risk", id);
        db.withConnection(c -> {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement("UPDATE m04_sales SET status = 'SHIPPED' WHERE id = ?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
                if (inside) remote.call("risk", id);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
            return null;
        });
        return reply.json(Map.of("shipped", id, "call", call));
    }

    /** A query that keeps the database's CPU busy: totals over the 10,000 items of 2,500 orders, all in memory. */
    @GetMapping("/api/m04/busy")
    ResponseEntity<byte[]> busy(@RequestParam(defaultValue = "1") long from) {
        return reply.json(db.withConnection(c -> Db.query(c, """
            SELECT product_id, sum(quantity * price) FROM order_items
            WHERE order_id BETWEEN ? AND ? GROUP BY product_id ORDER BY 2 DESC LIMIT 5""",
            rs -> Map.of("product", rs.getLong(1), "money", rs.getBigDecimal(2)), from, from + 2499)));
    }
}
