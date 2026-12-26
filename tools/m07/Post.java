import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Closed load for module 7: POST requests, and requests that lean on one popular key.
 *   java Post.java <GET|POST> <url> <users> <seconds> <warmup> [keys] [percent of requests that use key 1]
 * {port} in the url becomes one of the ports in the PORTS setting, for example PORTS=8081,8082.
 * {k} in the url becomes a key from 1 to `keys`. Latency is shown for all requests and, when there is a popular key,
 * separately for the shard of key 1 and for the other two shards (key % 3).
 */
public class Post {
    public static void main(String[] a) throws Exception {
        String method = a[0], url = a[1];
        int users = Integer.parseInt(a[2]), keys = a.length > 5 ? Integer.parseInt(a[5]) : 1000;
        int hot = a.length > 6 ? Integer.parseInt(a[6]) : 0;
        double seconds = Double.parseDouble(a[3]), warm = Double.parseDouble(a[4]);
        String[] ports = System.getenv().getOrDefault("PORTS", "8080").split(",");
        var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        var same = new ConcurrentLinkedQueue<Long>(); var other = new ConcurrentLinkedQueue<Long>();
        var stale = new AtomicInteger(); var errors = new AtomicInteger();
        long from = System.nanoTime() + (long) (warm * 1e9), to = from + (long) (seconds * 1e9);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int u = 0; u < users; u++) pool.submit(() -> {
                while (System.nanoTime() < to) {
                    var r = ThreadLocalRandom.current();
                    int k = r.nextInt(100) < hot ? 1 : 1 + r.nextInt(keys);
                    var req = HttpRequest.newBuilder(URI.create(url.replace("{k}", "" + k)
                            .replace("{port}", ports[r.nextInt(ports.length)])))
                            .method(method, HttpRequest.BodyPublishers.noBody()).build();
                    long t0 = System.nanoTime();
                    try {
                        var res = client.send(req, HttpResponse.BodyHandlers.ofString());
                        long t1 = System.nanoTime();
                        if (t1 < from || t1 > to) continue;
                        if (res.statusCode() != 200) { errors.incrementAndGet(); continue; }
                        if (res.body().contains("\"sawOwnWrite\":false")) stale.incrementAndGet();
                        (k % 3 == 1 ? same : other).add(t1 - t0);
                    } catch (Exception e) { errors.incrementAndGet(); }
                }
                return null;
            });
        }
        var all = new ArrayList<Long>(same); all.addAll(other);
        print("all", all, seconds);
        if (hot > 0) { print("shard of key 1", new ArrayList<>(same), seconds); print("other shards", new ArrayList<>(other), seconds); }
        System.out.println("errors=" + errors + (url.contains("readFrom") ? " stale reads=" + stale + " of " + all.size() : ""));
    }
    static void print(String name, List<Long> l, double s) {
        if (l.isEmpty()) { System.out.println(name + ": none"); return; }
        Collections.sort(l);
        System.out.printf("%-15s rps=%-7.0f p50=%-8.2f p99=%.2f%n", name, l.size() / s, l.get(l.size() / 2) / 1e6, l.get((int) (l.size() * .99)) / 1e6);
    }
}
