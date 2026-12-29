package cz.data.gov.ofn.cacheserver.main;

import com.apicatalog.jsonld.JsonLdError;
import com.apicatalog.jsonld.JsonLdErrorCode;
import com.apicatalog.jsonld.document.Document;
import com.apicatalog.jsonld.document.JsonDocument;
import com.apicatalog.jsonld.loader.DocumentLoader;
import com.apicatalog.jsonld.loader.DocumentLoaderOptions;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class OfnContextLoader implements DocumentLoader {
    private static final String HOST = "ofn.gov.cz";
    private static final int TIMEOUT_SECONDS = 5;
    private static final int MAX_BYTES = 256 * 1024;
    private static final int MAX_DOWNLOADS = 8;
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .proxy(ProxySelector.of(null))
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(TIMEOUT_SECONDS))
            .build();

    private int downloads;

    @Override
    public Document loadDocument(URI uri, DocumentLoaderOptions options) throws JsonLdError {
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !HOST.equalsIgnoreCase(uri.getHost())
                || uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)) {
            throw failure("External JSON-LD documents must use https://" + HOST);
        }
        if (++downloads > MAX_DOWNLOADS) {
            throw failure("Too many external JSON-LD documents in this vocabulary");
        }

        try {
            for (InetAddress address : InetAddress.getAllByName(HOST)) {
                if (!isPublicAddress(address)) {
                    throw failure("The JSON-LD context host resolved to a non-public address");
                }
            }

            var request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                    .header("Accept", "application/ld+json, application/json")
                    .GET()
                    .build();
            var download = CLIENT.sendAsync(request, response -> {
                if (response.statusCode() != 200) {
                    throw new IllegalStateException("Context server returned HTTP " + response.statusCode());
                }
                return new BoundedBody();
            });
            try {
                byte[] body = download.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).body();
                var document = JsonDocument.of(new ByteArrayInputStream(body));
                document.setDocumentUrl(uri);
                return document;
            } finally {
                download.cancel(true);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure("Context download interrupted");
        } catch (TimeoutException e) {
            throw failure("Context download timed out");
        } catch (IOException | ExecutionException e) {
            throw new JsonLdError(JsonLdErrorCode.LOADING_REMOTE_CONTEXT_FAILED, e);
        }
    }

    private static boolean isPublicAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet6Address) {
            // Accept only global-unicast IPv6 addresses.
            return (bytes[0] & 0xe0) == 0x20;
        }
        int first = Byte.toUnsignedInt(bytes[0]);
        int second = Byte.toUnsignedInt(bytes[1]);
        return first != 0 && first < 224 && !(first == 100 && second >= 64 && second <= 127)
                && !(first == 198 && (second == 18 || second == 19));
    }

    private static JsonLdError failure(String message) {
        return new JsonLdError(JsonLdErrorCode.LOADING_REMOTE_CONTEXT_FAILED, message);
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> body = HttpResponse.BodySubscribers.ofByteArray();
        private int remaining = MAX_BYTES;
        private Flow.Subscription subscription;

        @Override
        public CompletionStage<byte[]> getBody() {
            return body.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            body.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > remaining) {
                    subscription.cancel();
                    body.onError(new IOException("JSON-LD context exceeds " + MAX_BYTES + " bytes"));
                    return;
                }
                remaining -= buffer.remaining();
            }
            body.onNext(buffers);
        }

        @Override
        public void onError(Throwable error) {
            body.onError(error);
        }

        @Override
        public void onComplete() {
            body.onComplete();
        }
    }
}
