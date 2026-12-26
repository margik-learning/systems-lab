import java.net.URI;
import java.net.http.*;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.*;
import java.util.regex.*;

/**
 * Sends one request with a trace id of its own, then prints the trace as text. Needs the "observe" profile
 * and the app started with OBSERVE=true.
 *
 *   java Spans.java <url>
 *
 * Each line shows when a step started, how long it took, and a bar. Repeated steps are folded into one line.
 */
public class Spans {
    record Span(String id, String parent, String service, String name, long start, long end) {}
    static List<Span> all = new ArrayList<>();
    static long t0, total;

    public static void main(String[] a) throws Exception {
        var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        String id = String.format("%016x%016x", new Random().nextLong() | 1, new Random().nextLong() | 1);
        http.send(HttpRequest.newBuilder(URI.create(a[0]))
                .header("traceparent", "00-" + id + "-" + id.substring(0, 16) + "-01").build(), BodyHandlers.discarding());
        String body = "";
        for (int i = 0, same = 0, before = 0; i < 40 && same < 5; i++) {     // spans arrive a few seconds later
            Thread.sleep(1000);
            var r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:3200/api/traces/" + id))
                    .header("Accept", "application/json").build(), BodyHandlers.ofString());
            if (r.statusCode() == 200) { body = r.body(); same = body.length() == before ? same + 1 : 0; before = body.length(); }
        }
        for (String batch : body.split("\\{\"resource\":")) {
            String service = find(batch, "\"service\\.name\",\"value\":\\{\"stringValue\":\"([^\"]+)");
            for (String s : batch.split("(?=\\{\"traceId\")")) if (s.startsWith("{\"traceId\""))
                all.add(new Span(find(s, "\"spanId\":\"([^\"]+)"), find(s, "\"parentSpanId\":\"([^\"]+)"), service,
                        find(s, "\"name\":\"([^\"]+)"), Long.parseLong(find(s, "\"startTimeUnixNano\":\"(\\d+)")),
                        Long.parseLong(find(s, "\"endTimeUnixNano\":\"(\\d+)"))));
        }
        if (all.isEmpty()) { System.out.println("no trace arrived"); return; }
        all.sort(Comparator.comparingLong(Span::start));
        var ids = new HashSet<String>(); all.forEach(s -> ids.add(s.id()));
        Span root = all.stream().filter(s -> !ids.contains(s.parent())).findFirst().orElse(all.getFirst());
        t0 = root.start(); total = root.end() - root.start();
        System.out.println(all.size() + " spans");
        print(root, 0);
    }

    static void print(Span s, int depth) {
        line(s.service() + ": " + s.name(), depth, s.start(), s.end(), 1);
        var kids = all.stream().filter(k -> k.parent().equals(s.id())).toList();
        for (int i = 0; i < kids.size(); ) {
            int j = i; while (j < kids.size() && kids.get(j).name().equals(kids.get(i).name())) j++;
            if (j - i > 3) { line(kids.get(i).name() + "  x " + (j - i), depth + 1, kids.get(i).start(), kids.get(j - 1).end(), j - i); i = j; }
            else print(kids.get(i++), depth + 1);
        }
    }

    static void line(String what, int depth, long from, long to, int n) {
        int w = 40, x = (int) Math.min(w - 1, Math.max(0, (from - t0) * w / total)), len = (int) Math.max(1, Math.min(w - x, (to - from) * w / total));
        System.out.printf("%-46s start %7.1f  took %7.1f ms  |%-40s|%n", "  ".repeat(depth) + what, (from - t0) / 1e6, (to - from) / 1e6,
                " ".repeat(x) + "=".repeat(len));
    }

    static String find(String s, String re) { Matcher m = Pattern.compile(re).matcher(s); return m.find() ? m.group(1) : ""; }
}
