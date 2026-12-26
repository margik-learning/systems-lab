import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.LockSupport;

/**
 * Open load that steps up: requests arrive on a clock, whether or not earlier ones have finished.
 *   java Step.java <url> <rps before> <rps after> <second of the step> <total seconds>
 * Prints one line per `every` seconds, by the time the requests ARRIVED.
 */
public class Step {
    public static void main(String[] a) throws Exception {
        String url = a[0]; int before = Integer.parseInt(a[1]), after = Integer.parseInt(a[2]);
        int step = Integer.parseInt(a[3]), total = Integer.parseInt(a[4]), every = a.length > 5 ? Integer.parseInt(a[5]) : 5;
        var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        var lat = new ConcurrentSkipListMap<Integer, Queue<Long>>(); var bad = new ConcurrentHashMap<Integer, AtomicInteger>();
        var inFlight = new AtomicInteger(); var peak = new ConcurrentHashMap<Integer, Integer>();
        long start = System.nanoTime();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (double t = 0; t < total; t += 1.0 / (t < step ? before : after)) {
                long at = start + (long) (t * 1e9);
                while (System.nanoTime() < at) LockSupport.parkNanos(at - System.nanoTime());
                int slot = (int) (t / every);
                pool.submit(() -> {
                    peak.merge(slot, inFlight.incrementAndGet(), Math::max);
                    try {
                        int s = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).build(),
                                HttpResponse.BodyHandlers.ofByteArray()).statusCode();
                        if (s == 200) lat.computeIfAbsent(slot, k -> new ConcurrentLinkedQueue<>()).add(System.nanoTime() - at);
                        else bad.computeIfAbsent(slot, k -> new AtomicInteger()).incrementAndGet();
                    } catch (Exception e) { bad.computeIfAbsent(slot, k -> new AtomicInteger()).incrementAndGet(); }
                    finally { inFlight.decrementAndGet(); }
                });
            }
        }
        System.out.println("seconds    arrived/s  p50 ms    p99 ms    failed  most in flight");
        for (int s = 0; s * every < total; s++) {
            long[] l = lat.getOrDefault(s, new LinkedList<>()).stream().mapToLong(x -> x).sorted().toArray();
            int f = bad.getOrDefault(s, new AtomicInteger()).get();
            System.out.printf("%3d to %-3d %-10d %-9.0f %-9.0f %-7d %d%n", s * every, (s + 1) * every, (l.length + f) / every,
                    l.length == 0 ? 0 : l[l.length / 2] / 1e6, l.length == 0 ? 0 : l[(int) (l.length * .99)] / 1e6, f, peak.getOrDefault(s, 0));
        }
    }
}
