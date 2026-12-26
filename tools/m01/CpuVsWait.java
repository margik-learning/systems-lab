import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.concurrent.CountDownLatch;

/** The same 50 ms job, done two ways, by more and more threads at once. */
public class CpuVsWait {
    static final ThreadMXBean BEAN = ManagementFactory.getThreadMXBean();

    static void work() {              // uses the CPU for 50 ms
        long end = BEAN.getCurrentThreadCpuTime() + 50_000_000L, x = 1;
        while (BEAN.getCurrentThreadCpuTime() < end) for (int i = 0; i < 1000; i++) x = x * 31 + i;
        if (x == 42) System.out.println();
    }
    static void waiting() {           // waits for 50 ms, like a call to another machine
        try { Thread.sleep(50); } catch (InterruptedException e) { }
    }

    public static void main(String[] a) throws Exception {
        run(1, CpuVsWait::work, false); run(1, CpuVsWait::waiting, false);   // warm up
        System.out.println("cores: " + Runtime.getRuntime().availableProcessors());
        System.out.println("threads   50 ms of work: total / CPU used   50 ms of waiting: total / CPU used");
        for (int n : new int[]{1, 4, 8, 16, 32, 64}) {
            long[] w = run(n, CpuVsWait::work, true), s = run(n, CpuVsWait::waiting, true);
            System.out.printf("%7d %17d ms / %d ms %23d ms / %d ms%n", n, w[0], w[1], s[0], s[1]);
        }
    }

    static long[] run(int n, Runnable job, boolean count) throws Exception {
        var done = new CountDownLatch(n);
        var cpu = new java.util.concurrent.atomic.AtomicLong();
        long t0 = System.nanoTime();
        for (int i = 0; i < n; i++) new Thread(() -> {
            job.run(); cpu.addAndGet(BEAN.getCurrentThreadCpuTime()); done.countDown();
        }).start();
        done.await();
        return new long[]{(System.nanoTime() - t0) / 1_000_000, cpu.get() / 1_000_000};
    }
}
