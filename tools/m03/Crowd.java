import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.*;

/**
 * The load tool for module 3. Two ways to make load:
 *
 *   java tools/m03/Crowd.java users=100 think=1000 'http://localhost:8080/api/orders/{n}'
 *       100 people. Each waits for the answer, thinks for 1,000 ms on average, then asks again.
 *   java tools/m03/Crowd.java users=10 pace=20 '...'
 *       10 people who each try to send 20 requests per second, but never before their last answer is back.
 *   java tools/m03/Crowd.java rate=80 '...'
 *       80 requests per second arrive at random moments, whether or not earlier ones are finished.
 *       Add arrivals=even to space them out exactly.
 *
 * Other settings: seconds=10 warmup=3. Several urls make a mix: put @weight after each, such as 'http://...@99'.
 * {n} becomes a number from 1 to 100000. Times are in ms. In rate and pace mode the clock starts when the
 * request was due, not when it was sent.
 */
public class Crowd {
    record Target(String url, double weight) {}
    record Hit(int target, long fromDue, long fromSend, boolean ok, String timing) {}

    static HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    static Queue<Hit> hits = new ConcurrentLinkedQueue<>();
    static AtomicInteger next = new AtomicInteger(), inFlight = new AtomicInteger();
    static List<Target> targets = new ArrayList<>();
    static long from, to;

