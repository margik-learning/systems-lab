import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Random;

/** How long one small step takes in each part of the machine. */
public class CostLadder {
    static long sink;

    public static void main(String[] a) throws Exception {
        for (int round = 0; round < 3; round++) all(round == 2);   // the first two rounds warm up the JVM
        if (sink == 42) System.out.println();
    }

    static void all(boolean print) throws Exception {
        int n = 1 << 25;                                  // 33 million ints = 128 MB, far bigger than L2
        int[] next = new int[n];
        for (int i = 0; i < n; i++) next[i] = i;
        long t = System.nanoTime(); int x = 1;
        for (int i = 0; i < 100_000_000; i++) x = x * 31 + i;
        sink += x; show(print, "one multiply and one add", t, 100_000_000);

        t = System.nanoTime(); long s = 0;
        for (int v : next) s += v;
        sink += s; show(print, "read the next number in memory, in order", t, n);

        Random r = new Random(1);                         // one big random cycle: each read decides the next
        for (int i = n - 1; i > 0; i--) { int j = r.nextInt(i); int k = next[i]; next[i] = next[j]; next[j] = k; }
        t = System.nanoTime(); int p = 0;
        for (int i = 0; i < 5_000_000; i++) p = next[p];
        sink += p; show(print, "read a number somewhere random in memory", t, 5_000_000);

        var file = Files.createTempFile("ladder", ".bin");
        try (var ch = FileChannel.open(file, StandardOpenOption.WRITE, StandardOpenOption.READ)) {
            ByteBuffer b = ByteBuffer.allocateDirect(4096);
            ch.write(b); 
            t = System.nanoTime();
            for (int i = 0; i < 20_000; i++) { b.clear(); sink += ch.read(b, 0); }
            show(print, "read 4 KB of a file the OS already holds in memory", t, 20_000);
            t = System.nanoTime();
            for (int i = 0; i < 200; i++) { b.clear(); ch.write(b, 0); ch.force(true); }
            show(print, "write 4 KB and wait until it is safely on disk", t, 200);
        }
        Files.delete(file);

        try (var server = new ServerSocket(0)) {
            Thread.ofPlatform().daemon().start(() -> {
                try (Socket c = server.accept()) { c.setTcpNoDelay(true); int v; while ((v = c.getInputStream().read()) >= 0) c.getOutputStream().write(v); } catch (Exception e) { }
            });
            try (Socket c = new Socket("localhost", server.getLocalPort())) {
                c.setTcpNoDelay(true); InputStream in = c.getInputStream();
                t = System.nanoTime();
                for (int i = 0; i < 10_000; i++) { c.getOutputStream().write(1); sink += in.read(); }
                show(print, "ask another program on this machine and get an answer", t, 10_000);
            }
        }
    }

    static void show(boolean print, String what, long t0, long times) {
        double ns = (System.nanoTime() - t0) / (double) times;
        if (print) System.out.printf("%-55s %12s%n", what, ns < 1000 ? String.format("%.1f ns", ns) : String.format("%.1f us", ns / 1000));
    }
}
