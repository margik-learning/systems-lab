package lab.m09;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** Moves stock between two shelves. Each shelf has its own lock. */
@Component
class StockLocks {
    private final Map<Long, Object> shelves = new ConcurrentHashMap<>();
    private Object shelf(long id) { return shelves.computeIfAbsent(id, k -> new Object()); }

    /** Locks the first shelf named, then the second. */
    void move(long from, long to) throws InterruptedException {
        synchronized (shelf(from)) {
            Thread.sleep(50);              // the time it takes to count the first shelf
            synchronized (shelf(to)) { }
        }
    }

    /** Always locks the lower number first, so two moves can never hold what the other needs. */
    void moveOrdered(long from, long to) throws InterruptedException {
        synchronized (shelf(Math.min(from, to))) {
            Thread.sleep(50);
            synchronized (shelf(Math.max(from, to))) { }
        }
    }
}
