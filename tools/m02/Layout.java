import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;

/**
 * The same sum over the same numbers, stored and visited in different ways.
 *   java -Xms4g -Xmx4g tools/m02/Layout.java
 */
public class Layout {
    static final com.sun.management.ThreadMXBean T = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    static long sink;

    public static void main(String[] a) {
        int n = 5_000_000;
        System.out.printf("%d numbers, same total every time%n%n%-34s %12s %14s%n", n, "stored as", "bytes each", "ns per number");
        long m0 = T.getCurrentThreadAllocatedBytes();
        int[] array = new int[n];
        for (int i = 0; i < n; i++) array[i] = i;
        long m1 = T.getCurrentThreadAllocatedBytes();
        List<Integer> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(i);
        long m2 = T.getCurrentThreadAllocatedBytes();
        List<Integer> linked = new LinkedList<>();
        for (int i = 0; i < n; i++) linked.add(i);
        long m3 = T.getCurrentThreadAllocatedBytes();
        List<Integer> mixed = new ArrayList<>(list);
        Collections.shuffle(mixed, new Random(1)); // same objects, but neighbours in the list are far apart in memory

        row("int[]", (m1 - m0) / (double) n, time(n, () -> { long s = 0; for (int x : array) s += x; sink += s; }));
        row("ArrayList<Integer>", (m2 - m1) / (double) n, time(n, () -> { long s = 0; for (int x : list) s += x; sink += s; }));
        row("LinkedList<Integer>", (m3 - m2) / (double) n, time(n, () -> { long s = 0; for (int x : linked) s += x; sink += s; }));
        row("ArrayList, objects scattered", (m2 - m1) / (double) n, time(n, () -> { long s = 0; for (int x : mixed) s += x; sink += s; }));

        System.out.printf("%nOne int[], visited in order or in random order%n%-12s %12s %14s %14s%n", "numbers", "size", "in order ns", "random ns");
        for (int size : new int[] {1_000, 10_000, 100_000, 1_000_000, 10_000_000, 50_000_000}) {
            int[] data = new int[size], inOrder = new int[size], random = new int[size];
            for (int i = 0; i < size; i++) { data[i] = i; inOrder[i] = i; random[i] = i; }
            Random r = new Random(1);
            for (int i = size - 1; i > 0; i--) { int j = r.nextInt(i + 1), t = random[i]; random[i] = random[j]; random[j] = t; }
            int repeat = Math.max(1, 20_000_000 / size);
            double x = time(size * (long) repeat, () -> visit(data, inOrder, repeat));
            double y = time(size * (long) repeat, () -> visit(data, random, repeat));
            System.out.printf("%-12d %9d KB %14.2f %14.2f%n", size, size * 4L / 1024, x, y);
        }
        if (sink == 42) System.out.println(sink); // keeps the JIT from removing the loops
    }

    static void visit(int[] data, int[] order, int repeat) {
        long s = 0;
        for (int k = 0; k < repeat; k++) for (int i : order) s += data[i];
        sink += s;
    }

    /** Best of 7 after 5 warm-up rounds, in ns per number. */
    static double time(long n, Runnable work) {
        for (int i = 0; i < 5; i++) work.run();
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 7; i++) { long t = System.nanoTime(); work.run(); best = Math.min(best, System.nanoTime() - t); }
        return best / (double) n;
    }

    static void row(String name, double bytes, double ns) { System.out.printf("%-34s %12.0f %14.2f%n", name, bytes, ns); }
}
