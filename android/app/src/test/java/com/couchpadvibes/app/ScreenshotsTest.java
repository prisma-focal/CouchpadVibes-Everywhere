package com.couchpadvibes.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import com.couchpadvibes.app.net.Connection;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

import static org.robolectric.Shadows.shadowOf;

/**
 * Renders the real app screens to PNG files for the README (no phone or emulator needed):
 *
 *     gradlew :app:testDebugUnitTest --tests "*ScreenshotsTest*"
 *
 * Images land in app/build/screenshots. Sample data only: no network connection is made.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = 34, qualifiers = "w393dp-h852dp-port-xhdpi")
public class ScreenshotsTest {
    private static final String HOST = "192.168.1.42";

    @Before
    public void sampleData() {
        Context ctx = RuntimeEnvironment.getApplication();
        Prefs prefs = new Prefs(ctx);
        prefs.remember("192.168.1.77", 47800, "111111", "OFFICE-LAPTOP");
        prefs.remember(HOST, 47800, "428913", "LIVING-ROOM-PC");
        Prefs.SavedPc pc = prefs.find(HOST, 47800);
        prefs.rename(pc, "Living room PC");
        // Current PC without a PIN: the activity won't try to connect, the test fakes "connected".
        ctx.getSharedPreferences("couchpadvibes", Context.MODE_PRIVATE).edit()
                .putString("host", HOST).putInt("port", 47800).putString("pin", "").commit();
    }

    @Test
    public void touchpad() throws Exception {
        shoot(MainActivity.class, "touchpad", true);
    }

    @Test
    public void keyboardPortrait() throws Exception {
        new Prefs(RuntimeEnvironment.getApplication()).putBool("keyboardMode", true);
        shoot(MainActivity.class, "keyboard-portrait", true);
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-land-xhdpi")
    public void keyboardLandscape() throws Exception {
        new Prefs(RuntimeEnvironment.getApplication()).putBool("keyboardMode", true);
        shoot(MainActivity.class, "keyboard-landscape", true);
    }

    @Test
    public void connect() throws Exception {
        shoot(ConnectActivity.class, "connect", false);
    }

    @Test
    public void settings() throws Exception {
        shoot(SettingsActivity.class, "settings", false);
    }

    private void shoot(Class<? extends Activity> cls, String name, boolean connected) throws Exception {
        if (!connected) { // screens that never connect can show the saved PIN state
            RuntimeEnvironment.getApplication().getSharedPreferences("couchpadvibes", Context.MODE_PRIVATE)
                    .edit().putString("pin", "428913").commit();
        }
        ActivityController<? extends Activity> c = Robolectric.buildActivity(cls).setup();
        if (connected) {
            Method publish = Connection.class.getDeclaredMethod("publish", Connection.State.class, String.class);
            publish.setAccessible(true);
            publish.invoke(Connection.get(), Connection.State.CONNECTED, "LIVING-ROOM-PC");
        }
        Thread.sleep(300); // let the background PC scan on the connect screen settle
        for (int i = 0; i < 5; i++) shadowOf(Looper.getMainLooper()).idle();

        View root = c.get().getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
        root.layout(0, 0, root.getWidth(), root.getHeight());
        for (int i = 0; i < 3; i++) shadowOf(Looper.getMainLooper()).idle();
        tidy(root);

        Bitmap bmp = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        new Canvas(bmp).drawColor(Ui.BG);
        root.draw(new Canvas(bmp));
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        c.pause().stop().destroy();
    }

    /** A still image shouldn't show a blinking text cursor or a scrollbar that's fading out. */
    private static void tidy(View v) {
        v.setVerticalScrollBarEnabled(false);
        v.setHorizontalScrollBarEnabled(false);
        if (v instanceof EditText) ((EditText) v).setCursorVisible(false);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tidy(g.getChildAt(i));
        }
    }
}
