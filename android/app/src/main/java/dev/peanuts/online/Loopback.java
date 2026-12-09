package dev.peanuts.online;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * PEANUTS: the sign-in's loopback redirect (Nextendo.signIn): a server on 127.0.0.1 at a free port that waits for this sign-in's answer from the browser.
 * Plain Java, so the JVM test (LoopbackJvmTest) can send it what a browser or another app on the phone might.
 *
 * Only a request to /callback that carries this sign-in's state ends the wait, with its code or its error. Anything else is answered and skipped: another path
 * (a favicon), another state or none (not this sign-in's answer, so its error is not this sign-in's either), and a connection that sends nothing or breaks
 * (one connection's error, its read timeout included, is that connection's alone). This sign-in's answer counts once it is read, even when the browser has gone
 * before the page that answers it is written. The wait ends otherwise only when its time is up or when it is closed: the browser could not be opened, or a new
 * sign-in replaces this one.
 */
final class Loopback implements Closeable {
    static final int READ_TIMEOUT_MS = 10_000;

    /** How a wait ended: code or error from this sign-in's answer, or ended (why there is none) */
    static final class Answer {
        final String code, error, ended;
        private Answer(String code, String error, String ended) { this.code = code; this.error = error; this.ended = ended; }
    }

    private final ServerSocket server;
    private volatile String closedWhy;   // close(why) before or during the wait

    Loopback() throws IOException { server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")); }

    int port() { return server.getLocalPort(); }
    String redirect() { return "http://127.0.0.1:" + port() + "/callback"; }

    /** Ends the wait from another thread; await returns an Answer with ended = why */
    void close(String why) {
        closedWhy = why;
        try { server.close(); } catch (IOException ignored) { /* closing anyway */ }
    }
    @Override public void close() { if (!server.isClosed()) close("closed"); }

    /** Waits up to timeoutMs for the answer that carries state */
    Answer await(String state, long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (true) {
            if (closedWhy != null) return new Answer(null, null, closedWhy);
            long left = end - System.currentTimeMillis();
            if (left <= 0) return new Answer(null, null, "timeout");
            Socket s;
            try { server.setSoTimeout((int) Math.min(Integer.MAX_VALUE, left)); s = server.accept(); }
            catch (SocketTimeoutException e) { return new Answer(null, null, "timeout"); }
            catch (IOException e) { return new Answer(null, null, closedWhy != null ? closedWhy : "the loopback port failed: " + e.getClass().getSimpleName()); }
            try (Socket c = s) {
                Answer a = one(c, state);
                if (a != null) return a;
            } catch (IOException e) {   // this connection's alone (it sent nothing within READ_TIMEOUT_MS, or broke): keep waiting for the answer
                // nothing to answer on a broken connection
            }
        }
    }

    /** One request: this sign-in's answer, or null for anything else (answered: 404 for another path, a short page for a /callback that is not this one's) */
    private static Answer one(Socket s, String state) throws IOException {
        s.setSoTimeout(READ_TIMEOUT_MS);
        String line = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
        String[] parts = line == null ? new String[0] : line.split(" ");
        String target = parts.length > 1 ? parts[1] : "";
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q);
        if (!"/callback".equals(path)) { reply(s, "404 Not Found", ""); return null; }
        Map<String, String> p = query(q < 0 ? "" : target.substring(q + 1));
        if (!state.equals(p.get("state"))) { reply(s, "400 Bad Request", "<h2>Peanuts Native: not this sign-in's answer</h2>"); return null; }
        String code = p.get("code"), error = p.get("error");
        boolean ok = error == null && code != null && !code.isEmpty();
        Answer a = ok ? new Answer(code, null, null) : new Answer(null, error != null ? error : "no code in the answer", null);
        try { reply(s, "200 OK", ok ? "<h2>Peanuts Native: signed in</h2><p>You can go back to Peanuts Native now.</p>" : "<h2>Peanuts Native: sign-in not completed</h2>"); }
        catch (IOException e) { /* the browser left before its page: the answer it brought still stands */ }
        return a;
    }

    static Map<String, String> query(String q) {
        Map<String, String> out = new HashMap<>();
        for (String kv : q.split("&")) {
            if (kv.isEmpty()) continue;
            int eq = kv.indexOf('=');
            try { out.putIfAbsent(dec(eq < 0 ? kv : kv.substring(0, eq)), eq < 0 ? "" : dec(kv.substring(eq + 1))); }
            catch (IllegalArgumentException | UnsupportedEncodingException e) { /* a malformed pair is no parameter */ }
        }
        return out;
    }
    private static String dec(String s) throws UnsupportedEncodingException { return URLDecoder.decode(s, "UTF-8"); }

    private static void reply(Socket s, String status, String body) throws IOException {
        String page = body.isEmpty() ? "" : "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"></head>"
                + "<body style=\"font-family:sans-serif;text-align:center;padding:40px\">" + body + "</body></html>";
        byte[] b = page.getBytes(StandardCharsets.UTF_8);
        OutputStream o = s.getOutputStream();
        o.write(("HTTP/1.1 " + status + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        o.write(b);
        o.flush();
    }
}
