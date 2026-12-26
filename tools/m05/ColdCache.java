/** Reads the same block of memory again and again, and once more after something else has used the CPU cache. */
public class ColdCache {
    static volatile long sink;
    static long read(long[] a) { long s = 0; for (int i = 0; i < a.length; i += 8) s += a[(int) ((i * 40503L) & (a.length - 1))]; return s; }
    public static void main(String[] x) {
        long[] other = new long[32 << 20]; // 256 MB: far more than the cache holds
        java.util.Arrays.fill(other, 1);
        System.out.printf("%-10s %14s %14s %12s%n", "block", "in cache us", "after others us", "extra us");
        for (int kb : new int[] {32, 256, 1024, 4096}) {
            long[] mine = new long[kb * 128];
            java.util.Arrays.fill(mine, 1);
            for (int i = 0; i < 20000 / Math.max(1, kb / 32); i++) sink += read(mine);
            double warm = 0, cold = 0; int n = 15;
            for (int r = 0; r < n; r++) {
                sink += read(mine);
                long t = System.nanoTime(); sink += read(mine); warm += System.nanoTime() - t;
                sink += read(other);
                t = System.nanoTime(); sink += read(mine); cold += System.nanoTime() - t;
            }
            System.out.printf("%-10s %14.1f %14.1f %12.1f%n", kb + " KB", warm / n / 1000, cold / n / 1000, (cold - warm) / n / 1000);
        }
    }
}
