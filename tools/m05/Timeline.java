import java.net.URI;
import java.net.http.*;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * One line per time slice, so that you can see behaviour change while the load stays the same.
 * Requests are sent at a fixed rate, whether or not earlier ones have finished.
 *
 *   java Timeline.java <url> <requests per second> <seconds> [slice in seconds]
 *
 * It waits for the app to start listening, so you can start it before the app.
 */
public class Timeline {
    public static void main(String[] a) throws Exception {
        String url = a[0];
        int rate = Integer.parseInt(a[1]), seconds = Integer.parseInt(a[2]);
        double slice = a.length > 3 ? Double.parseDouble(a[3]) : 1;
        URI first = URI.create(url.replace("{n}", "1"));
        while (true) try (var s = new java.net.Socket(first.getHost(), first.getPort())) { break; }
            catch (java.io.IOException e) { Thread.sleep(20); }
        int slices = (int) Math.ceil(seconds / slice);
        List<Queue<Long>> times = new ArrayList<>();
        AtomicInteger[] errors = new AtomicInteger[slices];
        for (int i = 0; i < slices; i++) { times.add(new ConcurrentLinkedQueue<>()); errors[i] = new AtomicInteger(); }
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        long start = System.nanoTime();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < rate * seconds; i++) {
                long due = start + (long) (i * 1e9 / rate);
                long wait = due - System.nanoTime();
                if (wait > 0) Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
                int s = (int) Math.min(slices - 1, (due - start) / (slice * 1e9)), n = 1 + (int) (i * 7919L % 100000);
                pool.submit(() -> {
                    try {
                        var req = HttpRequest.newBuilder(URI.create(url.replace("{n}", "" + n))).timeout(java.time.Duration.ofSeconds(20)).build();
                        if (client.send(req, BodyHandlers.discarding()).statusCode() == 200) times.get(s).add(System.nanoTime() - due);
                        else errors[s].incrementAndGet();
                    } catch (Exception e) { errors[s].incrementAndGet(); }
                });
            }
        }
        System.out.printf("%-8s %-8s %-9s %-9s %-9s %s%n", "from s", "ok", "p50 ms", "p99 ms", "max ms", "errors");
        for (int i = 0; i < slices; i++) {
            long[] l = times.get(i).stream().mapToLong(Long::longValue).sorted().toArray();
            if (l.length == 0) System.out.printf("%-8.1f %-8d %-9s %-9s %-9s %d%n", i * slice, 0, "-", "-", "-", errors[i].get());
            else System.out.printf("%-8.1f %-8d %-9.1f %-9.1f %-9.1f %d%n", i * slice, l.length, l[l.length / 2] / 1e6,
                    l[(int) (l.length * 0.99)] / 1e6, l[l.length - 1] / 1e6, errors[i].get());
        }
    }
}