    public static void main(String[] args) throws Exception {
        Map<String, String> set = new HashMap<>();
        for (String a : args) {
            if (!a.startsWith("http")) { String[] kv = a.split("=", 2); set.put(kv[0], kv[1]); continue; }
            Matcher m = Pattern.compile("(.*)@([0-9.]+)$").matcher(a);
            targets.add(m.matches() ? new Target(m.group(1), Double.parseDouble(m.group(2))) : new Target(a, 1));
        }
        double seconds = num(set, "seconds", 10), warmup = num(set, "warmup", 3), rate = num(set, "rate", 0);
        double think = num(set, "think", 0), pace = num(set, "pace", 0);
        int users = (int) num(set, "users", 1);
        boolean even = "even".equals(set.get("arrivals"));
        String base = targets.getFirst().url().replaceAll("(https?://[^/]+).*", "$1");

        long start = System.nanoTime();
        from = start + (long) (warmup * 1e9);
        to = from + (long) (seconds * 1e9);
        long[] seen = new long[2];
        double[] cpu = new double[1];
        Thread watcher = Thread.ofPlatform().start(() -> {
            LockSupport.parkNanos(from - System.nanoTime());
            double[] before = appCpu(base);
            while (System.nanoTime() < to) { seen[0] += inFlight.get(); seen[1]++; LockSupport.parkNanos(2_000_000); }
            double[] after = appCpu(base);
            cpu[0] = (after[0] - before[0]) / Math.max(1, after[1] - before[1]);
        });
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            if (rate > 0) {
                double due = start;
                while (due < to) {
                    double gap = even ? 1 : -Math.log(1 - ThreadLocalRandom.current().nextDouble());
                    due += gap * 1e9 / rate;
                    long at = (long) due;
                    for (long left; (left = at - System.nanoTime()) > 0; ) LockSupport.parkNanos(left);
                    pool.submit(() -> send(at));
                }
            } else for (int u = 0; u < users; u++) pool.submit(() -> {
                var random = ThreadLocalRandom.current();
                if (think > 0) sleep(random.nextDouble() * think);
                double due = System.nanoTime() + (pace > 0 ? random.nextDouble() * 1e9 / pace : 0);
                while (System.nanoTime() < to) {
                    if (pace > 0) { sleep((due - System.nanoTime()) / 1e6); send((long) due); due += 1e9 / pace; }
                    else { send(System.nanoTime()); if (think > 0) sleep(think * (0.5 + random.nextDouble())); }
                }
            });
        }
        watcher.join();
        String how = rate > 0 ? String.format("rate=%.0f/s %s", rate, even ? "even" : "random")
                : "users=" + users + (think > 0 ? " think=" + (int) think : "") + (pace > 0 ? " pace=" + (int) pace + "/s each" : "");
        double inside = (double) seen[0] / Math.max(1, seen[1]);
        List<Hit> all = List.copyOf(hits);
        report(how, all, seconds, String.format(" inflight=%.1f appcpu=%.2f cores", inside, cpu[0]), pace > 0);
        if (targets.size() > 1) for (int i = 0; i < targets.size(); i++) {
            int t = i;
            report("  " + targets.get(i).url().replaceAll("https?://[^/]+", ""), all.stream().filter(h -> h.target() == t).toList(), seconds, "", false);
        }
    }

    static void send(long due) {
        int n = next.incrementAndGet(), t = 0;
        double total = targets.stream().mapToDouble(Target::weight).sum(), dice = ThreadLocalRandom.current().nextDouble() * total;
        while (t < targets.size() - 1 && (dice -= targets.get(t).weight()) >= 0) t++;
        String url = targets.get(t).url().replace("{n}", "" + (1 + (int) ((n * 7919L) % 100000)));
        inFlight.incrementAndGet();
        long sent = System.nanoTime();
        boolean ok = false; String timing = "";
        try {
            HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).build(), BodyHandlers.ofByteArray());
            ok = r.statusCode() == 200; timing = r.headers().firstValue("Server-Timing").orElse("");
        } catch (Exception e) { /* counted as an error */ }
        inFlight.decrementAndGet();
        long now = System.nanoTime();
        // In rate and pace mode a request belongs to the moment it was due, so slow ones are never left out.
        boolean closed = due > sent - 1000 && due <= sent;
        if (due >= from && due < to || closed && now > from && now <= to) hits.add(new Hit(t, now - due, now - sent, ok, timing));
    }

    static void report(String how, List<Hit> all, double seconds, String extra, boolean both) {
        List<Hit> good = all.stream().filter(Hit::ok).toList();
        if (good.isEmpty()) { System.out.println(how + ": no successful requests, errors=" + all.size()); return; }
        long[] l = good.stream().mapToLong(Hit::fromDue).sorted().toArray();
        System.out.printf("%-24s rps=%-6.0f avg=%-7.1f p50=%-7.1f p95=%-7.1f p99=%-7.1f max=%-7.1f errors=%d%s%n", how, good.size() / seconds,
                Arrays.stream(l).average().orElse(0) / 1e6, at(l, .5), at(l, .95), at(l, .99), at(l, 1), all.size() - good.size(), extra);
        if (both) {
            long[] s = good.stream().mapToLong(Hit::fromSend).sorted().toArray();
            System.out.printf("%-24s            avg=%-7.1f p50=%-7.1f p95=%-7.1f p99=%-7.1f max=%-7.1f%n", "  clock starts at send",
                    Arrays.stream(s).average().orElse(0) / 1e6, at(s, .5), at(s, .95), at(s, .99), at(s, 1));
        }
        StringBuilder parts = new StringBuilder();
        for (String p : List.of("total", "pool", "db", "remote", "cpu")) {
            Pattern dur = Pattern.compile(p + ";dur=([0-9.]+)");
            double avg = good.stream().map(h -> dur.matcher(h.timing())).filter(Matcher::find).mapToDouble(m -> Double.parseDouble(m.group(1))).average().orElse(-1);
            if (avg >= 0) parts.append(String.format("%s=%.1f ", p, avg));
        }
        if (!parts.isEmpty()) System.out.println("    inside the app, average: " + parts);
    }

    static double at(long[] l, double q) { return l[(int) Math.min(l.length - 1, Math.floor(l.length * q))] / 1e6; }
    static double num(Map<String, String> m, String k, double d) { return m.containsKey(k) ? Double.parseDouble(m.get(k)) : d; }
    static void sleep(double ms) { if (ms > 0) LockSupport.parkNanos((long) (ms * 1e6)); }

    /** CPU time the app has used so far, and the moment of the reading, both in ms. */
    static double[] appCpu(String base) {
        try {
            String s = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(base + "/api/lab/usage")).build(), BodyHandlers.ofString()).body();
            Matcher m = Pattern.compile("processCpuMs\":([0-9]+)").matcher(s);
            return new double[] { m.find() ? Double.parseDouble(m.group(1)) : 0, System.nanoTime() / 1e6 };
        } catch (Exception e) { return new double[2]; }
    }
}
