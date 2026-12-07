package dev.peanuts.online;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/** PEANUTS: the sign-in's loopback wait (Loopback), on the JVM with real sockets: only this sign-in's answer ends it (peanuts/tests/test_online_signin.py) */
public final class LoopbackJvmTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    /** Sends one request line and returns the status line of the answer */
    private static String get(Loopback l, String target) throws Exception {
        try (Socket s = new Socket("127.0.0.1", l.port())) {
            OutputStream o = s.getOutputStream();
            o.write(("GET " + target + " HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            o.flush();
            InputStream in = s.getInputStream();
            StringBuilder b = new StringBuilder();
            int c;
            while ((c = in.read()) >= 0 && c != '\r') b.append((char) c);
            return b.toString();
        }
    }

    /** await on a thread of its own; the result once it ends */
    private static final class Wait {
        final AtomicReference<Loopback.Answer> got = new AtomicReference<>();
        final Thread t;
        Wait(Loopback l, String state, long ms) { t = new Thread(() -> got.set(l.await(state, ms))); t.start(); }
        Loopback.Answer end(long ms) throws InterruptedException { t.join(ms); return got.get(); }
    }

    public static void main(String[] args) throws Exception {
        String state = "s7Kq9";

        // Everything that is not this sign-in's answer is skipped; then the answer ends the wait
        try (Loopback l = new Loopback()) {
            check(l.redirect().equals("http://127.0.0.1:" + l.port() + "/callback"), "the redirect: " + l.redirect());
            Wait w = new Wait(l, state, 20_000);
            check(get(l, "/favicon.ico").contains("404"), "another path: 404");
            check(get(l, "/callback?error=access_denied&state=other").contains("400"), "an error with another state: not this sign-in's");
            check(get(l, "/callback?error=access_denied").contains("400"), "an error with no state");
            check(get(l, "/callback?code=evil&state=other").contains("400"), "a code with another state");
            try (Socket idle = new Socket("127.0.0.1", l.port())) { idle.getOutputStream().write("GET /cal".getBytes(StandardCharsets.US_ASCII)); }   // a broken request
            Socket silent = new Socket("127.0.0.1", l.port()); Thread.sleep(50); silent.close();   // a connection that sends nothing and closes
            check(w.end(100) == null, "still waiting after all of them");
            check(get(l, "/callback?code=abc%2B1&state=" + state).contains("200"), "the answer: 200");
            Loopback.Answer a = w.end(5_000);
            check(a != null && "abc+1".equals(a.code) && a.error == null && a.ended == null, "the code, decoded");
        }

        // A connection that stays open and silent does not end the wait: the answer behind it still comes through (READ_TIMEOUT_MS later)
        try (Loopback l = new Loopback()) {
            Wait w = new Wait(l, state, 30_000);
            Socket hold = new Socket("127.0.0.1", l.port());
            Thread.sleep(200);
            AtomicReference<String> status = new AtomicReference<>();
            Thread late = new Thread(() -> { try { status.set(get(l, "/callback?code=late&state=" + state)); } catch (Exception e) { status.set(e.toString()); } });
            late.start();
            Loopback.Answer a = w.end(Loopback.READ_TIMEOUT_MS + 5_000);
            hold.close();
            late.join(2_000);
            check(a != null && "late".equals(a.code), "the answer behind a silent connection: " + (a == null ? "none" : a.code + "/" + a.ended));
            check(status.get() != null && status.get().contains("200"), "the browser got its page: " + status.get());
        }

        // This sign-in's error ends it with the error
        try (Loopback l = new Loopback()) {
            Wait w = new Wait(l, state, 20_000);
            check(get(l, "/callback?error=access_denied&state=" + state).contains("200"), "the error answer gets its page");
            Loopback.Answer a = w.end(5_000);
            check(a != null && "access_denied".equals(a.error) && a.code == null, "this sign-in's error");
        }

        // This sign-in's state with neither a code nor an error
        try (Loopback l = new Loopback()) {
            Wait w = new Wait(l, state, 20_000);
            get(l, "/callback?state=" + state);
            Loopback.Answer a = w.end(5_000);
            check(a != null && a.code == null && a.error != null, "no code: an error");
        }

        // Closed from another thread (no browser, or a new sign-in): the wait ends at once with the reason
        try (Loopback l = new Loopback()) {
            Wait w = new Wait(l, state, 60_000);
            Thread.sleep(100);
            long t0 = System.currentTimeMillis();
            l.close("no browser");
            Loopback.Answer a = w.end(5_000);
            check(a != null && "no browser".equals(a.ended), "closed: " + (a == null ? "none" : a.ended));
            check(System.currentTimeMillis() - t0 < 2_000, "closed at once");
        }

        // Closed before the wait began
        Loopback early = new Loopback();
        early.close("replaced");
        check("replaced".equals(early.await(state, 10_000).ended), "closed before the wait");

        // Time up
        try (Loopback l = new Loopback()) {
            Loopback.Answer a = l.await(state, 300);
            check(a != null && "timeout".equals(a.ended), "time up");
        }

        // The query parser
        check("a b".equals(Loopback.query("x=a+b").get("x")), "query: plus");
        check("".equals(Loopback.query("flag").get("flag")), "query: no value");
        check("1".equals(Loopback.query("x=1&x=2").get("x")), "query: the first of a repeated key");
        check(Loopback.query("x=%zz").get("x") == null, "query: a malformed escape is no parameter");
        System.out.println("ok");
    }
}
