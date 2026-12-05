package swap.helper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * A fake Tor: a SOCKS4a/SOCKS5 proxy on localhost that records what it was asked to connect to, then plays
 * the server itself. Shows that the host name reaches the proxy unresolved, i.e. was not looked up
 * on this machine. The first test uses localhost, a name this machine resolves without the network
 * (hosts file): a client that looks names up first sends 127.0.0.1 there, as HttpURLConnection did.
 */
public class HelperTorHttpTest {

    private ServerSocket proxy;
    private final CompletableFuture<String> requestedHost = new CompletableFuture<>();
    private final CompletableFuture<String> requestLine = new CompletableFuture<>();

    @Before
    public void startFakeTor() throws IOException {
        proxy = new ServerSocket(0);
        Thread thread = new Thread(() -> {
            try (Socket socket = proxy.accept()) {
                InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream();
                int version = in.read();
                if (version == 5) {
                    // SOCKS5 (what HttpURLConnection speaks): methods, then the connect request.
                    in.readNBytes(in.read());
                    out.write(new byte[] {5, 0});
                    out.flush();
                    in.readNBytes(3); // version, command, reserved
                    int type = in.read();
                    if (type == 3) {
                        requestedHost.complete(new String(in.readNBytes(in.read()), StandardCharsets.US_ASCII));
                    } else {
                        byte[] ip = in.readNBytes(type == 1 ? 4 : 16);
                        requestedHost.complete("resolved locally to " + java.net.InetAddress.getByAddress(ip).getHostAddress());
                    }
                    in.readNBytes(2); // port
                    out.write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
                    out.flush();
                } else {
                    // SOCKS4 / 4a (what the Jetty client speaks).
                    int command = in.read();
                    in.readNBytes(2); // port
                    byte[] ip = in.readNBytes(4);
                    readUntilZero(in); // user id
                    boolean socks4a = ip[0] == 0 && ip[1] == 0 && ip[2] == 0 && ip[3] != 0;
                    requestedHost.complete(version == 4 && command == 1 && socks4a
                            ? readUntilZero(in)
                            : "resolved locally to " + (ip[0] & 0xff) + "." + (ip[1] & 0xff) + "." + (ip[2] & 0xff) + "." + (ip[3] & 0xff));
                    out.write(new byte[] {0, 0x5a, 0, 0, 0, 0, 0, 0});
                    out.flush();
                }
                // Now the "server": read the request head and answer it.
                StringBuilder head = new StringBuilder();
                while (!head.toString().endsWith("\r\n\r\n")) {
                    int b = in.read();
                    if (b < 0) break;
                    head.append((char) b);
                }
                requestLine.complete(head.toString().split("\r\n")[0]);
                byte[] answer = "{\"authorizations\":{}}".getBytes(StandardCharsets.UTF_8);
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + answer.length
                        + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(answer);
                out.flush();
            } catch (IOException e) {
                requestedHost.completeExceptionally(e);
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    @After
    public void stopFakeTor() throws IOException {
        proxy.close();
    }

    private static String readUntilZero(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) > 0) {
            bytes.write(b);
        }
        return bytes.toString(StandardCharsets.US_ASCII);
    }

    @Test
    public void theHostNameGoesToTorUnresolvedAndTheAnswerComesBack() throws Exception {
        HelperTorHttp.Response response = HelperTorHttp.request(proxy.getLocalPort(), "GET",
                "http://localhost/data/dojos.json", null, null, "application/json", 10_000, 1024);

        assertEquals("localhost", requestedHost.get(5, TimeUnit.SECONDS));
        assertEquals("GET /data/dojos.json HTTP/1.1", requestLine.get(5, TimeUnit.SECONDS));
        assertEquals(200, response.status());
        assertEquals("{\"authorizations\":{}}", response.body());
    }

    @Test
    public void theDojoLoginGoesThroughTorUnresolved() throws Exception {
        HelperDojoLogin.Result result = HelperDojoLogin.test("http://mydojo.example.invalid/v2", "key", proxy.getLocalPort());

        assertEquals("mydojo.example.invalid", requestedHost.get(5, TimeUnit.SECONDS));
        assertEquals("POST /v2/auth/login HTTP/1.1", requestLine.get(5, TimeUnit.SECONDS));
        assertTrue(result.message(), result.ok());
    }

    @Test
    public void aDojoTorCannotReachIsReportedInPlainWords() throws Exception {
        try (ServerSocket refusingTor = new ServerSocket(0)) {
            Thread thread = new Thread(() -> {
                try (Socket socket = refusingTor.accept()) {
                    socket.getInputStream().read(new byte[300]);
                    // SOCKS4 "request rejected or failed": what Tor answers for an offline onion
                    socket.getOutputStream().write(new byte[] {0, 0x5b, 0, 0, 0, 0, 0, 0});
                } catch (IOException ignored) {
                }
            });
            thread.setDaemon(true);
            thread.start();

            HelperDojoLogin.Result result = HelperDojoLogin.test("http://offline.example.invalid/v2", "key", refusingTor.getLocalPort());

            assertEquals(HelperDojoLogin.Outcome.UNREACHABLE, result.outcome());
            assertEquals("Could not reach the Dojo: Tor could not reach it.", result.message());
        }
    }

    @Test
    public void anAnswerLargerThanTheLimitIsRefused() {
        try {
            HelperTorHttp.request(proxy.getLocalPort(), "GET", "http://dojo.example.invalid/", null, null, null, 10_000, 4);
            fail("a 21-byte answer passed a 4-byte limit");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("larger than expected"));
        }
    }
}
