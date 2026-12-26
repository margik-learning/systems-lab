import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;

/** The same 200,000 tiny jobs, done by the caller, or handed to another thread one by one or in groups. */
public class Handoff {
    static final int JOBS = 200_000;
    static volatile long sink;

    static long job(long x) { for (int i = 0; i < 200; i++) x = x * 31 + i; return x; }

    static long switches() throws Exception {
        long n = 0;
        try (var tasks = Files.newDirectoryStream(Path.of("/proc/self/task"))) {
            for (Path t : tasks) try { for (String l : Files.readAllLines(t.resolve("status")))
                if (l.contains("ctxt_switches")) n += Long.parseLong(l.replaceAll("\\D", "")); } catch (java.io.IOException gone) { }
        }
        return n;
    }

    public static void main(String[] a) throws Exception {
        for (int i = 0; i < 20; i++) for (int j = 0; j < JOBS / 10; j++) sink += job(j); // warm up
        var worker = Executors.newSingleThreadExecutor();
        worker.submit(() -> {}).get();
        System.out.printf("%-34s %8s %12s %10s%n", "how", "ms", "switches", "us per job");
        for (int round = 0; round < 2; round++) {
            boolean show = round == 1;
            long s0 = switches(), t0 = System.nanoTime();
            for (int i = 0; i < JOBS; i++) sink += job(i);
            print(show, "no hand-off", t0, s0);
            for (int group : new int[] {1, 10, 100, 1000}) {
                s0 = switches(); t0 = System.nanoTime();
                for (int i = 0; i < JOBS; i += group) {
                    int from = i;
                    sink += worker.submit(() -> { long x = 0; for (int j = from; j < from + group; j++) x += job(j); return x; }).get();
                }
                print(show, "hand over " + group + " at a time, wait", t0, s0);
            }
        }
        worker.shutdown();
    }
    static void print(boolean show, String how, long t0, long s0) throws Exception {
        double ms = (System.nanoTime() - t0) / 1e6;
        if (show) System.out.printf("%-34s %8.0f %12d %10.2f%n", how, ms, switches() - s0, ms * 1000 / JOBS);
    }
}
