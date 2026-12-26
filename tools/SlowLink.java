import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Puts distance between two programs on one machine. Listens on one port, passes everything to another,
 * and makes each piece of data arrive late.
 *
 *   java SlowLink.java <listen port> <target port> <round trip in ms>
 *
 * A simulation: it adds delay only. It does not limit bandwidth or lose data.
 */
public class SlowLink {
    record Piece(byte[] data, long due) {}

    public static void main(String[] a) throws Exception {
        int listen = Integer.parseInt(a[0]), target = Integer.parseInt(a[1]);
        long oneWay = (long) (Double.parseDouble(a[2]) * 1e6 / 2);
        try (var server = new ServerSocket(listen)) {
            System.out.println("port " + listen + " -> " + target + ", round trip +" + a[2] + " ms");
            while (true) {
                Socket near = server.accept(), far = new Socket("localhost", target);
                near.setTcpNoDelay(true); far.setTcpNoDelay(true);
                carry(near, far, oneWay); carry(far, near, oneWay);
            }
        }
    }

    static void carry(Socket from, Socket to, long delay) {
        var onTheWire = new LinkedBlockingQueue<Piece>();
        Thread.ofPlatform().daemon().start(() -> {
            try { InputStream in = from.getInputStream(); byte[] b = new byte[65536]; int n;
                while ((n = in.read(b)) > 0) onTheWire.add(new Piece(java.util.Arrays.copyOf(b, n), System.nanoTime() + delay));
            } catch (Exception e) { /* closed */ }
            onTheWire.add(new Piece(new byte[0], 0));
        });
        Thread.ofPlatform().daemon().start(() -> {
            try { OutputStream out = to.getOutputStream();
                for (Piece p; (p = onTheWire.take()).data().length > 0; ) {
                    long wait; while ((wait = p.due() - System.nanoTime()) > 0) java.util.concurrent.locks.LockSupport.parkNanos(wait);
                    out.write(p.data());
                }
            } catch (Exception e) { /* closed */ }
            try { from.close(); to.close(); } catch (Exception e) { /* closed */ }
        });
    }
}
