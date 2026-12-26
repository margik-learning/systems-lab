import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Sends requests at a steady rate, whether or not the answers come back, and prints what happens over time.
 * Real users behave like this: new people arrive even when the site is slow.
 *
 *   java tools/m08/Storm.java <seconds> [every=2] [quiet] <stream>... [at=<second>:<url to POST>]... [watch=<label>:<url>]...
 *
 *   stream   name=<requests per second>:<patience in ms>:<url>    {n} becomes a number from 1 to 100000
 *   watch    a metric from /actuator/metrics. Write watch=+label:url to see growth per second.
 */
public class Storm {
    record Stream(String name, int rate, int patience, String url, ConcurrentLinkedQueue<long[]> done, AtomicInteger open) {}
    record Event(int at, String url) {}
    record Watch(String label, boolean growth, String url, double[] last) {}
    static final Pattern VALUE = Pattern.compile("\"value\":([-0-9.E]+)");
    static final int OK = 0, ERROR = 1, GAVE_UP = 2;

    public static void main(String[] a) throws Exception {
        int seconds = Integer.parseInt(a[0]), every = 2;
        boolean quiet = false;
        List<Stream> streams = new ArrayList<>(); List<Event> events = new ArrayList<>(); List<Watch> watches = new ArrayList<>();
        for (String s : Arrays.copyOfRange(a, 1, a.length)) {
            if (s.equals("quiet")) { quiet = true; continue; }
            String k = s.substring(0, s.indexOf('=')), v = s.substring(s.indexOf('=') + 1);
            switch (k) {
                case "every" -> every = Integer.parseInt(v);
                case "at" -> { String[] p = v.split(":", 2); events.add(new Event(Integer.parseInt(p[0]), p[1])); }
                case "watch" -> { String[] p = v.split(":", 2);
                    watches.add(new Watch(p[0].replace("+", ""), p[0].startsWith("+"), p[1], new double[] {Double.NaN})); }
                default -> { String[] p = v.split(":", 3);
                    streams.add(new Stream(k, Integer.parseInt(p[0]), Integer.parseInt(p[1]), p[2], new ConcurrentLinkedQueue<>(), new AtomicInteger())); }
            }
        }
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        HttpClient side = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        StringBuilder h = new StringBuilder(String.format("%5s", "time"));
        for (Stream s : streams) h.append(String.format(" | %-8s %6s %6s %6s %7s", s.name, "ok/s", "err/s", "quit/s", "p50 ms"));
        for (Watch w : watches) h.append(String.format(" | %s", w.label));
        if (!quiet) System.out.println(h);

        long start = System.nanoTime() + 200_000_000L;
        List<Thread> senders = new ArrayList<>();
        for (Stream s : streams) senders.add(Thread.ofPlatform().start(() -> send(http, s, start, seconds)));
        for (Event e : events) Thread.ofVirtual().start(() -> { until(start + e.at * 1_000_000_000L); post(side, e.url); });
        for (Watch w : watches) read(side, w, every);
        int[] seen = new int[streams.size()];
        for (int t = every; t <= seconds; t += every) {
            until(start + t * 1_000_000_000L);
            StringBuilder row = new StringBuilder(String.format("%4ds", t));
            for (Stream s : streams) {
                long from = start + (t - every) * 1_000_000_000L, to = start + t * 1_000_000_000L;
                long[] n = new long[3];
                long[] ok = s.done.stream().filter(d -> d[0] >= from && d[0] < to).peek(d -> n[(int) d[2]]++)
                        .filter(d -> d[2] == OK).mapToLong(d -> d[1]).sorted().toArray();
                row.append(String.format(" | %-8s %6.0f %6.0f %6.0f %7s", "", n[OK] / (double) every, n[ERROR] / (double) every,
                        n[GAVE_UP] / (double) every, ok.length == 0 ? "-" : String.format("%.0f", at(ok, .5))));
            }
            for (Watch w : watches) row.append(String.format(" | %" + w.label.length() + "s", read(side, w, every)));
            if (!quiet) System.out.println(row);
            for (Event e : events) if (!quiet && e.at >= t && e.at < t + every) System.out.println("      --- " + e.at + "s: POST " + e.url.replaceFirst("https?://[^/]+", ""));
        }
        for (Thread t : senders) t.join();
        for (Stream s : streams) {
            long wait = System.nanoTime() + (s.patience + 1000) * 1_000_000L;
            while (s.open.get() > 0 && System.nanoTime() < wait) Thread.sleep(20);
            long[] ok = s.done.stream().filter(d -> d[2] == OK).mapToLong(d -> d[1]).sorted().toArray();
            long err = s.done.stream().filter(d -> d[2] == ERROR).count(), quit = s.done.stream().filter(d -> d[2] == GAVE_UP).count();
            System.out.printf("%-9s sent=%-6d ok=%-6d errors=%-6d gave_up=%-6d served=%.1f%%  p50=%.0f ms  p99=%.0f ms%n", s.name,
                    s.rate * seconds, ok.length, err, quit, 100.0 * ok.length / (s.rate * seconds), ok.length == 0 ? 0 : at(ok, .5), ok.length == 0 ? 0 : at(ok, .99));
        }
        System.exit(0);
    }

    static void send(HttpClient http, Stream s, long start, int seconds) {
        Random random = new Random(8);
        for (int i = 0; i < s.rate * seconds; i++) {
            long planned = start + i * 1_000_000_000L / s.rate;
            until(planned);
            String url = s.url.replace("{n}", "" + (1 + random.nextInt(100_000)));
            s.open.incrementAndGet();
            Thread.ofVirtual().start(() -> {
                int result;
                try {
                    int status = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMillis(s.patience)).build(),
                            BodyHandlers.ofByteArray()).statusCode();
                    result = status == 200 ? OK : ERROR;
                } catch (HttpTimeoutException e) { result = GAVE_UP; } catch (Exception e) { result = ERROR; }
                long now = System.nanoTime();
                s.done.add(new long[] {now, now - planned, result});   // timed from when it should have been sent
                s.open.decrementAndGet();
            });
        }
    }

    static void post(HttpClient http, String url) {
        try { http.send(HttpRequest.newBuilder(URI.create(url)).POST(BodyPublishers.noBody()).build(), BodyHandlers.discarding()); }
        catch (Exception e) { System.out.println("event failed: " + e); }
    }

    static String read(HttpClient http, Watch w, int every) {
        try {
            var body = http.send(HttpRequest.newBuilder(URI.create(w.url)).timeout(Duration.ofMillis(900)).build(), BodyHandlers.ofString()).body();
            var m = VALUE.matcher(body);
            if (!m.find()) return "?";
            double v = Double.parseDouble(m.group(1)), before = w.last[0];
            w.last[0] = v;
            return String.format("%.0f", w.growth ? (v - before) / every : v);
        } catch (Exception e) { return "?"; }
    }

    static double at(long[] l, double q) { return l[(int) Math.min(l.length - 1, Math.floor(l.length * q))] / 1e6; }
    static void until(long nanos) {
        long left;
        while ((left = nanos - System.nanoTime()) > 0) {
            try { Thread.sleep(left / 1_000_000, (int) (left % 1_000_000)); } catch (InterruptedException e) { return; }
        }
    }
}
