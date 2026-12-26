import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A small load generator. Each simulated user sends a request, waits for the answer, and sends the next.
 *
 *   java Load.java <url> <users> <seconds> [warmup seconds]
 *
 * {n} in the url becomes a different number from 1 to 100000 on every request.
 */
public class Load {
    public static void main(String[] a) throws Exception {
        String url = a[0];
        int users = Integer.parseInt(a[1]);
        double seconds = Double.parseDouble(a[2]);
        double warmup = a.length > 3 ? Double.parseDouble(a[3]) : 2;
        // HTTP/1.1 keeps connections open and reuses them, one per user.
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        var latencies = new ConcurrentLinkedQueue<Long>();
        var errors = new AtomicInteger();
        var next = new AtomicInteger();
        long from = System.nanoTime() + (long) (warmup * 1e9), to = from + (long) (seconds * 1e9);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int u = 0; u < users; u++) pool.submit(() -> {
                while (System.nanoTime() < to) {
                    int n = 1 + (int) ((next.incrementAndGet() * 7919L) % 100000);
                    var req = HttpRequest.newBuilder(URI.create(url.replace("{n}", "" + n))).build();
                    long t0 = System.nanoTime();
                    try {
                        int status = client.send(req, BodyHandlers.ofByteArray()).statusCode();
                        long t1 = System.nanoTime();
                        if (t1 < from || t1 > to) continue;
                        if (status == 200) latencies.add(t1 - t0); else errors.incrementAndGet();
                    } catch (Exception e) { errors.incrementAndGet(); }
                }
                return null;
            });
        }
        long[] l = latencies.stream().mapToLong(Long::longValue).sorted().toArray();
        if (l.length == 0) { System.out.println("no successful requests, errors=" + errors); return; }
        System.out.printf("users=%-4d rps=%-8.0f avg=%-8.2f p50=%-8.2f p95=%-8.2f p99=%-8.2f errors=%d%n",
                users, l.length / seconds, Arrays.stream(l).average().orElse(0) / 1e6,
                at(l, .50), at(l, .95), at(l, .99), errors.get());
    }
    static double at(long[] l, double q) { return l[(int) Math.min(l.length - 1, Math.floor(l.length * q))] / 1e6; }
}
