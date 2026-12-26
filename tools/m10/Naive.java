import java.math.BigDecimal;
import java.util.Random;

/** Three ways a hand-written benchmark misleads. Run:  java tools/m10/Naive.java warmup | unused | order-ab | order-ba */
public class Naive {
    static final BigDecimal[] PRICES = new BigDecimal[1000];
    static final long[] CENTS = new long[1000];
    static { Random r = new Random(1); for (int i = 0; i < 1000; i++) { CENTS[i] = 500 + r.nextInt(9500); PRICES[i] = BigDecimal.valueOf(CENTS[i], 2); } }

    static BigDecimal decimals() { BigDecimal t = BigDecimal.ZERO; for (BigDecimal p : PRICES) t = t.add(p); return t; }
    static long cents() { long t = 0; for (long c : CENTS) t += c; return t; }

    interface Sum { Object run(); }
    static double nanos(Sum s, int times) { Object last = null; long t = System.nanoTime(); for (int i = 0; i < times; i++) last = s.run();
        double ns = (System.nanoTime() - t) / (double) times; if (last == null) System.out.println(); return ns; }

    public static void main(String[] a) {
        switch (a[0]) {
            case "warmup" -> { int done = 0; for (int n : new int[] {10, 90, 900, 9_000, 90_000, 900_000}) {
                double ns = nanos(Naive::decimals, n); System.out.printf("calls %,9d to %,9d: %,9.0f ns each%n", done + 1, done + n, ns); done += n; } }
            case "unused" -> { for (int round = 1; round <= 3; round++) { long t = System.nanoTime(); for (int i = 0; i < 1_000_000; i++) cents();
                double ns = (System.nanoTime() - t) / 1e6; long keep = 0; t = System.nanoTime(); for (int i = 0; i < 1_000_000; i++) { CENTS[i % 1000]++; keep += cents(); }
                System.out.printf("result thrown away %8.2f ns    result used %8.2f ns   (%d)%n", ns, (System.nanoTime() - t) / 1e6, keep % 10); } }
            case "order-ab" -> { System.out.printf("first  decimals %,8.0f ns%n", nanos(Naive::decimals, 3000)); System.out.printf("second same code %,7.0f ns%n", nanos(Naive::copy, 3000)); }
            default -> { System.out.printf("first  same code %,7.0f ns%n", nanos(Naive::copy, 3000)); System.out.printf("second decimals %,8.0f ns%n", nanos(Naive::decimals, 3000)); }
        }
    }
    /** Exactly the same work as decimals(), under another name. */
    static BigDecimal copy() { BigDecimal t = BigDecimal.ZERO; for (BigDecimal p : PRICES) t = t.add(p); return t; }
}
