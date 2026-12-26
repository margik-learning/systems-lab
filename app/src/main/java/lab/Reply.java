package lab;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Turns an answer into JSON with a stopwatch, and attaches the request's bill as a header. */
@Component
public class Reply {
    private final ObjectMapper json;

    Reply(ObjectMapper json) { this.json = json; }

    public ResponseEntity<byte[]> json(Object body) {
        Trace t = Trace.current();
        long t0 = System.nanoTime();
        byte[] bytes = json.writeValueAsBytes(body);
        t.jsonNanos += System.nanoTime() - t0;
        t.bytesOut = bytes.length;
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .header("Server-Timing", t.header()).body(bytes);
    }
}
