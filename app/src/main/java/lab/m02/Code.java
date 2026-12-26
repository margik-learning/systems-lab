package lab.m02;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPOutputStream;
import lab.Db;
import lab.Orders;
import lab.Reply;
import lab.Trace;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Module 2, part 1: what plain code does with the CPU, memory and bytes. */
@RestController
class Code {
    private final Orders orders;
    private final Reply reply;

    Code(Orders orders, Reply reply) { this.orders = orders; this.reply = reply; }

    /** Counts how many of n orders appear in a payment file of n lines. how=list or set. No database. */
    @GetMapping("/api/m02/match")
    ResponseEntity<byte[]> match(@RequestParam(defaultValue = "100") int n,
                                 @RequestParam(defaultValue = "list") String how) {
        List<Long> paid = new ArrayList<>();
        for (long i = 0; i < n; i++) paid.add(1 + i * 7919 % n + (i % 10 == 0 ? n : 0)); // one in ten is unknown
        int found = how.equals("set") ? countWithSet(paid, n) : countWithList(paid, n);
        return reply.json(Map.of("orders", n, "paid", found, "how", how));
    }

    static int countWithList(List<Long> paid, int n) {
        int found = 0;
        for (long id = 1; id <= n; id++)
            if (paid.contains(id)) found++;
        return found;
    }

    static int countWithSet(List<Long> paid, int n) {
        Set<Long> known = new HashSet<>(paid);
        int found = 0;
        for (long id = 1; id <= n; id++)
            if (known.contains(id)) found++;
        return found;
    }

    /** Builds a text export of n lines. how=concat or builder. No database. */
    @GetMapping("/api/m02/text")
    ResponseEntity<byte[]> text(@RequestParam(defaultValue = "1000") int n,
                                @RequestParam(defaultValue = "concat") String how) {
        String out = how.equals("builder") ? textWithBuilder(n) : textWithConcat(n);
        return reply.json(Map.of("lines", n, "characters", out.length(), "how", how));
    }

    static String textWithConcat(int n) {
        String out = "";
        for (int i = 1; i <= n; i++) out += "order " + i + ",SHIPPED,Product " + i % 1000 + "\n";
        return out;
    }

    static String textWithBuilder(int n) {
        StringBuilder out = new StringBuilder();
        for (int i = 1; i <= n; i++)
            out.append("order ").append(i).append(",SHIPPED,Product ").append(i % 1000).append('\n');
        return out.toString();
    }

    record Slim(long id, String status) {}

    /** The orders of a customer as JSON. shape=full or slim (what the list screen shows). gzip=true compresses it. */
    @GetMapping("/api/m02/customers/{id}/orders")
    ResponseEntity<byte[]> list(@PathVariable long id, @RequestParam(defaultValue = "full") String shape,
                                @RequestParam(defaultValue = "false") boolean gzip) throws IOException {
        List<Orders.Order> all = orders.forCustomerJoin(id);
        ResponseEntity<byte[]> r = reply.json(shape.equals("slim")
                ? all.stream().map(o -> new Slim(o.id(), o.status())).toList() : all);
        if (!gzip) return r;
        var zipped = new ByteArrayOutputStream();
        try (var z = new GZIPOutputStream(zipped)) { z.write(r.getBody()); }
        Trace.current().bytesOut = zipped.size();
        return ResponseEntity.ok().header("Content-Type", "application/json").header("Content-Encoding", "gzip")
                .header("Server-Timing", Trace.current().header()).body(zipped.toByteArray());
    }
}
