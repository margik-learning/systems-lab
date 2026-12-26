package lab.m02;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lab.Db;
import lab.Reply;
import lab.jpa.OrderEntity;
import lab.jpa.OrderRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 2: work that a framework does behind one line of code, and one feature built three ways. */
@RestController
class Framework {
    private final Pages pages;
    private final Reply reply;

    Framework(Pages pages, Reply reply) { this.pages = pages; this.reply = reply; }

    /** The same order history. how=lazy, fetch or jdbc. */
    @GetMapping("/api/m02/history/{customer}")
    ResponseEntity<byte[]> history(@PathVariable long customer, @RequestParam(defaultValue = "lazy") String how) {
        return reply.json(switch (how) {
            case "fetch" -> pages.fetch(customer);
            case "jdbc" -> pages.jdbc(customer);
            default -> pages.lazy(customer);
        });
    }

    /** Is a transaction really open? call=outside goes through Spring's wrapper, inside does not. */
    @GetMapping("/api/m02/transaction")
    ResponseEntity<byte[]> transaction(@RequestParam(defaultValue = "outside") String call) {
        return reply.json(Map.of("call", call, "transactionOpen",
                call.equals("inside") ? pages.throughThis() : pages.inTransaction()));
    }

    /** Spend per product for one customer. version=a, b or c: the same answer. Used by the module experiment. */
    @GetMapping("/api/m02/spend/{customer}")
    ResponseEntity<byte[]> spend(@PathVariable long customer, @RequestParam(defaultValue = "a") String version) {
        return reply.json(switch (version) {
            case "c" -> pages.spendC(customer);
            case "b" -> pages.spendB(customer);
            default -> pages.spendA(customer);
        });
    }
}

@Service
class Pages {
    record Item(String product, int quantity, BigDecimal price) {}
    record Order(long id, String customer, String status, LocalDateTime placedAt, List<Item> items) {}
    record Spend(String product, int quantity, BigDecimal total) {}
    record Row(long id, String customer, String status, LocalDateTime placedAt, Item item) {}

    private final OrderRepository repo;
    private final EntityManager em;
    private final Db db;

    Pages(OrderRepository repo, EntityManager em, Db db) { this.repo = repo; this.em = em; this.db = db; }

    @Transactional(readOnly = true)
    public List<Order> lazy(long customer) {
        return repo.findByCustomerIdOrderById(customer).stream().map(Pages::view).toList();
    }

    @Transactional(readOnly = true)
    public List<Order> fetch(long customer) {
        return em.createQuery("""
            select o from OrderEntity o join fetch o.customer join fetch o.items i join fetch i.product
            where o.customer.id = :c order by o.id
            """, OrderEntity.class).setParameter("c", customer).getResultList().stream().map(Pages::view).toList();
    }

    public List<Order> jdbc(long customer) {
        List<Row> rows = db.withConnection(c -> Db.query(c, """
            SELECT o.id, c.name, o.status, o.placed_at, p.name, i.quantity, i.price
            FROM orders o JOIN customers c ON c.id = o.customer_id
            JOIN order_items i ON i.order_id = o.id JOIN products p ON p.id = i.product_id
            WHERE o.customer_id = ? ORDER BY o.id
            """, rs -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toLocalDateTime(),
                new Item(rs.getString(5), rs.getInt(6), rs.getBigDecimal(7))), customer));
        Map<Long, Order> byId = new LinkedHashMap<>();
        for (Row r : rows)
            byId.computeIfAbsent(r.id(), k -> new Order(r.id(), r.customer(), r.status(), r.placedAt(), new ArrayList<>()))
                    .items().add(r.item());
        return new ArrayList<>(byId.values());
    }

    private static Order view(OrderEntity o) {
        return new Order(o.getId(), o.getCustomer().getName(), o.getStatus(), o.getPlacedAt(), o.getItems().stream()
                .map(i -> new Item(i.getProduct().getName(), i.getQuantity(), i.getPrice())).toList());
    }

    @Transactional
    public boolean inTransaction() { return TransactionSynchronizationManager.isActualTransactionActive(); }

    /** Calls the method above directly, so Spring's wrapper never sees the call. */
    public boolean throughThis() { return inTransaction(); }

    /** Walks the objects, searches a list for each product, and copies the list on every change. */
    @Transactional(readOnly = true)
    public List<Spend> spendA(long customer) {
        List<Spend> out = List.of();
        for (Order o : lazy(customer))
            for (Item i : o.items()) {
                List<Spend> next = new ArrayList<>();
                int quantity = i.quantity();
                BigDecimal total = i.price().multiply(BigDecimal.valueOf(i.quantity()));
                for (Spend s : out) {
                    if (s.product().equals(i.product())) {
                        quantity += s.quantity();
                        total = total.add(s.total());
                    } else next.add(s);
                }
                next.add(new Spend(i.product(), quantity, total));
                out = next;
            }
        return sorted(out);
    }

    /** One query for all lines, then one pass with a map. */
    public List<Spend> spendB(long customer) {
        List<Item> items = db.withConnection(c -> Db.query(c, """
            SELECT p.name, i.quantity, i.price
            FROM orders o JOIN order_items i ON i.order_id = o.id JOIN products p ON p.id = i.product_id
            WHERE o.customer_id = ?
            """, rs -> new Item(rs.getString(1), rs.getInt(2), rs.getBigDecimal(3)), customer));
        Map<String, Spend> byProduct = new LinkedHashMap<>();
        for (Item i : items)
            byProduct.merge(i.product(), new Spend(i.product(), i.quantity(), i.price().multiply(BigDecimal.valueOf(i.quantity()))),
                    (x, y) -> new Spend(x.product(), x.quantity() + y.quantity(), x.total().add(y.total())));
        return sorted(new ArrayList<>(byProduct.values()));
    }

    /** The database adds up, and only the answer travels. */
    public List<Spend> spendC(long customer) {
        return db.withConnection(c -> Db.query(c, """
            SELECT p.name, sum(i.quantity)::int, sum(i.quantity * i.price) AS total
            FROM orders o JOIN order_items i ON i.order_id = o.id JOIN products p ON p.id = i.product_id
            WHERE o.customer_id = ? GROUP BY p.name ORDER BY total DESC, p.name COLLATE "C" LIMIT 20
            """, rs -> new Spend(rs.getString(1), rs.getInt(2), rs.getBigDecimal(3)), customer));
    }

    private static List<Spend> sorted(List<Spend> all) {
        return all.stream().sorted(java.util.Comparator.comparing(Spend::total).reversed().thenComparing(Spend::product))
                .limit(20).toList();
    }
}
