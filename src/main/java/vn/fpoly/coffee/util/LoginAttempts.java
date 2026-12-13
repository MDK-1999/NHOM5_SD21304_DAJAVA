package vn.fpoly.coffee.util;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.function.LongSupplier;

/** Bounds failed and in-flight checks per direct client on this Tomcat instance. */
public final class LoginAttempts {
    public static final int WINDOW_SECONDS = 60;
    private final LinkedHashMap<String, Window> clients = new LinkedHashMap<>();
    private final LongSupplier clock;
    private final int limit, capacity;
    private final long duration;

    private static final class Window {
        final long start;
        int attempts;
        Window(long start) { this.start = start; }
    }

    public LoginAttempts() {
        this(System::nanoTime, Duration.ofSeconds(WINDOW_SECONDS), 12, 4096);
    }

    LoginAttempts(LongSupplier clock, Duration duration, int limit, int capacity) {
        this.clock = clock;
        this.duration = duration.toNanos();
        this.limit = limit;
        this.capacity = capacity;
    }

    public synchronized Attempt reserve(String client) {
        long now = clock.getAsLong();
        var oldest = clients.values().iterator();
        while (oldest.hasNext()) {
            if (now - oldest.next().start < duration) break;
            oldest.remove();
        }
        var window = clients.get(client);
        if (window == null ? clients.size() >= capacity : window.attempts >= limit)
            throw ApiProblem.fail(429, "Đã thử đăng nhập nhiều lần. Vui lòng thử lại sau một phút.");
        if (window == null) {
            window = new Window(now);
            clients.put(client, window);
        }
        window.attempts++;
        return new Attempt(client, window);
    }

    public final class Attempt implements AutoCloseable {
        private final String client;
        private final Window window;
        private boolean refundable = true;

        private Attempt(String client, Window window) { this.client = client; this.window = window; }
        public void failed() { countRequest(); } // Keep failed checks until the window expires.
        public void countRequest() { refundable = false; }

        @Override public void close() {
            synchronized (LoginAttempts.this) {
                if (refundable && clients.get(client) == window && --window.attempts == 0) clients.remove(client);
                refundable = false;
            }
        }
    }
}
