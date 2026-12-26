import java.net.URI;
import java.net.http.*;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.*;
import java.util.concurrent.*;

/**
 * Sends `together` requests at the same moment, then waits for the next round. Quiet on average, busy for an instant.
 *
 *   java Burst.java <url> <together> <rounds> <ms between rounds>
 */
public class Burst {
    public static void main(String[] a) throws Exception {
        int together = Integer.parseInt(a[1]), rounds = Integer.parseInt(a[2]), every = Integer.parseInt(a[3]);
        var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        var req = HttpRequest.newBuilder(URI.create(a[0])).build();
        var times = new ConcurrentLinkedQueue<Long>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int r = -3; r < rounds; r++) { // the first three rounds warm up and are not counted
                boolean count = r >= 0;
                for (int i = 0; i < together; i++) pool.submit(() -> {
                    long t0 = System.nanoTime();
                    client.send(req, BodyHandlers.discarding());
                    if (count) times.add(System.nanoTime() - t0);
                    return null;
                });
                Thread.sleep(every);
            }
        }
        long[] l = times.stream().mapToLong(Long::longValue).sorted().toArray();
        System.out.printf("together=%d requests=%d p50=%.0f ms  p95=%.0f ms  max=%.0f ms%n",
                together, l.length, l[l.length / 2] / 1e6, l[(int) (l.length * 0.95)] / 1e6, l[l.length - 1] / 1e6);
    }
}
