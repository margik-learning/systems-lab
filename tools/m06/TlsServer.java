import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.FileInputStream;
import java.lang.management.ManagementFactory;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.concurrent.Executors;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/** A tiny HTTPS server with a certificate it makes for itself. For the lab only:  java TlsServer.java 8443 */
public class TlsServer {
    public static void main(String[] a) throws Exception {
        Path file = Files.createTempDirectory("tls").resolve("keys.p12");
        char[] pass = "lablab".toCharArray();
        new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(), "-genkeypair", "-alias", "lab",
                "-keyalg", "EC", "-dname", "CN=localhost", "-storetype", "PKCS12", "-keystore", file.toString(),
                "-storepass", "lablab").inheritIO().start().waitFor();
        var keys = KeyStore.getInstance("PKCS12");
        try (var in = new FileInputStream(file.toFile())) { keys.load(in, pass); }
        var kmf = KeyManagerFactory.getInstance("SunX509"); kmf.init(keys, pass);
        var tls = SSLContext.getInstance("TLS"); tls.init(kmf.getKeyManagers(), null, null);
        var server = HttpsServer.create(new InetSocketAddress(Integer.parseInt(a[0])), 1000);
        server.setHttpsConfigurator(new HttpsConfigurator(tls));
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", x -> {
            var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            byte[] body = ("cpuMs=" + os.getProcessCpuTime() / 1_000_000 + "\n").getBytes();
            x.sendResponseHeaders(200, body.length); x.getResponseBody().write(body); x.close();
        });
        server.start();
        System.out.println("https://localhost:" + a[0]);
    }
}
