package com.vibecouchpad.app.net;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * One TCP connection to the PC, kept alive and re-established automatically.
 * Pure Java (no Android deps), so it can be tested on a desktop JVM.
 * Listener callbacks arrive on a background thread.
 */
public final class Connection {

    public enum State { DISCONNECTED, CONNECTING, CONNECTED, WRONG_PIN, LOCKED, UNREACHABLE }

    public interface Listener {
        void onConnectionState(State state, String detail);
    }

    /** Result of a one-shot {@link #probe}. */
    public static final class Probe {
        public final State state;
        public final String detail;

        Probe(State state, String detail) {
            this.state = state;
            this.detail = detail;
        }
    }

    private static final Connection INSTANCE = new Connection();

    public static Connection get() {
        return INSTANCE;
    }

    private static final String MOVE = "\u0001M", SCROLL = "\u0001S", WAKE = "\u0001W";
    private static final long PING_MS = 3000;

    private final LinkedBlockingQueue<String> queue = new LinkedBlockingQueue<>();
    private final Object pendLock = new Object();
    private int pendMx, pendMy, pendSx, pendSy;
    private boolean moveQueued, scrollQueued;

    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile State state = State.DISCONNECTED;
    private volatile String detail = "";
    private volatile int generation;
    private volatile Socket socket;
    private Thread worker;

    private String host, pin, deviceName;
    private int port;

    // ------------------------------------------------------------------ lifecycle

    public synchronized void connect(String host, int port, String pin, String deviceName) {
        stopWorker();
        this.host = host;
        this.port = port;
        this.pin = pin;
        this.deviceName = deviceName;
        final int gen = generation;
        worker = new Thread(() -> run(gen), "vibecouchpad-net");
        worker.setDaemon(true);
        worker.start();
    }

