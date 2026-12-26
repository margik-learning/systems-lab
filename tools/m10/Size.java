/**
 * From requests to machines, on one page.
 *
 *   java Size.java <requests per second> <CPU ms> <queries> <response ms> <KB> [CPU use to aim for, percent] [connection held ms]
 */
public class Size {
    public static void main(String[] a) {
        double rps = d(a, 0, 0), cpu = d(a, 1, 0), q = d(a, 2, 0), ms = d(a, 3, 0), kb = d(a, 4, 0), aim = d(a, 5, 70) / 100, held = d(a, 6, -1);
        System.out.printf("CPU work           %,10.1f cores busy%n", rps * cpu / 1000);
        System.out.printf("cores to buy       %,10.0f at %.0f%% use%n", Math.ceil(rps * cpu / 1000 / aim - 1e-9), aim * 100);
        System.out.printf("database           %,10.0f queries per second%n", rps * q);
        System.out.printf("in flight          %,10.0f requests at once%n", rps * ms / 1000);
        if (held >= 0) System.out.printf("connections busy   %,10.1f on average%n", rps * held / 1000);
        System.out.printf("network            %,10.0f Mbit/s (1 KB = 1,000 bytes)%n", rps * kb * 8 / 1000);
    }
    static double d(String[] a, int i, double other) { return a.length > i ? Double.parseDouble(a[i]) : other; }
}
