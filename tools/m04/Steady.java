import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends each request at a steady rate, whether or not earlier ones have finished, and reports each address separately.
 *
 *   java Steady.java <seconds> <rate> <url> [<rate> <url> ...]
 *
 * {n:100000} in a url becomes a random number from 1 to 100000. Put POST: in front of a url to send a POST.
 * The first 3 seconds are not counted. Time is counted from when a request should have started.
 */
public class Steady {
    public static void main(String[] a) throws Exception {
        double seconds = Double.parseDouble(a[0]), warmup = 3;
        var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        var threads = new ArrayList<Thread>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 1; i + 1 < a.length; i += 2) {
                double rate = Double.parseDouble(a[i]);
                String url = a[i + 1];
                threads.add(Thread.ofPlatform().start(() -> run(client, pool, url, rate, seconds, warmup)));
            }
            for (Thread t : threads) t.join();
        }
        System.exit(0);
    }

    static void run(HttpClient client, java.util.concurrent.ExecutorService pool, String url, double rate, double seconds, double warmup) {
        List<Double> ms = Collections.synchronizedList(new ArrayList<>());
        var errors = new AtomicInteger();
        var sent = new AtomicInteger();
        long start = System.nanoTime(), from = start + (long) (warmup * 1e9), to = from + (long) (seconds * 1e9);
        for (long n = 0; ; n++) {
            long due = start + (long) (n * 1e9 / rate);
            if (due > to) break;
            long wait;
            while ((wait = due - System.nanoTime()) > 0) java.util.concurrent.locks.LockSupport.parkNanos(wait);
            if (due >= from) sent.incrementAndGet();
            pool.submit(() -> {
                try {
                    var b = HttpRequest.newBuilder(URI.create(fill(url.replaceFirst("^POST:", "")))).timeout(Duration.ofSeconds(10));
                    if (url.startsWith("POST:")) b.POST(HttpRequest.BodyPublishers.noBody());
                    int status = client.send(b.build(), BodyHandlers.ofByteArray()).statusCode();
                    if (due < from) return;
                    if (status == 200) ms.add((System.nanoTime() - due) / 1e6); else errors.incrementAndGet();
                } catch (Exception e) { if (due >= from) errors.incrementAndGet(); }
            });
        }
        long giveUp = System.nanoTime() + 12_000_000_000L;
        while (ms.size() + errors.get() < sent.get() && System.nanoTime() < giveUp)
            java.util.concurrent.locks.LockSupport.parkNanos(20_000_000);
        double[] l = ms.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        System.out.printf("%-46s sent/s=%-5.0f ok=%-6d p50=%-8.2f p95=%-8.2f p99=%-8.2f errors=%d%n",
                url.replaceFirst("https?://[^/]+", ""), rate, l.length, at(l, .50), at(l, .95), at(l, .99), errors.get());
    }

    static String fill(String url) {
        int i = url.indexOf("{n:");
        if (i < 0) return url;
        int end = url.indexOf('}', i);
        long max = Long.parseLong(url.substring(i + 3, end));
        return url.substring(0, i) + ThreadLocalRandom.current().nextLong(1, max + 1) + url.substring(end + 1);
    }

    static double at(double[] l, double q) { return l.length == 0 ? 0 : l[(int) Math.min(l.length - 1, Math.floor(l.length * q))]; }
}
