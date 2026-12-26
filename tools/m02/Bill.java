import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Arrays;

/**
 * What one request costs, averaged over many requests sent one after another.
 *   java tools/m02/Bill.java <url> [requests] [warm-up requests] [method]
 * Asks the app for its totals before and after (/api/m02/usage) and divides. Add -Ddb=true for the database's CPU.
 */
public class Bill {
    static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    public static void main(String[] a) throws Exception {
        String url = a[0];
        int n = a.length > 1 ? Integer.parseInt(a[1]) : 200, warm = a.length > 2 ? Integer.parseInt(a[2]) : 200;
        String method = a.length > 3 ? a[3] : "GET";
        String base = url.substring(0, url.indexOf('/', 8));
        for (int i = 0; i < warm; i++) send(method, url);
        String before = get(base);
        long db0 = db(), bytes = 0;
        long[] ns = new long[n];
        for (int i = 0; i < n; i++) { long t = System.nanoTime(); bytes += send(method, url); ns[i] = System.nanoTime() - t; }
        long db1 = db();
        String after = get(base);
        Arrays.sort(ns);
        System.out.printf("p50 %.2f ms | app CPU %.2f ms%s | allocated %.0f KB | answer %.1f KB | GCs %.0f in %d requests%n",
                ns[n / 2] / 1e6, (f(after, "cpuMs") - f(before, "cpuMs")) / n,
                Boolean.getBoolean("db") ? String.format(" | database CPU %.2f ms", (db1 - db0) / (double) n) : "",
                (f(after, "allocatedKb") - f(before, "allocatedKb")) / n, bytes / 1024.0 / n,
                f(after, "gcCount") - f(before, "gcCount"), n);
    }

    static long send(String method, String url) throws Exception {
        var r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).method(method, HttpRequest.BodyPublishers.noBody()).build(), BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) throw new IllegalStateException("status " + r.statusCode());
        return r.body().length;
    }

    static String get(String base) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(base + "/api/m02/usage")).build(), BodyHandlers.ofString()).body();
    }

    static double f(String json, String key) {
        var m = java.util.regex.Pattern.compile("\"" + key + "\":(\\d+)").matcher(json);
        m.find();
        return Double.parseDouble(m.group(1));
    }

    static long db() throws Exception {
        if (!Boolean.getBoolean("db")) return 0;
        return Long.parseLong(new String(new ProcessBuilder("sh", "tools/dbcpu.sh").start().getInputStream().readAllBytes()).trim());
    }
}
