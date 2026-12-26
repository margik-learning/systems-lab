import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.regex.Pattern;

/** Prints the state of the queue at a fixed interval:  java Backlog.java <seconds> [every] */
public class Backlog {
    public static void main(String[] a) throws Exception {
        int seconds = Integer.parseInt(a[0]), every = a.length > 1 ? Integer.parseInt(a[1]) : 5;
        var client = HttpClient.newHttpClient();
        var req = HttpRequest.newBuilder(URI.create("http://localhost:8080/api/m06/queue")).build();
        System.out.println("second  waiting  oldest(s)  finished/s");
        long start = System.currentTimeMillis(); double before = -1;
        for (int t = 0; t <= seconds; t += every) {
            Thread.sleep(Math.max(0, start + t * 1000L - System.currentTimeMillis()));
            String s = client.send(req, BodyHandlers.ofString()).body();
            double done = num(s, "done");
            System.out.printf("%6d %8.0f %10.1f %11s%n", t, num(s, "waiting"), num(s, "oldestSeconds"),
                    before < 0 ? "-" : String.format("%.0f", (done - before) / every));
            before = done;
        }
    }
    static double num(String s, String key) {
        var m = Pattern.compile("\"" + key + "\":([0-9.]+)").matcher(s); m.find(); return Double.parseDouble(m.group(1));
    }
}
