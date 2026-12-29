package cz.data.gov.ofn.cacheserver.main;

import jakarta.servlet.http.HttpServletResponse;
import org.apache.jena.fuseki.main.FusekiServer;
import org.apache.jena.fuseki.server.Operation;
import org.apache.jena.fuseki.system.FusekiLogging;
import org.apache.jena.query.ARQ;
import org.apache.jena.query.DatasetFactory;
import org.eclipse.jetty.server.handler.SizeLimitHandler;

import java.nio.file.Path;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class AppEntry {
    private static final int MAX_REQUEST_BYTES = 64 * 1024;
    private static final int MAX_CONCURRENT_REQUESTS = 4;
    private static final int MAX_REQUESTS_PER_SECOND = 20;
    private static final long QUERY_TIMEOUT_MS = 10_000;

    public static void main(String[] args) throws Exception {
        FusekiLogging.setLogging();
        var dataset = DatasetFactory.create();
        VocabularyLoader.load(Path.of("vocabularies"), dataset);
        dataset.setDefaultModel(dataset.getUnionModel());

        ARQ.globalServiceAllowed = false;
        dataset.getContext().set(ARQ.httpServiceAllowed, false);
        dataset.getContext().set(ARQ.queryTimeout, Long.toString(QUERY_TIMEOUT_MS));

        var requests = new Semaphore(MAX_CONCURRENT_REQUESTS);
        var rate = new RequestRate();
        var server = FusekiServer.create()
                .port(3330)
                .loopback(!Boolean.parseBoolean(System.getenv("OFN_LISTEN_ALL_INTERFACES")))
                .addDataset("/sparql", dataset.asDatasetGraph())
                .addOperation("/sparql", Operation.Query)
                .addFilter("/*", (request, response, chain) -> {
                    var http = (HttpServletResponse) response;
                    if (!rate.allow() || !requests.tryAcquire()) {
                        http.setHeader("Retry-After", "1");
                        http.sendError(429, "Too many requests");
                        return;
                    }
                    try {
                        chain.doFilter(request, response);
                    } finally {
                        requests.release();
                    }
                })
                .build();

        // Bound streamed bodies as well as requests that declare a length.
        var jetty = server.getJettyServer();
        var sizeLimit = new SizeLimitHandler(MAX_REQUEST_BYTES, -1);
        var handler = jetty.getHandler();
        jetty.setHandler(sizeLimit);
        sizeLimit.setHandler(handler);
        server.start();
    }

    private static final class RequestRate {
        private long windowStart = System.nanoTime();
        private int requestCount;

        synchronized boolean allow() {
            long now = System.nanoTime();
            if (now - windowStart >= TimeUnit.SECONDS.toNanos(1)) {
                windowStart = now;
                requestCount = 0;
            }
            if (requestCount >= MAX_REQUESTS_PER_SECOND) {
                return false;
            }
            requestCount++;
            return true;
        }
    }
}
