package lab.m09;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lab.Orders;
import org.springframework.stereotype.Component;

/** Remembers the order each visit looked at, to show "recently viewed". */
@Component
class RecentlyViewed {
    private static final int KEEP = 10_000;
    private final Map<String, Orders.Order> byVisit = new ConcurrentHashMap<>();
    private final Map<String, Orders.Order> bounded = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Orders.Order> e) { return size() > KEEP; }
    });

    void remember(String visit, Orders.Order o) { byVisit.put(visit, o); }
    void rememberSome(String visit, Orders.Order o) { bounded.put(visit, o); }
    int size() { return byVisit.size() + bounded.size(); }
}
