package lab.m03;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lab.Db;
import lab.Orders;
import lab.Remote;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Project 1: seven versions of one API. All of them check the customer with the risk service and return
 * the customer's orders with their items. The answer is the same, byte for byte.
 */
@RestController
@RequestMapping("/api/m03/history")
class History {
    private static final String HEADS = """
        SELECT o.id, c.name, o.status, o.placed_at
        FROM orders o JOIN customers c ON c.id = o.customer_id
        WHERE o.customer_id = ? ORDER BY o.id
        """;
    private static final String ITEMS = """
        SELECT p.name, i.quantity, i.price
        FROM order_items i JOIN products p ON p.id = i.product_id
        WHERE i.order_id = ? ORDER BY i.id
        """;
    private static final String ITEMS_FOR_ALL = """
        SELECT i.order_id, p.name, i.quantity, i.price
        FROM order_items i JOIN products p ON p.id = i.product_id
        WHERE i.order_id = ANY (?) ORDER BY i.id
        """;
    private static final String JOINED = """
        SELECT o.id, c.name, o.status, o.placed_at, p.name, i.quantity, i.price
        FROM orders o
        JOIN customers c ON c.id = o.customer_id
        JOIN order_items i ON i.order_id = o.id
        JOIN products p ON p.id = i.product_id
        WHERE o.customer_id = ? ORDER BY o.id, i.id
        """;

    private final Db db;
    private final Remote remote;
    private final Reply reply;
    private final Object printer = new Object();

    History(Db db, Remote remote, Reply reply) { this.db = db; this.remote = remote; this.reply = reply; }

    @GetMapping("/a/{id}")
    ResponseEntity<byte[]> a(@PathVariable long id) {
        remote.call("risk", id);
        return reply.json(db.withConnection(c -> {
            List<Orders.Order> out = new ArrayList<>();
            for (Orders.Head h : heads(c, id)) out.add(order(h, items(c, h.id())));
            return out;
        }));
    }

    @GetMapping("/b/{id}")
    ResponseEntity<byte[]> b(@PathVariable long id) {
        remote.call("risk", id);
        return reply.json(db.withConnection(c -> joined(c, id)));
    }

    @GetMapping("/c/{id}")
    ResponseEntity<byte[]> c(@PathVariable long id) {
        remote.call("risk", id);
        List<Orders.Order> out = new ArrayList<>();
        for (Orders.Head h : db.withConnection(c -> heads(c, id)))
            out.add(order(h, db.withConnection(c -> items(c, h.id()))));
        return reply.json(out);
    }

    @GetMapping("/d/{id}")
    ResponseEntity<byte[]> d(@PathVariable long id) {
        return reply.json(db.withConnection(c -> {
            List<Orders.Order> out = joined(c, id);
            remote.call("risk", id);
            return out;
        }));
    }

    @GetMapping("/e/{id}")
    ResponseEntity<byte[]> e(@PathVariable long id) {
        remote.call("risk", id);
        return reply.json(db.withConnection(c -> {
            Map<Long, Orders.Order> byId = new LinkedHashMap<>();
            for (Orders.Head h : heads(c, id)) byId.put(h.id(), order(h, new ArrayList<>()));
            record Line(long order, Orders.Item item) {}
            for (Line l : Db.query(c, ITEMS_FOR_ALL, rs -> new Line(rs.getLong(1), item(rs, 2)),
                    (Object) byId.keySet().toArray(Long[]::new)))
                byId.get(l.order()).items().add(l.item());
            return new ArrayList<>(byId.values());
        }));
    }

    @GetMapping("/f/{id}")
    ResponseEntity<byte[]> f(@PathVariable long id) {
        synchronized (printer) {
            remote.call("risk", id);
            return reply.json(db.withConnection(c -> joined(c, id)));
        }
    }

    @GetMapping("/g/{id}")
    ResponseEntity<byte[]> g(@PathVariable long id) {
        remote.call("risk", id);
        List<Orders.Order> orders = db.withConnection(c -> joined(c, id));
        List<Orders.Order> out = new ArrayList<>();
        for (Orders.Order o : orders) {
            out.add(o);
            reply.json(out);   // builds the page again after every order, to check its size
        }
        return reply.json(out);
    }

    private static List<Orders.Head> heads(Connection c, long customer) throws SQLException {
        return Db.query(c, HEADS, History::head, customer);
    }

    private static List<Orders.Item> items(Connection c, long order) throws SQLException {
        return Db.query(c, ITEMS, rs -> item(rs, 1), order);
    }

    private static List<Orders.Order> joined(Connection c, long customer) throws SQLException {
        record Line(Orders.Head head, Orders.Item item) {}
        Map<Long, Orders.Order> byId = new LinkedHashMap<>();
        for (Line l : Db.query(c, JOINED, rs -> new Line(head(rs), item(rs, 5)), customer))
            byId.computeIfAbsent(l.head().id(), k -> order(l.head(), new ArrayList<>())).items().add(l.item());
        return new ArrayList<>(byId.values());
    }

    private static Orders.Head head(ResultSet rs) throws SQLException {
        return new Orders.Head(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toLocalDateTime());
    }

    private static Orders.Item item(ResultSet rs, int from) throws SQLException {
        return new Orders.Item(rs.getString(from), rs.getInt(from + 1), rs.getBigDecimal(from + 2));
    }

    private static Orders.Order order(Orders.Head h, List<Orders.Item> items) {
        return new Orders.Order(h.id(), h.customer(), h.status(), h.placedAt(), items);
    }
}