    public synchronized void disconnect() {
        if (state == State.CONNECTED) {
            // best effort: tell the PC to let go of anything we hold
            queue.offer("R");
            try {
                Thread.sleep(30);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        stopWorker();
        publish(State.DISCONNECTED, "");
    }

    public synchronized boolean isRunning() {
        return worker != null;
    }

    private void stopWorker() {
        generation++;
        Socket s = socket;
        if (s != null) closeQuietly(s);
        if (worker != null) worker.interrupt();
        worker = null;
        queue.clear();
    }

    public State getState() {
        return state;
    }

    public String getDetail() {
        return detail;
    }

    public void addListener(Listener l) {
        listeners.add(l);
        l.onConnectionState(state, detail);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void setState(int gen, State s, String d) {
        if (gen != generation) return;
        publish(s, d);
    }

    private void publish(State s, String d) {
        state = s;
        detail = d == null ? "" : d;
        for (Listener l : listeners) l.onConnectionState(s, detail);
    }

    // ------------------------------------------------------------------ sending

    public boolean isConnected() {
        return state == State.CONNECTED;
    }

    private void send(String line) {
        if (state == State.CONNECTED) queue.offer(line);
    }

    /** Relative pointer move. Consecutive moves are merged before sending. */
    public void move(int dx, int dy) {
        if (state != State.CONNECTED || (dx == 0 && dy == 0)) return;
        synchronized (pendLock) {
            pendMx += dx;
            pendMy += dy;
            if (!moveQueued) {
                moveQueued = true;
                queue.offer(MOVE);
            }
        }
    }

    /** Scroll in wheel units (120 = one notch). +dy scrolls up, +dx scrolls right. */
    public void scroll(int dx, int dy) {
        if (state != State.CONNECTED || (dx == 0 && dy == 0)) return;
        synchronized (pendLock) {
            pendSx += dx;
            pendSy += dy;
            if (!scrollQueued) {
                scrollQueued = true;
                queue.offer(SCROLL);
            }
        }
    }

    public void zoom(int delta) {
        if (delta != 0) send("Z " + delta);
    }

    /** b: "L", "R", "M", "X1", "X2". */
    public void button(String b, boolean down) {
        send("B " + b + (down ? " D" : " U"));
    }

    public void click(String b) {
        send("C " + b);
    }

    public void key(int vk, boolean down) {
        send("K " + vk + (down ? " D" : " U"));
    }

    public void press(int vk, int mods) {
        send("P " + vk + " " + mods);
    }

    public void text(String t) {
        if (t != null && !t.isEmpty()) send("T " + Proto.b64(t));
    }

    public void releaseAll() {
        send("R");
    }

    private void clearPending() {
        synchronized (pendLock) {
            pendMx = pendMy = pendSx = pendSy = 0;
            moveQueued = scrollQueued = false;
        }
        queue.clear();
    }

    private void appendMessage(StringBuilder sb, String m) {
        if (m == MOVE) {
            int x, y;
            synchronized (pendLock) {
                x = pendMx;
                y = pendMy;
                pendMx = pendMy = 0;
                moveQueued = false;
            }
            if (x != 0 || y != 0) sb.append("M ").append(x).append(' ').append(y).append('\n');
        } else if (m == SCROLL) {
            int x, y;
            synchronized (pendLock) {
                x = pendSx;
                y = pendSy;
                pendSx = pendSy = 0;
                scrollQueued = false;
            }
            if (x != 0 || y != 0) sb.append("S ").append(x).append(' ').append(y).append('\n');
        } else if (m != WAKE) {
            sb.append(m).append('\n');
        }
    }

    // ------------------------------------------------------------------ network thread

    private static final class Handshake {
        State state;
        String detail;
    }

    private static Handshake handshake(Socket s, BufferedReader in, OutputStream out, String pin, String deviceName) throws IOException {
        Handshake h = new Handshake();
        out.write("VIBECOUCHPAD 1\n".getBytes(StandardCharsets.UTF_8));
        out.flush();
        String ch = in.readLine();
        if (ch == null) throw new IOException("The PC closed the connection");
        if (ch.startsWith("ERR locked")) {
            h.state = State.LOCKED;
            h.detail = "Too many wrong PINs. Wait 5 minutes and try again.";
            return h;
        }
        if (!ch.startsWith("CHALLENGE ")) throw new IOException("That address isn't a VibeCouchpad server");
        String nonce = ch.substring("CHALLENGE ".length()).trim();
        String auth = "AUTH " + Proto.hmacHex(pin, nonce) + " " + Proto.b64(deviceName) + "\n";
        out.write(auth.getBytes(StandardCharsets.UTF_8));
        out.flush();
        String ok = in.readLine();
        if (ok == null) throw new IOException("The PC closed the connection");
        if (ok.startsWith("ERR pin")) {
            h.state = State.WRONG_PIN;
            h.detail = "Wrong PIN. Check the PIN shown on the PC.";
        } else if (ok.startsWith("ERR locked")) {
            h.state = State.LOCKED;
            h.detail = "Too many wrong PINs. Wait 5 minutes and try again.";
        } else if (ok.startsWith("OK")) {
            h.state = State.CONNECTED;
            h.detail = ok.length() > 3 ? Proto.unb64(ok.substring(3)) : s.getInetAddress().getHostAddress();
        } else {
            throw new IOException("Unexpected reply from the PC");
        }
        return h;
    }

    /** One-shot connection test (blocking). Call off the UI thread. */
    public static Probe probe(String host, int port, String pin, String deviceName) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 4000);
            s.setSoTimeout(6000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            OutputStream out = new BufferedOutputStream(s.getOutputStream());
            Handshake h = handshake(s, in, out, pin, deviceName);
            return new Probe(h.state, h.detail);
        } catch (IOException e) {
            return new Probe(State.UNREACHABLE, friendly(e));
        }
    }

    private void run(int gen) {
        int attempt = 0;
        while (gen == generation) {
            setState(gen, State.CONNECTING, host);
            Socket s = new Socket();
            socket = s;
            try {
                if (gen != generation) return;
                s.connect(new InetSocketAddress(host, port), 4000);
                s.setTcpNoDelay(true);
                s.setSoTimeout(8000);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                OutputStream out = new BufferedOutputStream(s.getOutputStream());
                Handshake h = handshake(s, in, out, pin, deviceName);
                if (h.state != State.CONNECTED) {
                    setState(gen, h.state, h.detail);
                    return; // don't retry a wrong PIN
                }
                s.setSoTimeout(12000);
                clearPending();
                setState(gen, State.CONNECTED, h.detail);
                attempt = 0;
                Thread reader = new Thread(() -> readLoop(in, s), "vibecouchpad-read");
                reader.setDaemon(true);
                reader.start();
                writeLoop(out, s, gen);
            } catch (IOException e) {
                setState(gen, State.UNREACHABLE, friendly(e));
            } finally {
                closeQuietly(s);
                if (socket == s) socket = null;
            }
            if (gen != generation) return;
            attempt++;
            try {
                Thread.sleep(Math.min(4000, 700L * attempt));
            } catch (InterruptedException ie) {
                if (gen != generation) return;
            }
        }
    }

    private void readLoop(BufferedReader in, Socket s) {
        try {
            while (in.readLine() != null) {
                // PONG keeps the read timeout from firing; nothing else to do
            }
        } catch (IOException ignored) {
            // timeout or reset: the connection is dead
        } finally {
            closeQuietly(s);
            queue.offer(WAKE);
        }
    }

    private void writeLoop(OutputStream out, Socket s, int gen) throws IOException {
        long nextPing = System.currentTimeMillis() + PING_MS;
        StringBuilder sb = new StringBuilder(256);
        while (gen == generation) {
            if (s.isClosed()) throw new IOException("Connection to the PC was lost");
            long wait = nextPing - System.currentTimeMillis();
            String m = null;
            if (wait > 0) {
                try {
                    m = queue.poll(wait, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    if (gen != generation) return;
                }
            }
            sb.setLength(0);
            if (m != null) {
                appendMessage(sb, m);
                String more;
                while ((more = queue.poll()) != null) appendMessage(sb, more);
            }
            if (System.currentTimeMillis() >= nextPing) {
                sb.append("PING\n");
                nextPing = System.currentTimeMillis() + PING_MS;
            }
            if (sb.length() > 0) {
                if (s.isClosed()) throw new IOException("Connection to the PC was lost");
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        }
    }

    static String friendly(IOException e) {
        if (e instanceof UnknownHostException) return "Unknown address. Check the PC's IP.";
        if (e instanceof NoRouteToHostException) return "Can't reach the PC. Are both on the same Wi-Fi?";
        if (e instanceof ConnectException) return "PC refused the connection. Is VibeCouchpad Server running?";
        if (e instanceof SocketTimeoutException) return "PC didn't answer. Same Wi-Fi? Firewall allowed on the PC?";
        String m = e.getMessage();
        return m == null || m.isEmpty() ? "Connection problem" : m;
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // already closed
        }
    }
}
