package lab.m07;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import lab.Db;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Reading from a replica, and data cut into shards. */
@RestController
class Copies {
    private static final String STATUS = "SELECT status FROM m07_status WHERE order_id = ?";
    private static final String SPENT = "SELECT count(*), sum(amount) FROM m07_orders WHERE customer_id = ?";
    private final Db db;
    private final Pools pools;
    private final Reply reply;

    Copies(Db db, Pools pools, Reply reply) { this.db = db; this.pools = pools; this.reply = reply; }

    @GetMapping("/api/m07/status/{id}")
    ResponseEntity<byte[]> status(@PathVariable long id, @RequestParam String from) {
        Db.Work<List<String>> read = c -> Db.query(c, STATUS, rs -> rs.getString(1), id);
        return reply.json(Map.of("from", from, "status",
                (from.equals("replica") ? pools.onReplica(read) : db.withConnection(read)).getFirst()));
    }

    /** Changes the status, then reads it straight back from `readFrom`. Reports whether the reader saw the change. */
    @PostMapping("/api/m07/status/{id}")
    ResponseEntity<byte[]> change(@PathVariable long id, @RequestParam String readFrom,
                                  @RequestParam(defaultValue = "0") int waitMs) throws InterruptedException {
        String now = "S" + ThreadLocalRandom.current().nextLong(1_000_000_000);
        db.withConnection(c -> Db.query(c, "UPDATE m07_status SET status = ? WHERE order_id = ? RETURNING 1",
                rs -> 1, now, id));
        if (waitMs > 0) Thread.sleep(waitMs);
        Db.Work<List<String>> read = c -> Db.query(c, STATUS, rs -> rs.getString(1), id);
        String seen = (readFrom.equals("replica") ? pools.onReplica(read) : db.withConnection(read)).getFirst();
        return reply.json(Map.of("sawOwnWrite", seen.equals(now)));
    }

    /** One customer lives on one shard, so one shard does the work. */
    @GetMapping("/api/m07/shards/customer/{id}")
    ResponseEntity<byte[]> customer(@PathVariable long id) {
        int shard = (int) (id % pools.shardCount());
        return reply.json(Map.of("shard", shard, "orders", pools.onShard(shard,
                c -> Db.query(c, SPENT, rs -> rs.getLong(1), id)).getFirst()));
    }

    /** A product's orders are on every shard, so every shard is asked, one after another. */
    @GetMapping("/api/m07/shards/product/{id}")
    ResponseEntity<byte[]> product(@PathVariable long id) {
        List<Long> parts = new ArrayList<>();
        for (int s = 0; s < pools.shardCount(); s++)
            parts.add(pools.onShard(s, c -> Db.query(c, "SELECT count(*) FROM m07_orders WHERE product_id = ?",
                    rs -> rs.getLong(1), id)).getFirst());
        return reply.json(Map.of("perShard", parts));
    }
}
