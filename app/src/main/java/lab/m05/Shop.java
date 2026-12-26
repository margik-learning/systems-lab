package lab.m05;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lab.Db;
import lab.Remote;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Project 2: a shop that was fine at launch and gets slower every month.
 * The methods named `...Fixed` are one possible repair of each. Try your own before you read them.
 * Switch a repair on with: curl -X POST 'localhost:8080/api/m05/shop/fixes?on=history,product'
 */
@RestController
class Shop {
    record Item(long productId, int quantity, BigDecimal price) {}
    record Order(long id, String status, List<Item> items) {}

    private static final int CUSTOMERS = 200;
    private final Db db;
    private final Remote remote;
    private final Reply reply;
    private volatile Set<String> fixes = Set.of();

    Shop(Db db, Remote remote, Reply reply) { this.db = db; this.remote = remote; this.reply = reply; }

    @PostMapping("/api/m05/shop/fixes")
    Set<String> fixes(@RequestParam(defaultValue = "") String on) { return fixes = Set.of(on.isBlank() ? new String[0] : on.split(",")); }

    // ---- order history ---------------------------------------------------------------------

    @GetMapping("/api/m05/shop/customers/{n}/orders")
    ResponseEntity<byte[]> history(@PathVariable long n) {
        long customer = 1 + n % CUSTOMERS;
        return reply.json(fixes.contains("history") ? historyFixed(customer) : historyNow(customer));
    }

    private List<Order> historyNow(long customer) {
        return db.withConnection(c -> {
            List<Order> orders = Db.query(c, "SELECT id, status FROM m05_orders WHERE customer_id = ? ORDER BY id DESC",
                    rs -> new Order(rs.getLong(1), rs.getString(2), new ArrayList<>()), customer);
            for (Order o : orders) o.items().addAll(Db.query(c,
                    "SELECT product_id, quantity, price FROM m05_order_items WHERE order_id = ?",
                    rs -> new Item(rs.getLong(1), rs.getInt(2), rs.getBigDecimal(3)), o.id()));
            return orders;
        });
    }

    private List<Order> historyFixed(long customer) {
        return db.withConnection(c -> {
            Map<Long, Order> byId = new LinkedHashMap<>();
            Db.query(c, """
                SELECT o.id, o.status, i.product_id, i.quantity, i.price
                FROM (SELECT id, status FROM m05_orders WHERE customer_id = ? ORDER BY id DESC LIMIT 20) o
                JOIN m05_order_items i ON i.order_id = o.id ORDER BY o.id DESC
                """, rs -> byId.computeIfAbsent(rs.getLong(1), id -> order(id, rs))
                    .items().add(new Item(rs.getLong(3), rs.getInt(4), rs.getBigDecimal(5))), customer);
            return new ArrayList<>(byId.values());
        });
    }

    private static Order order(long id, java.sql.ResultSet rs) {
        try { return new Order(id, rs.getString(2), new ArrayList<>()); }
        catch (SQLException e) { throw new IllegalStateException(e); }
    }

    // ---- product page ----------------------------------------------------------------------

    private final Map<String, byte[]> viewedPages = new ConcurrentHashMap<>();
    private final Map<String, byte[]> viewedPagesFixed = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) { return size() > 500; }
    });
    private final AtomicLong visits = new AtomicLong();

    @GetMapping("/api/m05/shop/products/{n}")
    ResponseEntity<byte[]> product(@PathVariable long n) {
        String name = db.withConnection(c -> Db.query(c, "SELECT name FROM products WHERE id = ?",
                rs -> rs.getString(1), 1 + n % 1000)).getFirst();
        byte[] page = new byte[80 * 1024]; // the page and its pictures
        page[0] = (byte) name.length();
        String session = "session-" + visits.incrementAndGet();
        if (fixes.contains("product")) viewedPagesFixed.put(session, page); else viewedPages.put(session, page);
        return reply.json(Map.of("name", name, "bytes", page.length));
    }

    // ---- delivery quote --------------------------------------------------------------------

    @GetMapping("/api/m05/shop/quote/{n}")
    ResponseEntity<byte[]> quote(@PathVariable long n) {
        if (fixes.contains("quote")) {
            String name = db.withConnection(c -> customerName(c, n));
            return reply.json(Map.of("customer", name, "price", remote.call("price", n)));
        }
        return reply.json(db.withConnection(c -> Map.of("customer", customerName(c, n), "price", remote.call("price", n))));
    }

    private String customerName(Connection c, long n) throws SQLException {
        return Db.query(c, "SELECT name FROM customers WHERE id = ?", rs -> rs.getString(1), 1 + n % 20000).getFirst();
    }

    // ---- place an order --------------------------------------------------------------------

    @GetMapping("/api/m05/shop/place/{n}") // GET so that the simple load tool can call it
    ResponseEntity<byte[]> place(@PathVariable long n) {
        long customer = 1 + n % CUSTOMERS;
        if (fixes.contains("place")) {
            remote.call("risk", customer);
            return reply.json(Map.of("order", inTransaction(c -> {
                long id = insertOrder(c, customer);
                addToDayTotal(c);
                return id;
            })));
        }
        return reply.json(Map.of("order", inTransaction(c -> {
            addToDayTotal(c);
            remote.call("risk", customer);
            return insertOrder(c, customer);
        })));
    }

    private void addToDayTotal(Connection c) throws SQLException {
        Db.query(c, "UPDATE m05_day_totals SET orders = orders + 1, revenue = revenue + 20 WHERE day = date '2026-01-01' RETURNING orders",
                rs -> rs.getLong(1));
    }

    private long insertOrder(Connection c, long customer) throws SQLException {
        long id = Db.query(c, "INSERT INTO m05_orders (customer_id, status) VALUES (?, 'PLACED') RETURNING id",
                rs -> rs.getLong(1), customer).getFirst();
        Db.query(c, "INSERT INTO m05_order_items (order_id, product_id, quantity, price) VALUES (?, ?, 1, 20) RETURNING id",
                rs -> rs.getLong(1), id, 1 + id % 1000);
        return id;
    }

    private <T> T inTransaction(Db.Work<T> work) {
        return db.withConnection(c -> {
            c.setAutoCommit(false);
            try {
                T out = work.run(c);
                c.commit();
                return out;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        });
    }

    // ---- the calendar ----------------------------------------------------------------------

    /** One more month of history: 25 orders with 3 items for each of the 200 customers. */
    @PostMapping("/api/m05/shop/month")
    Map<String, Object> month() {
        return db.withConnection(c -> {
            try (var s = c.createStatement()) {
                s.execute("""
                    WITH o AS (INSERT INTO m05_orders (customer_id, status)
                               SELECT cu, 'DELIVERED' FROM generate_series(1, 200) cu, generate_series(1, 25) RETURNING id)
                    INSERT INTO m05_order_items (order_id, product_id, quantity, price)
                    SELECT o.id, 1 + (o.id * n) % 1000, 1, 20 FROM o, generate_series(1, 3) n""");
                s.execute("ANALYZE m05_orders; ANALYZE m05_order_items");
            }
            return Map.of("orders", Db.query(c, "SELECT count(*) FROM m05_orders", rs -> rs.getLong(1)).getFirst());
        });
    }
}
