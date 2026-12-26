package lab.m06;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Module 6: how a waiting page finds out that something changed. */
@RestController("m06News")
@RequestMapping("/api/m06/news")
class News {
    record Item(int version, long atMillis) {}
    private volatile Item latest = new Item(0, System.currentTimeMillis());
    private final ConcurrentLinkedQueue<DeferredResult<ResponseEntity<Item>>> waiting = new ConcurrentLinkedQueue<>();
    private final List<SseEmitter> streams = new CopyOnWriteArrayList<>();

    @PostMapping
    synchronized Item publish() {
        latest = new Item(latest.version() + 1, System.currentTimeMillis());
        for (DeferredResult<ResponseEntity<Item>> w; (w = waiting.poll()) != null; ) w.setResult(ResponseEntity.ok(latest));
        for (SseEmitter s : streams) try { s.send(latest); } catch (Exception e) { streams.remove(s); }
        return latest;
    }

    /** Polling: answers at once. 204 means nothing new. */
    @GetMapping("/now")
    ResponseEntity<Item> now(@RequestParam int seen) {
        Item i = latest;
        return i.version() > seen ? ResponseEntity.ok(i) : ResponseEntity.noContent().build();
    }

    /** Long polling: the answer is held back until there is news, or 25 seconds have passed. No thread waits. */
    @GetMapping("/wait")
    synchronized DeferredResult<ResponseEntity<Item>> hold(@RequestParam int seen) {
        var r = new DeferredResult<ResponseEntity<Item>>(25_000L, ResponseEntity.noContent().build());
        if (latest.version() > seen) r.setResult(ResponseEntity.ok(latest));
        else { waiting.add(r); r.onCompletion(() -> waiting.remove(r)); }
        return r;
    }

    /** Push: one connection stays open and every change is written into it (server-sent events). */
    @GetMapping("/stream")
    SseEmitter stream() throws java.io.IOException {
        var s = new SseEmitter(0L);
        s.onCompletion(() -> streams.remove(s));
        s.onError(e -> streams.remove(s));
        streams.add(s);
        s.send(SseEmitter.event().comment("open"));
        return s;
    }
}
