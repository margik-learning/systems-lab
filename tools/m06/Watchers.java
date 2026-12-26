import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Many open pages waiting for news, and one change every few seconds.
 *
 *   java Watchers.java <poll|wait|stream> <pages> <seconds> <a change every n seconds> [poll every n ms]
 */
public class Watchers {
    static final String BASE = "http://localhost:8080/api/m06/news";
    static final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    static final Pattern NEWS = Pattern.compile("\"version\":(\\d+),\"atMillis\":(\\d+)");
    static final AtomicInteger requests = new AtomicInteger(), empty = new AtomicInteger(), errors = new AtomicInteger();
    static final ConcurrentLinkedQueue<Long> delays = new ConcurrentLinkedQueue<>();
    static volatile boolean stop;

    public static void main(String[] a) throws Exception {
        String mode = a[0]; int pages = Integer.parseInt(a[1]), seconds = Integer.parseInt(a[2]), change = Integer.parseInt(a[3]);
        int every = a.length > 4 ? Integer.parseInt(a[4]) : 1000;
        int version = (int) read(post())[0];
        for (int p = 0; p < pages; p++) { int me = p; Thread.ofVirtual().start(() -> page(mode, version, every, me * (long) every / pages)); }
        Thread.sleep(2000);
        requests.set(0); empty.set(0); delays.clear();
        long cpu = cpu();
        for (int t = 0; t < seconds; t += change) { post(); Thread.sleep(change * 1000L); }
        long used = cpu() - cpu; stop = true;
        long[] d = delays.stream().mapToLong(Long::longValue).sorted().toArray();
        System.out.printf("%-6s pages=%d requests=%d with nothing new=%d news seen=%d delay p50=%dms p99=%dms server cpu=%dms errors=%d%n",
                mode, pages, requests.get(), empty.get(), d.length, d[d.length / 2], d[(int) (d.length * .99)], used, errors.get());
        System.exit(0);
    }

    static void page(String mode, int seen, int every, long offset) {
        try {
            Thread.sleep(offset);
            if (mode.equals("stream")) {
                requests.incrementAndGet();
                try (var lines = client.send(HttpRequest.newBuilder(URI.create(BASE + "/stream")).build(), BodyHandlers.ofLines()).body()) {
                    lines.filter(l -> l.startsWith("data:")).forEach(l -> delays.add(System.currentTimeMillis() - read(l)[1]));
                }
                return;
            }
            while (!stop) {
                var r = client.send(HttpRequest.newBuilder(URI.create(BASE + (mode.equals("poll") ? "/now" : "/wait") + "?seen=" + seen)).build(), BodyHandlers.ofString());
                requests.incrementAndGet();
                if (r.statusCode() == 200) { long[] n = read(r.body()); seen = (int) n[0]; delays.add(System.currentTimeMillis() - n[1]); }
                else empty.incrementAndGet();
                if (mode.equals("poll")) Thread.sleep(every);
            }
        } catch (Exception e) { if (!stop) errors.incrementAndGet(); }
    }
    static String post() throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(BASE)).POST(HttpRequest.BodyPublishers.noBody()).build(), BodyHandlers.ofString()).body();
    }
    static long[] read(String s) { var m = NEWS.matcher(s); m.find(); return new long[] {Long.parseLong(m.group(1)), Long.parseLong(m.group(2))}; }
    static long cpu() throws Exception {
        String s = client.send(HttpRequest.newBuilder(URI.create("http://localhost:8080/api/lab/usage")).build(), BodyHandlers.ofString()).body();
        var m = Pattern.compile("\"processCpuMs\":(\\d+)").matcher(s); m.find(); return Long.parseLong(m.group(1));
    }
}
