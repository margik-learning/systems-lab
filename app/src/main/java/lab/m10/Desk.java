package lab.m10;

import java.time.LocalDateTime;
import java.util.List;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** The support desk service of Project 4. You have just been given it. Nobody who wrote it is still here. */
@RestController
class Desk {
    private final DeskService desk;
    private final Reply reply;

    Desk(DeskService desk, Reply reply) { this.desk = desk; this.reply = reply; }

    /** Everything one customer has asked us. */
    @GetMapping("/api/m10/desk/customers/{id}/tickets")
    ResponseEntity<byte[]> tickets(@PathVariable long id) { return reply.json(desk.forCustomer(id)); }

    /** One ticket, with its messages, a risk check on its order and a signature for the audit team. */
    @GetMapping("/api/m10/desk/tickets/{id}")
    ResponseEntity<byte[]> ticket(@PathVariable long id) { return reply.json(desk.one(id)); }
}

record Message(String author, String body, LocalDateTime at) {}
record Ticket(long id, long orderId, String subject, String status, LocalDateTime at, List<Message> messages) {}
record SignedTicket(Ticket ticket, String risk, String signature) {}
