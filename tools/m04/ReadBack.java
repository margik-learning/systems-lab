import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.Arrays;

/**
 * Writes a number to the first database, then reads it back from the copy at once, 2,000 times.
 *
 *   java -cp <path of the postgresql driver jar> tools/m04/ReadBack.java
 */
public class ReadBack {
    public static void main(String[] a) throws Exception {
        try (var main = DriverManager.getConnection("jdbc:postgresql://localhost:5433/lab", "lab", "lab");
             var copy = DriverManager.getConnection("jdbc:postgresql://localhost:5434/lab", "lab", "lab");
             PreparedStatement write = main.prepareStatement("UPDATE m04_stock SET quantity = ? WHERE product_id = 1");
             PreparedStatement read = copy.prepareStatement("SELECT quantity FROM m04_stock WHERE product_id = 1")) {
            int rounds = 2000, old = 0;
            double[] caughtUp = new double[rounds], wrote = new double[rounds];
            for (int i = 0; i < rounds; i++) {
                write.setInt(1, 1000 + i);
                long s = System.nanoTime();
                write.executeUpdate();
                long t0 = System.nanoTime();
                wrote[i] = (t0 - s) / 1e6;
                boolean first = true;
                while (true) {
                    try (var rs = read.executeQuery()) { rs.next(); if (rs.getInt(1) == 1000 + i) break; }
                    if (first) { old++; first = false; }
                }
                caughtUp[i] = (System.nanoTime() - t0) / 1e6;
            }
            Arrays.sort(caughtUp); Arrays.sort(wrote);
            System.out.printf("write p50=%.2f ms p99=%.2f ms | first read was old %d of %d times | copy caught up after p50=%.2f ms p99=%.2f ms max=%.1f ms%n",
                    wrote[rounds / 2], wrote[(int) (rounds * .99)], old, rounds,
                    caughtUp[rounds / 2], caughtUp[(int) (rounds * .99)], caughtUp[rounds - 1]);
        }
    }
}
