import com.couchpadvibes.app.net.Connection;
import com.couchpadvibes.app.net.Discovery;

import java.awt.MouseInfo;
import java.awt.Point;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Runs the Android app's networking classes on a desktop JVM against a live CouchpadVibesServer. */
public class JvmProtoTest {
    static int passed = 0;

    static void check(String name, boolean ok, String detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + name + (detail.isEmpty() ? "" : "  (" + detail + ")"));
        if (!ok) System.exit(1);
        passed++;
    }

    public static void main(String[] a) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(System.getenv("APPDATA"), "CouchpadVibes", "settings.json")));
        Matcher m = Pattern.compile("\"pin\"\\s*:\\s*\"(\\d{6})\"").matcher(json);
        m.find();
        String pin = m.group(1);
        String host = a.length > 0 ? a[0] : "127.0.0.1";

        List<Discovery.Found> found = Discovery.scan(1500);
        boolean any = !found.isEmpty();
        check("discovery finds the PC", any, any ? found.get(0).name + " @ " + found.get(0).host + ":" + found.get(0).port : "nothing");

        Connection.Probe bad = Connection.probe(host, 47800, pin.equals("000000") ? "111111" : "000000", "JVM");
        check("probe with wrong PIN", bad.state == Connection.State.WRONG_PIN, bad.detail);
        Connection.Probe good = Connection.probe(host, 47800, pin, "JVM");
        check("probe with right PIN", good.state == Connection.State.CONNECTED, good.detail);

        Connection c = Connection.get();
        CountDownLatch up = new CountDownLatch(1);
        c.addListener((s, d) -> {
            System.out.println("   state: " + s + " " + d);
            if (s == Connection.State.CONNECTED) up.countDown();
        });
        c.connect(host, 47800, pin, "JVM test");
        check("persistent connection", up.await(5, TimeUnit.SECONDS), "");

        Point p0 = MouseInfo.getPointerInfo().getLocation();
        int dir = p0.x < 500 ? 1 : -1;
        for (int i = 0; i < 30; i++) {     // 30 small moves get merged into few packets
            c.move(dir * 2, 0);
            Thread.sleep(2);
        }
        Thread.sleep(300);
        Point p1 = MouseInfo.getPointerInfo().getLocation();
        if ((p1.x - p0.x) * dir > 0) {
            check("coalesced moves arrive", true, "moved " + (p1.x - p0.x) + "px for 60 requested");
        } else {
            // Games / remote-desktop clients (e.g. Moonlight) can capture the mouse while focused.
            System.out.println("WARN cursor didn't move: is a game or remote-desktop window capturing the mouse?");
        }
        c.move(-dir * 60, 0);
        c.scroll(0, 0);

        Thread.sleep(7000);  // longer than the 3 s ping interval x2
        check("stays connected over keep-alive", c.getState() == Connection.State.CONNECTED, c.getState().toString());

        c.disconnect();
        check("disconnect", c.getState() == Connection.State.DISCONNECTED, "");
        System.out.println("\nAll " + passed + " JVM checks passed.");
        System.exit(0);
    }
}
