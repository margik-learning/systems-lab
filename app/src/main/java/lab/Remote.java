package lab;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Calls the other services (risk, stock, payment, price) over real HTTP, and times the wait. */
@Component
public class Remote {
    private final RestClient.Builder builder;
    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2)).build();
    private final RestClient noTimeout;

    Remote(RestClient.Builder builder, @Value("${lab.services-url}") String baseUrl) {
        this.builder = builder;
        this.baseUrl = baseUrl;
        this.noTimeout = client(null);
    }

    /** One call without a timeout: it waits as long as the other side takes. */
    public String call(String service, long id) { return call(noTimeout, service, id); }

    public String call(RestClient client, String service, long id) {
        long t0 = System.nanoTime();
        try {
            return client.get().uri("/svc/{s}?id={id}", service, id).retrieve().body(String.class);
        } finally {
            Trace.current().remoteNanos += System.nanoTime() - t0;
        }
    }

    /** A client that gives up after `timeout`. Keep it and reuse it; do not build one per request. */
    public RestClient client(Duration timeout) {
        var factory = new JdkClientHttpRequestFactory(http);
        if (timeout != null) factory.setReadTimeout(timeout);
        return builder.clone().baseUrl(baseUrl).requestFactory(factory).build();
    }
}
