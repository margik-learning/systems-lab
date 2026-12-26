package lab;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class Orders {
    public record Item(String product, int quantity, BigDecimal price) {}
    public record Order(long id, String customer, String status, LocalDateTime placedAt, List<Item> items) {}
    public record Head(long id, String customer, String status, LocalDateTime placedAt) {}
    public record Line(Head head, Item item) {}
    public record TopProduct(String product, long sold) {}

    private static final String HEAD = """
        SELECT o.id, c.name, o.status, o.placed_at
        FROM orders o JOIN customers c ON c.id = o.customer_id
        """;
    private static final String ITEMS = """
        SELECT p.name, i.quantity, i.price
        FROM order_items i JOIN products p ON p.id = i.product_id
        WHERE i.order_id = ?
        """;

    private final Db db;
    private final Remote remote;

    Orders(Db db, Remote remote) { this.db = db; this.remote = remote; }

    /** One order page: two queries. */
    public Order one(long id) { return db.withConnection(c -> load(c, id)); }

    /** Same page plus a risk check, made while still holding the database connection. */
    public Order oneWithRiskHolding(long id) {
        return db.withConnection(c -> {
            Order o = load(c, id);
            remote.call("risk", o.id());
            return o;
        });
    }

    /** Same page plus the same risk check, made after giving the connection back. */
    public Order oneWithRiskReleased(long id) {
        Order o = db.withConnection(c -> load(c, id));
        remote.call("risk", o.id());
        return o;
    }

    private Order load(Connection c, long id) throws SQLException {
        Head h = Db.query(c, HEAD + "WHERE o.id = ?", rs -> new Head(rs.getLong(1), rs.getString(2),
                rs.getString(3), rs.getTimestamp(4).toLocalDateTime()), id).getFirst();
        return new Order(h.id(), h.customer(), h.status(), h.placedAt(), items(c, id));
    }

    private List<Item> items(Connection c, long orderId) throws SQLException {
        return Db.query(c, ITEMS, rs -> new Item(rs.getString(1), rs.getInt(2), rs.getBigDecimal(3)), orderId);
    }

    /** All orders of a customer. One query for the list, then one more per order. */
    public List<Order> forCustomerNPlusOne(long customerId) {
        return db.withConnection(c -> {
            List<Head> heads = Db.query(c, HEAD + "WHERE o.customer_id = ? ORDER BY o.id",
                    rs -> new Head(rs.getLong(1), rs.getString(2), rs.getString(3),
                            rs.getTimestamp(4).toLocalDateTime()), customerId);
            List<Order> out = new ArrayList<>();
            for (Head h : heads) out.add(new Order(h.id(), h.customer(), h.status(), h.placedAt(), items(c, h.id())));
            return out;
        });
    }

    /** The same answer from one query. */
    public List<Order> forCustomerJoin(long customerId) {
        return db.withConnection(c -> {
            List<Line> lines = Db.query(c, """
                SELECT o.id, c.name, o.status, o.placed_at, p.name, i.quantity, i.price
                FROM orders o
                JOIN customers c ON c.id = o.customer_id
                JOIN order_items i ON i.order_id = o.id
                JOIN products p ON p.id = i.product_id
                WHERE o.customer_id = ? ORDER BY o.id
                """, rs -> new Line(
                    new Head(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toLocalDateTime()),
                    new Item(rs.getString(5), rs.getInt(6), rs.getBigDecimal(7))), customerId);
            Map<Long, Order> byId = new LinkedHashMap<>();
            for (Line l : lines) {
                Head h = l.head();
                byId.computeIfAbsent(h.id(), k -> new Order(h.id(), h.customer(), h.status(), h.placedAt(),
                        new ArrayList<>())).items().add(l.item());
            }
            return new ArrayList<>(byId.values());
        });
    }

    /** A report that reads every order item. */
    public List<TopProduct> topProducts() {
        return db.withConnection(c -> Db.query(c, """
            SELECT p.name, sum(i.quantity) AS sold
            FROM order_items i JOIN products p ON p.id = i.product_id
            GROUP BY p.name ORDER BY sold DESC, p.name LIMIT 10
            """, rs -> new TopProduct(rs.getString(1), rs.getLong(2))));
    }
}
