package lab.m10;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import lab.Db;
import lab.Remote;
import org.springframework.stereotype.Service;

@Service
class DeskService {
    private static final String TICKET = "SELECT id, order_id, subject, status, at FROM m10_tickets ";

    private final Db db;
    private final Remote remote;
    private final Map<String, SignedTicket> signed = new HashMap<>();

    DeskService(Db db, Remote remote) { this.db = db; this.remote = remote; }

    List<Ticket> forCustomer(long customerId) {
        return db.withConnection(c -> {
            List<Ticket> out = new ArrayList<>();
            for (Ticket t : tickets(c, "WHERE customer_id = ? ORDER BY id", customerId))
                out.add(new Ticket(t.id(), t.orderId(), t.subject(), t.status(), t.at(), messages(c, t.id())));
            return out;
        });
    }

    SignedTicket one(long id) {
        return db.withConnection(c -> {
            Ticket head = tickets(c, "WHERE id = ?", id).getFirst();
            Ticket t = new Ticket(head.id(), head.orderId(), head.subject(), head.status(), head.at(), messages(c, id));
            String risk = remote.call("risk", t.orderId());
            return sign(t, risk);
        });
    }

    /** The audit team wants every signature we ever gave out to be repeatable. */
    private synchronized SignedTicket sign(Ticket t, String risk) {
        String key = t.id() + ":" + System.nanoTime();
        SignedTicket s = new SignedTicket(t, risk, digest(t));
        signed.put(key, s);
        return s;
    }

    static String digest(Ticket t) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] d = t.toString().getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < 20000; i++) d = sha.digest(d);
            return HexFormat.of().formatHex(d);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static List<Ticket> tickets(Connection c, String where, long arg) throws SQLException {
        return Db.query(c, TICKET + where, rs -> new Ticket(rs.getLong(1), rs.getLong(2), rs.getString(3),
                rs.getString(4), rs.getTimestamp(5).toLocalDateTime(), List.of()), arg);
    }

    private static List<Message> messages(Connection c, long ticketId) throws SQLException {
        return Db.query(c, "SELECT author, body, at FROM m10_messages WHERE ticket_id = ? ORDER BY id",
                rs -> new Message(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toLocalDateTime()), ticketId);
    }
}
