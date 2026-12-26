import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Sends requests at a set rate, whether or not earlier answers have come back. Real users arrive like this.
 *
 *   java Arrive.java <rate[,rate,...]> <seconds per rate> <url or weight=url> [more ...]
 *
 * Arrivals are random around the rate. Each wait is measured from the moment the request was due.
 * {n} becomes a different number from 1 to 100000 each time; {c} becomes one from 1 to 2000.
 * Settings (environment): TIMEOUT_MS (default 10000), WARMUP seconds at the first rate (default 5).
 */
public class Arrive {
    record Target(double weight, String url) {}

    public static void main(String[] a) throws Exception {
        double[] rates = Arrays.stream(a[0].split(",")).mapToDouble(Double::parseDouble).toArray();
        double seconds = Double.parseDouble(a[1]);
        List<Target> mix = new ArrayList<>();
        for (int i = 2; i < a.length; i++) {
            var m = java.util.regex.Pattern.compile("^([0-9.]+)=(http.*)$").matcher(a[i]);
            mix.add(m.matches() ? new Target(Double.parseDouble(m.group(1)), m.group(2)) : new Target(1, a[i]));
        }
        long timeout = Long.parseLong(System.getenv().getOrDefault("TIMEOUT_MS", "10000"));
        double from = Double.parseDouble(System.getenv().getOrDefault("WARMUP", "5"));
        if (from > 0) run(mix, new double[] { rates[0] }, from, timeout);
        System.out.printf("%8s %8s %8s %8s %8s %8s %8s %9s%n", "offered", "ok/s", "failed", "p50", "p95", "p99", "Mbit/s", "in flight");
        for (Stage s : run(mix, rates, seconds, timeout)) s.print(seconds);
    }

    /** ok/s, Mbit/s and in flight describe what happened during the stage; failed and the waits describe the requests due in it. */
    static class Stage {
        double rate; long from, to;
        final ConcurrentLinkedQueue<Long> waits = new ConcurrentLinkedQueue<>();
        final AtomicInteger failed = new AtomicInteger(), done = new AtomicInteger();
        final AtomicLong bytes = new AtomicLong(), busyNanos = new AtomicLong();
        void print(double seconds) {
            long[] l = waits.stream().mapToLong(Long::longValue).sorted().toArray();
            System.out.printf("%8.0f %8.1f %8d %8.1f %8.1f %8.1f %8.1f %9.1f%n", rate, done.get() / seconds, failed.get(),
                    at(l, .50), at(l, .95), at(l, .99), bytes.get() * 8 / seconds / 1e6, busyNanos.get() / 1e9 / seconds);
        }
    }

    static List<Stage> run(List<Target> mix, double[] rates, double seconds, long timeout) {
        List<Stage> stages = new ArrayList<>();
        Random random = new Random(42);
        double all = mix.stream().mapToDouble(Target::weight).sum();
        try (var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
             var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            long at = System.nanoTime() + 50_000_000;
            for (double rate : rates) {
                Stage s = new Stage(); s.rate = rate; s.from = at; s.to = at += (long) (seconds * 1e9); stages.add(s);
            }
            long k = 0;
            for (Stage s : stages) {
                double due = s.from;
                while ((due += -Math.log(1 - random.nextDouble()) / s.rate * 1e9) < s.to) {   // random gaps, right on average
                    k++;
                    double pick = random.nextDouble() * all; int t = 0;
                    while (t < mix.size() - 1 && (pick -= mix.get(t).weight()) > 0) t++;
                    String url = mix.get(t).url().replace("{n}", "" + (1 + k * 7919L % 100000)).replace("{c}", "" + (1 + k * 7919L % 2000));
                    long d = (long) due, wait;
                    while ((wait = d - System.nanoTime()) > 0) LockSupport.parkNanos(wait);
                    pool.submit(() -> {
                        int size = -1;
                        try {
                            var res = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMillis(timeout)).build(), BodyHandlers.ofByteArray());
                            if (res.statusCode() == 200) size = res.body().length;
                        } catch (Exception e) { /* counted as failed below */ }
                        long end = System.nanoTime();
                        if (size >= 0) s.waits.add(end - d); else s.failed.incrementAndGet();
                        for (Stage x : stages) {
                            x.busyNanos.addAndGet(Math.max(0, Math.min(end, x.to) - Math.max(d, x.from)));
                            if (size >= 0 && end >= x.from && end < x.to) { x.done.incrementAndGet(); x.bytes.addAndGet(size); }
                        }
                    });
                }
            }
        }
        return stages;
    }

    static double at(long[] l, double q) { return l.length == 0 ? 0 : l[(int) Math.min(l.length - 1, Math.floor(l.length * q))] / 1e6; }
}
