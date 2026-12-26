package lab;

import java.lang.management.ManagementFactory;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class Api {
    private final Orders orders;
    private final Reply reply;

    Api(Orders orders, Reply reply) { this.orders = orders; this.reply = reply; }

    @GetMapping("/api/orders/{id}")
    ResponseEntity<byte[]> order(@PathVariable long id) { return reply(orders.one(id)); }

    /** risk=holding keeps the database connection during the remote call; risk=released does not. */
    @GetMapping("/api/orders/{id}/checked")
    ResponseEntity<byte[]> checked(@PathVariable long id, @RequestParam(defaultValue = "holding") String risk) {
        return reply(risk.equals("released") ? orders.oneWithRiskReleased(id) : orders.oneWithRiskHolding(id));
    }

    @GetMapping("/api/customers/{id}/orders")
    ResponseEntity<byte[]> history(@PathVariable long id, @RequestParam(defaultValue = "nplus1") String mode) {
        return reply(mode.equals("join") ? orders.forCustomerJoin(id) : orders.forCustomerNPlusOne(id));
    }

    @GetMapping("/api/reports/top-products")
    ResponseEntity<byte[]> topProducts() { return reply(orders.topProducts()); }

    /** Works the CPU until this thread has used `ms` of CPU time. */
    @GetMapping("/api/lab/cpu")
    ResponseEntity<byte[]> cpu(@RequestParam(defaultValue = "10") int ms) {
        if (ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() < 0)
            throw new IllegalStateException("Java 21 has no CPU clock for virtual threads, so this page can't count the work");
        long end = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() + ms * 1_000_000L;
        long x = 1;
        while (ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() < end)
            for (int i = 0; i < 1000; i++) x = x * 31 + i;
        return reply(Map.of("did", "cpu", "ms", ms, "x", x));
    }

    /** Waits `ms` without using the CPU, like a call to another machine. */
    @GetMapping("/api/lab/wait")
    ResponseEntity<byte[]> waiting(@RequestParam(defaultValue = "10") int ms) throws InterruptedException {
        Thread.sleep(ms);
        return reply(Map.of("did", "wait", "ms", ms));
    }

    /** CPU time used by the whole app process since it started. */
    @GetMapping("/api/lab/usage")
    Map<String, Object> usage() {
        var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        return Map.of("processCpuMs", os.getProcessCpuTime() / 1_000_000,
                "threads", ManagementFactory.getThreadMXBean().getThreadCount());
    }

    private ResponseEntity<byte[]> reply(Object body) { return reply.json(body); }
}
