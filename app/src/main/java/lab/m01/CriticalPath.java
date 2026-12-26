package lab.m01;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import lab.Remote;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Three calls to other services, one after another or all at once. */
@RestController
class CriticalPath {
    private final Remote remote;
    private final Reply reply;
    private final ExecutorService helpers = Executors.newVirtualThreadPerTaskExecutor();

    CriticalPath(Remote remote, Reply reply) { this.remote = remote; this.reply = reply; }

    @GetMapping("/api/m01/checkout-info")
    ResponseEntity<byte[]> info(@RequestParam(defaultValue = "sequential") String mode) {
        var services = List.of("stock", "risk", "payment");
        if (mode.equals("parallel")) {
            var started = services.stream()
                    .map(s -> CompletableFuture.supplyAsync(() -> remote.call(s, 1), helpers)).toList();
            started.forEach(CompletableFuture::join);
        } else {
            services.forEach(s -> remote.call(s, 1));
        }
        return reply.json(services.stream().collect(Collectors.toMap(s -> s, s -> "ok")));
    }
}
