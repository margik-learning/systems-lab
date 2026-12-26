import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * A long and narrow road between two programs on one machine.
 *
 *   java Link.java <listen port> <target port> <round trip in ms> [megabits per second, 0 = no limit]
 *
 * It adds distance (every piece arrives late), width (all connections share the megabits, each way),
 * and one extra round trip for each new connection, which is what a real TCP handshake costs.
 * It does not lose data and does not copy TCP slow start, so a real network is a little worse than this.
 */
public class Link {
    record Piece(byte[] data, long due) {}

    public static void main(String[] a) throws Exception {
        int listen = Integer.parseInt(a[0]), target = Integer.parseInt(a[1]);
        long rtt = (long) (Double.parseDouble(a[2]) * 1e6);
        double mbps = a.length > 3 ? Double.parseDouble(a[3]) : 0;
        var there = new AtomicLong(); var back = new AtomicLong();
        try (var server = new ServerSocket(listen, 1000)) {
            System.out.println("port " + listen + " -> " + target + ", round trip " + a[2] + " ms, " + (mbps == 0 ? "no width limit" : mbps + " Mbps"));
            while (true) {
                Socket near = server.accept(), far;
                try { far = new Socket("localhost", target); } catch (Exception e) { near.close(); continue; }
                near.setTcpNoDelay(true); far.setTcpNoDelay(true);
                carry(near, far, rtt / 2, System.nanoTime() + rtt, mbps, there);
                carry(far, near, rtt / 2, 0, mbps, back);
            }
        }
    }

    static void carry(Socket from, Socket to, long oneWay, long notBefore, double mbps, AtomicLong roadFree) {
        var onTheRoad = new LinkedBlockingQueue<Piece>();
        Thread.ofVirtual().start(() -> {
            try { InputStream in = from.getInputStream(); byte[] b = new byte[16384]; int n;
                while ((n = in.read(b)) > 0) {
                    long start = Math.max(System.nanoTime(), notBefore);
                    long took = mbps == 0 ? 0 : (long) (n * 8 / mbps * 1000);
                    long left = mbps == 0 ? start : roadFree.accumulateAndGet(took, (free, t) -> Math.max(free, start) + t);
                    onTheRoad.add(new Piece(Arrays.copyOf(b, n), left + oneWay));
                }
            } catch (Exception e) { /* closed */ }
            onTheRoad.add(new Piece(new byte[0], 0));
        });
        Thread.ofVirtual().start(() -> {
            try { OutputStream out = to.getOutputStream();
                for (Piece p; (p = onTheRoad.take()).data().length > 0; ) {
                    for (long wait; (wait = p.due() - System.nanoTime()) > 0; ) LockSupport.parkNanos(wait);
                    out.write(p.data());
                }
            } catch (Exception e) { /* closed */ }
            try { from.close(); to.close(); } catch (Exception e) { /* closed */ }
        });
    }
}
