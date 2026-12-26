import java.net.URI;
import java.net.http.*;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Project 2: replays months of growth. Each month adds data and a few more users, then runs load for some seconds.
 *
 *   java Months.java <first month> <last month> [seconds per month] [grow|same]
 *
 * grow adds each month's orders first. same runs that month's number of users on the data that is already there.
 */
public class Months {
    static final String[] NAMES = {"history", "product", "quote", "place"};
    static final String[] PATHS = {"customers/%d/orders", "products/%d", "quote/%d", "place/%d"};
    static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    public static void main(String[] a) throws Exception {
        int from = Integer.parseInt(a[0]), to = Integer.parseInt(a[1]), seconds = a.length > 2 ? Integer.parseInt(a[2]) : 8;
        String app = "http://localhost:8080";
        boolean grow = a.length < 4 || a[3].equals("grow");
        System.out.printf("%-6s %-6s %-6s | %-15s %-15s %-15s %-15s | %-7s %-8s %s%n", "month", "users", "rps",
                "history p50/p99", "product p50/p99", "quote p50/p99", "place p50/p99", "live MB", "gc ms", "errors");
        for (int m = from; m <= to; m++) {
            if (grow) send(HttpRequest.newBuilder(URI.create(app + "/api/m05/shop/month")).POST(HttpRequest.BodyPublishers.noBody()).build());
            int users = 8 + 4 * m;
            long gc0 = number(get(app + "/api/m05/memory"), "gcMs");
            List<Queue<Long>> times = new ArrayList<>();
            for (String n : NAMES) times.add(new ConcurrentLinkedQueue<>());
            var errors = new AtomicInteger();
            long measureFrom = System.nanoTime() + 1_000_000_000L, end = measureFrom + seconds * 1_000_000_000L;
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int u = 0; u < users; u++) {
                    int seed = u + 1000 * m;
                    pool.submit(() -> {
                        var random = new Random(seed);
                        while (System.nanoTime() < end) {
                            int k = random.nextInt(NAMES.length);
                            long t0 = System.nanoTime();
                            try {
                                int status = send(HttpRequest.newBuilder(URI.create(app + "/api/m05/shop/"
                                        + PATHS[k].formatted(random.nextInt(100000)))).build()).statusCode();
                                if (t0 >= measureFrom) { if (status == 200) times.get(k).add(System.nanoTime() - t0); else errors.incrementAndGet(); }
                            } catch (Exception e) { errors.incrementAndGet(); }
                            Thread.sleep(random.nextInt(200)); // reading the page: 100 ms on average
                        }
                        return null;
                    });
                }
            }
            long gc = number(get(app + "/api/m05/memory"), "gcMs") - gc0;
            long live = number(get(app + "/api/m05/memory?gc=true"), "heapUsedMb");
            int total = times.stream().mapToInt(Queue::size).sum();
            System.out.printf("%-6d %-6d %-6d | %-15s %-15s %-15s %-15s | %-7d %-8d %d%n", m, users, total / seconds,
                    pair(times.get(0)), pair(times.get(1)), pair(times.get(2)), pair(times.get(3)), live, gc, errors.get());
        }
    }
    static HttpResponse<String> send(HttpRequest r) throws Exception { return HTTP.send(r, BodyHandlers.ofString()); }
    static String get(String url) throws Exception { return send(HttpRequest.newBuilder(URI.create(url)).build()).body(); }
    static long number(String json, String key) {
        var m = java.util.regex.Pattern.compile("\"" + key + "\":(\\d+)").matcher(json);
        return m.find() ? Long.parseLong(m.group(1)) : -1;
    }
    static String pair(Queue<Long> q) {
        long[] l = q.stream().mapToLong(Long::longValue).sorted().toArray();
        return l.length == 0 ? "-" : "%.0f / %.0f".formatted(l[l.length / 2] / 1e6, l[(int) (l.length * 0.99)] / 1e6);
    }
}
