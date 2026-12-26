package lab.m09;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lab.Db;
import lab.Orders;
import lab.Remote;
import lab.Reply;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** One endpoint for each kind of evidence in module 9. The default is the slow version. */
@RestController
@RequestMapping("/api/m09")
class Diagnose {
    private final Orders orders; private final Db db; private final Remote remote; private final Reply reply;
    private final Receipts receipts; private final RecentlyViewed viewed; private final StockLocks shelves;
    private final String services;
    private final HttpClient shared = newClient();

    Diagnose(Orders orders, Db db, Remote remote, Reply reply, Receipts receipts, RecentlyViewed viewed,
             StockLocks shelves, @Value("${lab.services-url}") String services) {
        this.orders = orders; this.db = db; this.remote = remote; this.reply = reply;
        this.receipts = receipts; this.viewed = viewed; this.shelves = shelves; this.services = services;
    }

    /** One quote in twenty needs a slow supplier. */
    @GetMapping("/quote/{id}")
    ResponseEntity<byte[]> quote(@PathVariable long id) throws InterruptedException {
        Thread.sleep(id % 20 == 0 ? 400 : 5);
        return reply.json(Map.of("id", id));
    }

    @GetMapping("/receipt/{id}")
    ResponseEntity<byte[]> receipt(@PathVariable long id, @RequestParam(defaultValue = "text") String rules) {
        Orders.Order o = orders.one(id);
        return reply.json(rules.equals("ready") ? receipts.printReady(o) : receipts.print(o));
    }

    @GetMapping("/viewed/{id}")
    ResponseEntity<byte[]> view(@PathVariable long id, @RequestParam(defaultValue = "all") String keep) {
        Orders.Order o = orders.one(id);
        String visit = UUID.randomUUID().toString();
        if (keep.equals("some")) viewed.rememberSome(visit, o); else viewed.remember(visit, o);
        return reply.json(o);
    }

    @GetMapping("/export")
    ResponseEntity<byte[]> export(@RequestParam long customer, @RequestParam(defaultValue = "concat") String mode) {
        List<Orders.Order> all = orders.forCustomerJoin(customer);
        return reply.json(Map.of("csv", mode.equals("builder") ? csvBuilder(all) : csvConcat(all)));
    }

    private static String csvConcat(List<Orders.Order> all) {
        String csv = "";
        for (var o : all) for (var i : o.items()) csv += o.id() + "," + i.product() + "," + i.quantity() + "," + i.price() + "\n";
        return csv;
    }

    private static String csvBuilder(List<Orders.Order> all) {
        var csv = new StringBuilder();
        for (var o : all) for (var i : o.items())
            csv.append(o.id()).append(',').append(i.product()).append(',').append(i.quantity()).append(',').append(i.price()).append('\n');
        return csv.toString();
    }

    @GetMapping("/move")
    ResponseEntity<byte[]> move(@RequestParam long from, @RequestParam long to,
                                @RequestParam(defaultValue = "asked") String order) throws InterruptedException {
        if (order.equals("sorted")) shelves.moveOrdered(from, to); else shelves.move(from, to);
        return reply.json(Map.of("moved", true));
    }

    static final String CARRIERS = """
        SELECT s.carrier, sum(i.quantity * i.price) AS value
        FROM m09_shipments s JOIN order_items i ON i.order_id = s.order_id
        WHERE s.country = ? AND s.city = ? AND s.warehouse = ?
        GROUP BY s.carrier ORDER BY s.carrier
        """;

    @GetMapping("/carriers")
    ResponseEntity<byte[]> carriers(@RequestParam(defaultValue = "3") int n) {
        return reply.json(db.withConnection(c -> Db.query(c, CARRIERS,
                rs -> Map.of("carrier", rs.getString(1), "value", rs.getBigDecimal(2)),
                "country-" + n, "city-" + n, "warehouse-" + n)));
    }

    static final String FIRST = "SELECT order_id, city FROM m09_shipments WHERE carrier = ? ORDER BY order_id LIMIT 20";

    /** The first 20 shipments of a carrier. */
    @GetMapping("/first")
    ResponseEntity<byte[]> first(@RequestParam String carrier) {
        return reply.json(db.withConnection(c -> Db.query(c, FIRST,
                rs -> Map.of("order", rs.getLong(1), "city", rs.getString(2)), carrier)));
    }

    /** Takes one item from stock and asks the stock service to confirm. */
    @GetMapping("/reserve")
    ResponseEntity<byte[]> reserve(@RequestParam long product, @RequestParam(defaultValue = "inside") String confirm) {
        if (confirm.equals("before")) remote.call("stock", product);
        db.withConnection(c -> {
            c.setAutoCommit(false);
            try {
                take(c, product);
                if (confirm.equals("inside")) remote.call("stock", product);
                c.commit();
                return null;
            } catch (SQLException | RuntimeException e) { c.rollback(); throw e; }
            finally { c.setAutoCommit(true); }
        });
        return reply.json(Map.of("reserved", product));
    }

    private static void take(Connection c, long product) throws SQLException {
        try (var ps = c.prepareStatement("UPDATE m09_stock SET quantity = quantity - 1 WHERE product_id = ?")) {
            ps.setLong(1, product); ps.executeUpdate();
        }
    }

    private static HttpClient newClient() { return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build(); }

    /** Asks for a price. client=new builds an HTTP client for every call. */
    @GetMapping("/price/{id}")
    ResponseEntity<byte[]> price(@PathVariable long id, @RequestParam(defaultValue = "new") String client) throws Exception {
        var req = HttpRequest.newBuilder(URI.create(services + "/svc/price?id=" + id)).build();
        if (client.equals("shared")) return reply.json(shared.send(req, BodyHandlers.ofString()).body());
        try (HttpClient one = newClient()) { return reply.json(one.send(req, BodyHandlers.ofString()).body()); }
    }

    /** An order page with a risk check and a receipt. fix is none, pool, rules or both. */
    @GetMapping("/account/{id}")
    ResponseEntity<byte[]> account(@PathVariable long id, @RequestParam(defaultValue = "none") String fix) {
        boolean release = fix.equals("pool") || fix.equals("both"), ready = fix.equals("rules") || fix.equals("both");
        Orders.Order o = release ? orders.oneWithRiskReleased(id) : orders.oneWithRiskHolding(id);
        return reply.json(ready ? receipts.printReady(o) : receipts.print(o));
    }
}
