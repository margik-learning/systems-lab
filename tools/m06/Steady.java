import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/**
 * Sends requests at a steady rate, whether or not the earlier ones have been answered. Real visitors do the same.
 *
 *   java Steady.java <GET|POST> <url> <requests per second> <seconds>
 */
public class Steady {
    public static void main(String[] a) throws Exception {
        double rate = Double.parseDouble(a[2]); int total = (int) (rate * Double.parseDouble(a[3]));
        var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        var took = new ConcurrentLinkedQueue<Long>();
        var results = new ConcurrentSkipListMap<String, AtomicInteger>();
        long start = System.nanoTime();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < total; i++) {
                long at = start + (long) (i * 1e9 / rate);
                for (long w; (w = at - System.nanoTime()) > 0; ) LockSupport.parkNanos(w);
                var req = HttpRequest.newBuilder(URI.create(a[1].replace("{n}", "" + (i + 1)))).timeout(Duration.ofSeconds(60))
                        .method(a[0], HttpRequest.BodyPublishers.noBody()).build();
                pool.submit(() -> {
                    String r;
                    try {
                        int s = client.send(req, BodyHandlers.ofByteArray()).statusCode();
                        r = "" + s;
                        if (s == 200) took.add(System.nanoTime() - at);
                    } catch (Exception e) { r = e.getClass().getSimpleName(); }
                    results.computeIfAbsent(r, k -> new AtomicInteger()).incrementAndGet();
                });
            }
        }
        long[] l = took.stream().mapToLong(Long::longValue).sorted().toArray();
        System.out.printf("sent=%d results=%s", total, new TreeMap<>(results));
        if (l.length > 0) System.out.printf(" p50=%.0fms p99=%.0fms", l[l.length / 2] / 1e6, l[(int) (l.length * .99)] / 1e6);
        System.out.println();
    }
}
