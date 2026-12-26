package lab.m02;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.FileAppender;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lab.Orders;
import lab.Reply;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/** Module 2, part 2: threads that wait for a lock, for a log file, or for nothing. */
@RestController
class Threads {
    private final Object lock = new Object();
    private long nextInvoice = 1;
    private final Orders orders;
    private final Reply reply;
    private final ObjectMapper json;
    private final Map<String, Logger> loggers = new ConcurrentHashMap<>();

    Threads(Orders orders, Reply reply, ObjectMapper json) { this.orders = orders; this.reply = reply; this.json = json; }

    /** Gives an invoice a number and renders it. lock=wide holds the lock for both, narrow only for the number. */
    @GetMapping("/api/m02/invoice")
    ResponseEntity<byte[]> invoice(@RequestParam(defaultValue = "wide") String lock,
                                   @RequestParam(defaultValue = "2") int ms) {
        long number, check;
        if (lock.equals("wide")) {
            synchronized (this.lock) {
                number = nextInvoice++;
                check = render(ms);
            }
        } else {
            synchronized (this.lock) { number = nextInvoice++; }
            check = render(ms);
        }
        return reply.json(Map.of("invoice", number, "check", check));
    }

    /** Stands for rendering a document: uses `ms` of CPU time on this thread. */
    private static long render(int ms) {
        var threads = ManagementFactory.getThreadMXBean();
        long end = threads.getCurrentThreadCpuTime() + ms * 1_000_000L, x = 1;
        while (threads.getCurrentThreadCpuTime() < end) for (int i = 0; i < 1000; i++) x = x * 31 + i;
        return x;
    }

    /** Sleeps inside a synchronized block that nobody else uses. On Java 21 this holds a virtual thread's carrier. */
    @GetMapping("/api/m02/pinned")
    ResponseEntity<byte[]> pinned(@RequestParam(defaultValue = "100") int ms) throws InterruptedException {
        Object mine = new Object();
        synchronized (mine) { Thread.sleep(ms); }
        return reply.json(Map.of("did", "pinned wait", "ms", ms));
    }

    /**
     * An order page that also logs the whole order as JSON, `lines` times.
     * how=none, eager (builds the text, then the level throws it away), guarded, sync, async, drop.
     * slowMs adds a delay to each write, to stand for a log disk or collector that cannot keep up (a simulation).
     */
    @GetMapping("/api/m02/logged/{id}")
    ResponseEntity<byte[]> logged(@PathVariable long id, @RequestParam(defaultValue = "none") String how,
                                  @RequestParam(defaultValue = "1") int lines, @RequestParam(defaultValue = "0") int slowMs) {
        Orders.Order o = orders.one(id);
        switch (how) {
            case "none" -> { }
            case "eager" -> { // DEBUG is off, but the text is built before the logger can say so
                Logger log = logger("sync", 0);
                for (int i = 0; i < lines; i++) log.debug("order page " + json.writeValueAsString(o));
            }
            case "guarded" -> {
                Logger log = logger("sync", 0);
                for (int i = 0; i < lines; i++)
                    if (log.isDebugEnabled()) log.debug("order page " + json.writeValueAsString(o));
            }
            default -> {
                Logger log = logger(how, slowMs);
                for (int i = 0; i < lines; i++) log.info("order page {}", json.writeValueAsString(o));
            }
        }
        return reply.json(o);
    }

    /** Made on first use. The file is m02-<name>.log in the temp folder. */
    private Logger logger(String how, int slowMs) {
        return loggers.computeIfAbsent(how + slowMs, name -> {
            LoggerContext ctx = (LoggerContext) LoggerFactory.getILoggerFactory();
            var layout = new PatternLayoutEncoder();
            layout.setContext(ctx);
            layout.setPattern("%d %-5level %thread %msg%n");
            layout.start();
            var file = new FileAppender<ILoggingEvent>() {
                @Override protected void subAppend(ILoggingEvent e) {
                    if (slowMs > 0) synchronized (this) {
                        try { Thread.sleep(slowMs); } catch (InterruptedException x) { Thread.currentThread().interrupt(); }
                    }
                    super.subAppend(e);
                }
            };
            file.setContext(ctx);
            file.setFile(Path.of(System.getProperty("java.io.tmpdir"), "m02-" + name + ".log").toString());
            file.setAppend(false);
            file.setEncoder(layout);
            file.start();
            Logger log = ctx.getLogger("m02." + name);
            log.setAdditive(false);
            if (how.equals("sync")) log.addAppender(file);
            else {
                var async = new AsyncAppender();
                async.setContext(ctx);
                async.setQueueSize(256);
                async.setDiscardingThreshold(0);
                async.setNeverBlock(how.equals("drop"));
                async.addAppender(file);
                async.start();
                log.addAppender(async);
            }
            return log;
        });
    }

    /** A fixed amount of CPU work. It does not ask for the thread's CPU time, which Java does not report for virtual threads. */
    @GetMapping("/api/m02/work")
    ResponseEntity<byte[]> work(@RequestParam(defaultValue = "5") int millions) {
        long x = 1;
        for (long i = 0; i < millions * 1_000_000L; i++) x = x * 31 + i;
        return reply.json(Map.of("did", "work", "x", x));
    }

    /**
     * The order history of a customer, with one DEBUG line that contains all of it. DEBUG is off.
     * how=none, eager (the text is built first) or guarded (the logger is asked first).
     */
    @GetMapping("/api/m02/logged-history/{customer}")
    ResponseEntity<byte[]> loggedHistory(@PathVariable long customer, @RequestParam(defaultValue = "none") String how) {
        var all = orders.forCustomerJoin(customer);
        Logger log = logger("sync", 0);
        if (how.equals("eager")) log.debug("history " + json.writeValueAsString(all));
        if (how.equals("guarded") && log.isDebugEnabled()) log.debug("history " + json.writeValueAsString(all));
        return reply.json(all);
    }
}
