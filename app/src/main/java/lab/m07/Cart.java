package lab.m07;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import lab.Reply;
import lab.Trace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A shopping cart kept in this copy's memory, or in Redis where every copy can see it. */
@RestController
class Cart {
    private final Map<String, List<String>> memory = new ConcurrentHashMap<>();
    private final StringRedisTemplate redis;
    private final Reply reply;
    private final String copy;

    Cart(StringRedisTemplate redis, Reply reply, @Value("${COPY:one}") String copy) {
        this.redis = redis; this.reply = reply; this.copy = copy;
    }

    @PostMapping("/api/m07/cart/{user}")
    ResponseEntity<byte[]> add(@PathVariable String user, @RequestParam String item, @RequestParam String store) {
        if (store.equals("redis")) redis.opsForList().rightPush("m07:cart:" + user, item);
        else memory.computeIfAbsent(user, k -> new CopyOnWriteArrayList<>()).add(item);
        return show(user, store);
    }

    @GetMapping("/api/m07/cart/{user}")
    ResponseEntity<byte[]> show(@PathVariable String user, @RequestParam String store) {
        long t0 = System.nanoTime();
        List<String> items = store.equals("redis") ? redis.opsForList().range("m07:cart:" + user, 0, -1)
                                                   : memory.getOrDefault(user, List.of());
        if (store.equals("redis")) Trace.current().remoteNanos += System.nanoTime() - t0;
        return reply.json(new Seen(copy, items));
    }
    record Seen(String copy, List<String> items) {}
}
