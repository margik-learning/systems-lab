import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Many clients lost their connection at the same moment and want it back.
 *   java tools/m08/Reconnect.java <url> <clients> now|spread
 * now: try at once, and try again at once after a failure.
 * spread: wait a random part of 10 seconds first, and a random, growing wait after a failure.
 * Every try gives up after one second.
 */
public class Reconnect {
    public static void main(String[] a) throws Exception {
        int clients = Integer.parseInt(a[1]);
        boolean spread = a[2].equals("spread");
        var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        var tries = new AtomicInteger(); var connected = new AtomicInteger();
        int[] triesBefore = {0};
        long start = System.nanoTime();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < clients; i++) pool.submit(() -> {
                if (spread) Thread.sleep(ThreadLocalRandom.current().nextInt(10_000));
                for (int failed = 0; System.nanoTime() - start < 20_000_000_000L; ) {
                    tries.incrementAndGet();
                    try {
                        var r = http.send(HttpRequest.newBuilder(URI.create(a[0])).timeout(Duration.ofSeconds(1)).build(), BodyHandlers.discarding());
                        if (r.statusCode() == 200) { connected.incrementAndGet(); return null; }
                    } catch (Exception e) { /* counted as a try that failed */ }
                    failed++;
                    if (spread) Thread.sleep(ThreadLocalRandom.current().nextInt(Math.min(8000, 1000 << Math.min(failed, 3))));
                    else Thread.sleep(10);
                }
                return null;
            });
            System.out.printf("%5s %12s %12s%n", "time", "tries in 1 s", "connected");
            while (connected.get() < clients && System.nanoTime() - start < 21_000_000_000L) {
                Thread.sleep(1000);
                int t = tries.get();
                System.out.printf("%4.0fs %12d %12d%n", (System.nanoTime() - start) / 1e9, t - triesBefore[0], connected.get());
                triesBefore[0] = t;
            }
        }
        System.out.printf("%s: %d of %d connected, %d tries, %.1f s%n", a[2], connected.get(), clients, tries.get(), (System.nanoTime() - start) / 1e9);
    }
}
