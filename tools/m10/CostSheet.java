import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.regex.Pattern;

/**
 * Writes the cost sheet of one request: sends it many times and divides the totals.
 *
 *   java CostSheet.java <base url> <path> [requests] [warm-up requests]
 *
 * {n} in the path becomes a different number from 1 to 100000 each time. Requests go one after another.
 * Needs the lab database container (lab-db) for the database CPU line.
 */
public class CostSheet {
    static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    public static void main(String[] a) throws Exception {
        String base = a[0], path = a[1];
        int n = a.length > 2 ? Integer.parseInt(a[2]) : 2000, warm = a.length > 3 ? Integer.parseInt(a[3]) : n;
        for (int i = 0; i < warm; i++) get(base + path.replace("{n}", "" + (1 + i * 7919L % 100000)));
        String before = get(base + "/api/m10/usage").body(); long db0 = dbCpu();
        double wall = 0, pool = 0, dbMs = 0; long queries = 0, bytes = 0;
        for (int i = 0; i < n; i++) {
            long t = System.nanoTime();
            var r = get(base + path.replace("{n}", "" + (1 + i * 7919L % 100000)));
            wall += (System.nanoTime() - t) / 1e6; bytes += r.body().length();
            String h = r.headers().firstValue("Server-Timing").orElse("");
            queries += (long) num(h, "desc=\"(\\d+) queries"); pool += num(h, "pool;dur=([\\d.]+)"); dbMs += num(h, "db;dur=([\\d.]+)");
        }
        String after = get(base + "/api/m10/usage").body(); long db1 = dbCpu();
        System.out.printf("%s, average of %d requests, one at a time%n", path, n);
        System.out.printf("  time seen by the client   %10.2f ms%n", wall / n);
        System.out.printf("  app CPU                   %10.2f ms%n", diff(before, after, "cpuMs") / n);
        System.out.printf("  database CPU              %10.2f ms%n", (double) (db1 - db0) / n);
        System.out.printf("  queries                   %10.1f%n", (double) queries / n);
        System.out.printf("  time in the database      %10.2f ms%n", dbMs / n);
        System.out.printf("  memory allocated          %10.0f KB%n", diff(before, after, "allocatedKb") / n);
        System.out.printf("  bytes sent                %10.1f KB%n", bytes / 1024.0 / n);
    }

    static java.net.http.HttpResponse<String> get(String u) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(u)).build(), BodyHandlers.ofString());
    }
    static double num(String s, String regex) { var m = Pattern.compile(regex).matcher(s); return m.find() ? Double.parseDouble(m.group(1)) : 0; }
    static double diff(String a, String b, String key) { return num(b, "\"" + key + "\":(\\d+)") - num(a, "\"" + key + "\":(\\d+)"); }
    static long dbCpu() throws Exception {
        var p = new ProcessBuilder("docker", "exec", "lab-db", "sh", "-c",
            "awk '/usage_usec/ {print int($2/1000)}' /sys/fs/cgroup/cpu.stat 2>/dev/null || awk '{print int($1/1000000)}' /sys/fs/cgroup/cpuacct/cpuacct.usage").start();
        String s = new String(p.getInputStream().readAllBytes()).trim(); p.waitFor();
        return s.isEmpty() ? 0 : Long.parseLong(s);
    }
}
