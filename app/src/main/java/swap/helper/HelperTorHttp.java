package swap.helper;

import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.Socks4Proxy;
import org.eclipse.jetty.client.api.ContentResponse;
import org.eclipse.jetty.client.api.Request;
import org.eclipse.jetty.client.util.BytesContentProvider;
import org.eclipse.jetty.client.util.FutureResponseListener;
import org.eclipse.jetty.http.HttpMethod;
import org.eclipse.jetty.util.ssl.SslContextFactory;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * One HTTP request through Tor, with the host name resolved by Tor, never on this machine.
 *
 * <p>{@code HttpURLConnection} with a SOCKS proxy looks the host up through the system resolver
 * first and hands Tor only the IP (checked 2026-11-25 against a fake SOCKS server): a clearnet
 * Dojo's name, or an onion name, went to the user's DNS server. This uses the same Jetty client
 * as the wallet's Dojo and Whirlpool traffic, whose SOCKS4a passes the name to Tor unresolved
 * (same check). Same issue as Ashigaru Desktop AD-36/AD-38.
 */
public final class HelperTorHttp {

    private HelperTorHttp() {}

    public record Response(int status, String body) {}

    /** GET or POST {@code url}; the body is read up to {@code maxBytes}. Blocking: call off the UI thread. */
    public static Response request(int socksPort, String method, String url, String contentType, byte[] body,
                                   String accept, int timeoutMillis, int maxBytes) throws IOException {
        SslContextFactory tls = new SslContextFactory();
        // Check the server's name against its certificate, as HttpURLConnection did (Jetty 9.4.19's
        // factory leaves it off). Onion services are plain http and do not get here.
        tls.setEndpointIdentificationAlgorithm("HTTPS");
        HttpClient client = new HttpClient(tls);
        client.getProxyConfiguration().getProxies().add(new Socks4Proxy("127.0.0.1", socksPort));
        client.setConnectTimeout(timeoutMillis);
        client.setFollowRedirects(false);
        try {
            client.start();
            Request request = client.newRequest(url)
                    .method(HttpMethod.fromString(method))
                    .timeout(timeoutMillis, TimeUnit.MILLISECONDS);
            if (accept != null) {
                request.header("Accept", accept);
            }
            if (body != null) {
                request.content(new BytesContentProvider(contentType, body));
            }
            FutureResponseListener listener = new FutureResponseListener(request, maxBytes);
            request.send(listener);
            ContentResponse response = listener.get(timeoutMillis, TimeUnit.MILLISECONDS);
            return new Response(response.getStatus(), response.getContentAsString());
        } catch (TimeoutException e) {
            throw new SocketTimeoutException("timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof TimeoutException) {
                throw new SocketTimeoutException("timed out");
            }
            if (cause instanceof IllegalArgumentException && cause.getMessage() != null
                    && cause.getMessage().contains("Buffering capacity")) {
                throw new IOException("the answer is larger than expected", cause);
            }
            String message = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
            if (message.startsWith("SOCKS4 tunnel failed")) {
                // Tor answered that it could not open the connection (offline onion, unknown name).
                message = "Tor could not reach it";
            }
            throw new IOException(message, cause);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        } finally {
            try {
                client.stop();
            } catch (Exception ignored) {
            }
        }
    }
}
