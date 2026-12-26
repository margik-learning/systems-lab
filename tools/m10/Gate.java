import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * A performance check for the pipeline. Compares each page with its budget and fails the build when one is over.
 *
 *   java Gate.java <base url> <budget file>
 *
 * Budget lines:  <path>  <most queries>  <most KB sent>  <most KB of memory allocated>
 * It checks counts, not times: counts are the same on a busy build machine and on a quiet one.
 */
public class Gate {
    static final HttpClient HTTP = HttpClient.newHttpClient();
    public static void main(String[] a) throws Exception {
        boolean ok = true;
        for (String line : Files.readAllLines(Path.of(a[1]))) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.trim().split("\\s+");
            for (int i = 0; i < 300; i++) get(a[0] + f[0]);                    // warm up
            double before = num(get(a[0] + "/api/m10/usage").body(), "\"allocatedKb\":(\\d+)");
            double queries = 0, kb = 0; int n = 100;
            for (int i = 0; i < n; i++) {
                var r = get(a[0] + f[0]);
                if (r.statusCode() != 200) throw new IllegalStateException(f[0] + " answered " + r.statusCode());
                queries = Math.max(queries, num(r.headers().firstValue("Server-Timing").orElse(""), "desc=\"(\\d+) queries"));
                kb = Math.max(kb, r.body().length() / 1024.0);
            }
            double alloc = (num(get(a[0] + "/api/m10/usage").body(), "\"allocatedKb\":(\\d+)") - before) / n;
            ok &= check(f[0], "queries", queries, f[1]) & check(f[0], "KB sent", kb, f[2]) & check(f[0], "KB allocated", alloc, f[3]);
        }
        System.out.println(ok ? "PASS" : "FAIL: a page is over its budget");
        System.exit(ok ? 0 : 1);
    }
    static boolean check(String page, String what, double got, String most) {
        boolean ok = got <= Double.parseDouble(most);
        System.out.printf("%-5s %-42s %-13s %8.1f  budget %s%n", ok ? "ok" : "OVER", page, what, got, most);
        return ok;
    }
    static java.net.http.HttpResponse<String> get(String u) throws Exception { return HTTP.send(HttpRequest.newBuilder(URI.create(u)).build(), BodyHandlers.ofString()); }
    static double num(String s, String regex) { var m = Pattern.compile(regex).matcher(s); return m.find() ? Double.parseDouble(m.group(1)) : 0; }
}
