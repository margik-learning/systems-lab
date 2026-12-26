import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * How many threads finish the same pile of work soonest?
 *
 *   java -Xmx2g tools/m03/PoolSize.java <jobs> <rounds of work per job> <wait ms per round> <KB each job keeps using> <threads...>
 *
 * Every job repeats: work on its own memory, then (if asked) wait like a call to another machine.
 */
public class PoolSize {
    static volatile long sink;

    public static void main(String[] a) throws Exception {
        int jobs = Integer.parseInt(a[0]), rounds = Integer.parseInt(a[1]);
        double wait = Double.parseDouble(a[2]);
        int longs = Integer.parseInt(a[3]) * 128;
        run(jobs, rounds, 0, longs, 4); run(jobs, rounds, 0, longs, 4);          // warm up the JIT
        System.out.println("threads  finished in  jobs/s   avg time per job  CPU used  switches");
        for (int i = 4; i < a.length; i++) {
            int threads = Integer.parseInt(a[i]);
            double[][] r = new double[3][];
            for (int k = 0; k < 3; k++) r[k] = run(jobs, rounds, wait, longs, threads);
            Arrays.sort(r, Comparator.comparingDouble(x -> x[0]));
            double[] m = r[1];                                                    // the middle one of three runs
            System.out.printf("%-8d %-12s %-8.0f %-17s %-9s %.0f%n", threads, f(m[0]), jobs / m[0] * 1000, f(m[1]), f(m[2]), m[3]);
        }
    }
    static String f(double ms) { return String.format("%.0f ms", ms); }

    static double[] run(int jobs, int rounds, double wait, int longs, int threads) throws Exception {
        var bean = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch up = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) pool.submit(() -> { up.countDown(); up.await(); return null; });
        up.await();
        long[][] memory = new long[jobs][longs];
        long cpu0 = bean.getProcessCpuTime(), sw0 = switches(), t0 = System.nanoTime();
        List<Future<Long>> done = new ArrayList<>();
        for (int j = 0; j < jobs; j++) {
            long[] m = memory[j];
            done.add(pool.submit(() -> {
                long s = System.nanoTime(), x = 1;
                for (int r = 0; r < rounds; r++) {
                    for (int p = 0; p < 40; p++) for (int i = 0; i < m.length; i += 8) { x = x * 31 + m[i]; m[i] = x; }
                    if (wait > 0) Thread.sleep((long) wait);
                }
                sink = x;
                return System.nanoTime() - s;
            }));
        }
        double sum = 0;
        for (var d : done) sum += d.get();
        long t1 = System.nanoTime();
        double[] out = { (t1 - t0) / 1e6, sum / jobs / 1e6, (bean.getProcessCpuTime() - cpu0) / 1e6, switches() - sw0 };
        pool.shutdown(); pool.awaitTermination(5, TimeUnit.SECONDS);
        return out;
    }

    /** Times the operating system took a thread off a core, for every live thread of this process (Linux only). */
    static long switches() {
        long n = 0;
        try (var tasks = Files.newDirectoryStream(Path.of("/proc/self/task"))) {
            for (Path t : tasks) for (String l : Files.readAllLines(t.resolve("status")))
                if (l.contains("ctxt_switches")) n += Long.parseLong(l.replaceAll("\\D+", ""));
        } catch (Exception e) { /* not Linux, or the thread ended */ }
        return n;
    }
}
