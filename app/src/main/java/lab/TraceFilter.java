package lab;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Starts the clock when a server thread picks the request up, and stops it when the work is done. */
@Component
class TraceFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger("trace");
    private final boolean logRequests;

    TraceFilter(@Value("${lab.log-requests}") boolean logRequests) { this.logRequests = logRequests; }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        Trace trace = Trace.start();
        try {
            chain.doFilter(req, res);
        } finally {
            if (logRequests) log.info(trace.logLine(req.getMethod() + " " + req.getRequestURI()));
            Trace.end();
        }
    }
}
