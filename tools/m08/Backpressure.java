import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * A reader can read about 2,000 rows per second. A writer can store about 500. What happens in between?
 *   java tools/m08/Backpressure.java open|bounded
 */
public class Backpressure {
    static volatile long read, written, waitedNanos;

    public static void main(String[] a) throws InterruptedException {
        BlockingQueue<Long> line = a[0].equals("bounded") ? new ArrayBlockingQueue<>(100) : new LinkedBlockingQueue<>();
        Thread.ofPlatform().daemon().start(() -> reader(line));
        Thread.ofPlatform().daemon().start(() -> writer(line));
        System.out.printf("%5s %8s %8s %8s %14s%n", "time", "read", "written", "in line", "wait in line");
        for (int t = 2; t <= 10; t += 2) {
            Thread.sleep(2000);
            System.out.printf("%4ds %8d %8d %8d %11.0f ms%n", t, read, written, line.size(), waitedNanos / 1e6);
        }
    }

    static void reader(BlockingQueue<Long> line) {
        try {
            while (true) {
                for (int i = 0; i < 10; i++) { line.put(System.nanoTime()); read++; }  // put waits when the line is full
                Thread.sleep(5);
            }
        } catch (InterruptedException e) { /* the program ends */ }
    }

    static void writer(BlockingQueue<Long> line) {
        try {
            while (true) {
                for (int i = 0; i < 10; i++) { waitedNanos = System.nanoTime() - line.take(); written++; }
                Thread.sleep(20);
            }
        } catch (InterruptedException e) { /* the program ends */ }
    }
}
