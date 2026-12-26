package lab.m04;

import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import lab.Reply;
import lab.Trace;
import lab.jpa.OrderEntity;
import lab.jpa.OrderItemEntity;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The same questions asked through an ORM (Hibernate). Every answer says how many statements it took. */
@RestController
class OrmApi {
    record Price(int quantity, BigDecimal price) {}

    private final SessionFactory factory;
    private final Reply reply;

    OrmApi(EntityManagerFactory emf, Reply reply) { this.factory = emf.unwrap(SessionFactory.class); this.reply = reply; }

    /** One unit of work, with every SQL statement counted. */
    private <T> T inSession(Function<Session, T> work) {
        Trace t = Trace.current();
        try (Session s = factory.withOptions().statementInspector((UnaryOperator<String>) sql -> { t.queries++; return sql; }).openSession()) {
            return s.fromTransaction(tx -> work.apply(s));
        }
    }

    /**
     * A customer's orders.
     * fetch = lazy | eager | join | batch: how the items are loaded.  need = items | heads: whether the page uses them.
     */
    @GetMapping("/api/m04/orm/customers/{id}/orders")
    ResponseEntity<byte[]> orders(@PathVariable long id, @RequestParam(defaultValue = "lazy") String fetch,
                                  @RequestParam(defaultValue = "items") String need) {
        return reply.json(inSession(s -> {
            if (fetch.equals("batch")) s.setFetchBatchSize(50);
            int orders = 0, items = 0;
            if (fetch.equals("eager")) {
                for (EagerOrder o : s.createSelectionQuery("from EagerOrder o where o.customerId = :c order by o.id",
                        EagerOrder.class).setParameter("c", id).getResultList()) {
                    orders++;
                    if (need.equals("items")) items += o.items.size();
                }
            } else {
                String hql = "from OrderEntity o " + (fetch.equals("join") ? "join fetch o.items " : "")
                        + "where o.customer.id = :c order by o.id";
                for (OrderEntity o : s.createSelectionQuery(hql, OrderEntity.class).setParameter("c", id).getResultList()) {
                    orders++;
                    if (need.equals("items")) items += o.getItems().size();
                }
            }
            return bill(s, orders, items);
        }));
    }

    /** The first `size` orders with their items. fetch=join asks for a page and a joined collection at once. */
    @GetMapping("/api/m04/orm/customers/{id}/page")
    ResponseEntity<byte[]> page(@PathVariable long id, @RequestParam(defaultValue = "join") String fetch,
                                @RequestParam(defaultValue = "20") int size) {
        return reply.json(inSession(s -> {
            s.setFetchBatchSize(50);
            String hql = "select o from OrderEntity o " + (fetch.equals("join") ? "join fetch o.items " : "")
                    + "where o.customer.id = :c order by o.id";
            List<OrderEntity> page = s.createSelectionQuery(hql, OrderEntity.class).setParameter("c", id)
                    .setMaxResults(size).getResultList();
            int items = 0;
            for (OrderEntity o : page) items += o.getItems().size();
            return bill(s, page.size(), items);
        }));
    }

    /** The money in the first `orders` orders. as = entities | rows | sum: how much of each row becomes an object. */
    @GetMapping("/api/m04/orm/revenue")
    ResponseEntity<byte[]> revenue(@RequestParam(defaultValue = "entities") String as,
                                   @RequestParam(defaultValue = "5000") long orders) {
        return reply.json(inSession(s -> {
            BigDecimal total = BigDecimal.ZERO;
            if (as.equals("entities")) {
                for (OrderItemEntity i : s.createSelectionQuery("from OrderItemEntity i where i.order.id <= :n",
                        OrderItemEntity.class).setParameter("n", orders).getResultList())
                    total = total.add(i.getPrice().multiply(BigDecimal.valueOf(i.getQuantity())));
            } else if (as.equals("rows")) {
                for (Price p : s.createSelectionQuery("select i.quantity, i.price from OrderItemEntity i where i.order.id <= :n",
                        Price.class).setParameter("n", orders).getResultList())
                    total = total.add(p.price().multiply(BigDecimal.valueOf(p.quantity())));
            } else {
                total = s.createSelectionQuery("select sum(i.price * i.quantity) from OrderItemEntity i where i.order.id <= :n",
                        BigDecimal.class).setParameter("n", orders).getSingleResult();
            }
            Map<String, Object> b = bill(s, 0, 0);
            b.keySet().removeAll(List.of("orders", "items"));
            b.put("revenue", total);
            return b;
        }));
    }

    private Map<String, Object> bill(Session s, int orders, int items) {
        Map<String, Object> b = new TreeMap<>();
        b.put("orders", orders);
        b.put("items", items);
        b.put("statements", Trace.current().queries);
        b.put("objectsTracked", s.getStatistics().getEntityCount());
        return b;
    }
}
