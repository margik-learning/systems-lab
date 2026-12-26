package lab.m02;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import lab.Db;
import lab.Reply;
import lab.Trace;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 2: writing rows one at a time, in one transaction, or in batches. Needs db/m02.sql. */
@RestController
class Save {
    private static final String INSERT = "INSERT INTO m02_events (order_id, note) VALUES (?, ?)";
    private final Db db;
    private final Reply reply;
    private final Map<String, Collector> collectors = new ConcurrentHashMap<>();

    Save(Db db, Reply reply) { this.db = db; this.reply = reply; }

    /** how=each (a commit per row), onetx (one commit, a round trip per row) or batch (`size` rows per round trip). */
    @PostMapping("/api/m02/events")
    ResponseEntity<byte[]> events(@RequestParam(defaultValue = "1000") int rows,
                                  @RequestParam(defaultValue = "each") String how,
                                  @RequestParam(defaultValue = "100") int size) {
        long t0 = System.nanoTime();
        db.withConnection(c -> {
            c.setAutoCommit(how.equals("each"));
            try (PreparedStatement ps = c.prepareStatement(INSERT)) {
                for (int i = 1; i <= rows; i++) {
                    ps.setLong(1, i);
                    ps.setString(2, "event " + i);
                    if (!how.equals("batch")) ps.executeUpdate();
                    else {
                        ps.addBatch();
                        if (i % size == 0 || i == rows) ps.executeBatch();
                    }
                }
                if (!how.equals("each")) c.commit();
            }
            return null;
        });
        Trace.current().dbNanos += System.nanoTime() - t0;
        return reply.json(Map.of("rows", rows, "how", how));
    }

    /**
     * Saves one event per request. waitMs=0: each request commits by itself. waitMs>0: the first event waits up
     * to that long for company, and everyone in the group shares one commit.
     */
    @GetMapping("/api/m02/event")
    ResponseEntity<byte[]> event(@RequestParam(defaultValue = "1") long id, @RequestParam(defaultValue = "0") int waitMs,
                                 @RequestParam(defaultValue = "100") int size) {
        if (waitMs == 0) insert(List.of(id));
        else collectors.computeIfAbsent(waitMs + "/" + size, k -> new Collector(waitMs, size)).add(id).join();
        return reply.json(Map.of("saved", id));
    }

    private void insert(List<Long> ids) {
        db.withConnection((Connection c) -> {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(INSERT)) {
                for (long id : ids) { ps.setLong(1, id); ps.setString(2, "event"); ps.addBatch(); }
                ps.executeBatch();
                c.commit();
            }
            return null;
        });
    }

    /** One thread that gathers events and writes them together. Started on first use. */
    private class Collector {
        record Waiting(long id, CompletableFuture<Void> done) {}
        private final LinkedBlockingQueue<Waiting> queue = new LinkedBlockingQueue<>();

        Collector(int waitMs, int size) {
            Thread.ofPlatform().daemon().name("m02-collector").start(() -> {
                while (true) {
                    List<Waiting> group = new ArrayList<>();
                    try {
                        group.add(queue.take());
                        long end = System.nanoTime() + waitMs * 1_000_000L;
                        while (group.size() < size) {
                            Waiting next = queue.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS);
                            if (next == null) break;
                            group.add(next);
                        }
                        insert(group.stream().map(Waiting::id).toList());
                        group.forEach(w -> w.done().complete(null));
                    } catch (Exception e) {
                        group.forEach(w -> w.done().completeExceptionally(e));
                    }
                }
            });
        }

        CompletableFuture<Void> add(long id) {
            var w = new Waiting(id, new CompletableFuture<>());
            queue.add(w);
            return w.done();
        }
    }
}
