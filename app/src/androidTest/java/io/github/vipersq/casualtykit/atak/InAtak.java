package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import com.atak.plugins.impl.AtakPluginRegistry;
import com.atakmap.android.maps.MapView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** What the instrumented tests share: ATAK running, the UI thread and what is on ATAK's screen. */
final class InAtak {
    static final String PLUGIN = "io.github.vipersq.casualtykit.atak";
    private InAtak() {}

    interface Check { boolean ok() throws Exception; }

    static Instrumentation instrumentation() { return InstrumentationRegistry.getInstrumentation(); }

    /** The installed plugin's context, for the form images in its assets. */
    static Context pluginContext() throws Exception {
        return instrumentation().getTargetContext().createPackageContext(PLUGIN, 0);
    }

    /** Starts ATAK when it is not running, and waits for the plugin; one that is turned off there is loaded. */
    static void start() throws Exception {
        Context atak = instrumentation().getTargetContext();
        if (MapView.getMapView() == null) {
            Intent i = new Intent().setClassName(atak, "com.atakmap.app.ATAKActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            atak.startActivity(i);
        }
        final long[] listed = { 0 };
        waitFor("ATAK with CasualtyKit loaded", 120, () -> {
            if (MapView.getMapView() == null) return false;
            // Asked after ATAK was stopped while it was starting.
            View yes = onUi(() -> shown("Load Plugins", true));
            if (yes != null) onUi(yes::performClick);
            AtakPluginRegistry plugins = AtakPluginRegistry.get();
            if (plugins == null) return false;
            if (plugins.isPluginLoaded(PLUGIN)) return true;
            // Long after ATAK is done with the plugins that are turned on.
            if (listed[0] == 0) listed[0] = System.nanoTime();
            boolean off = System.nanoTime() - listed[0] > TimeUnit.SECONDS.toNanos(30);
            return off && onUi(() -> plugins.loadPlugin(PLUGIN));
        });
    }

    static void waitFor(String what, int seconds, Check c) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!c.ok()) {
            if (System.nanoTime() > end) fail("not within " + seconds + " s: " + what);
            Thread.sleep(250);
        }
    }

    static <T> T onUi(Callable<T> c) throws Exception {
        FutureTask<T> task = new FutureTask<>(c);
        instrumentation().runOnMainSync(task);
        return task.get(30, TimeUnit.SECONDS);
    }

    /** A text of the plugin in each of its languages; which one it shows is a setting of its own. */
    static String[] texts(int id, Object... args) throws Exception {
        String[] out = new String[2];
        for (int i = 0; i < 2; i++) out[i] = args.length == 0 ? resources(i).getString(id) : resources(i).getString(id, args);
        return out;
    }

    /** One text of an array in each language. */
    static String[] item(int array, int index) throws Exception {
        return new String[] { resources(0).getStringArray(array)[index], resources(1).getStringArray(array)[index] };
    }

    private static Resources resources(int language) throws Exception {
        Configuration c = new Configuration();
        c.setLocale(language == 0 ? Locale.ENGLISH : Locale.TRADITIONAL_CHINESE);
        return pluginContext().createConfigurationContext(c).getResources();
    }

    /** The shown text that is one of these. On the UI thread. */
    static TextView shown(String[] texts) throws Exception {
        for (String t : texts) {
            TextView v = shown(t, true);
            if (v != null) return v;
        }
        return null;
    }

    /** Every window of ATAK, the one opened last first. On the UI thread. */
    static List<View> windows() throws Exception {
        Class<?> global = Class.forName("android.view.WindowManagerGlobal");
        Object all = global.getMethod("getInstance").invoke(null);
        List<View> out = new ArrayList<>();
        for (String name : (String[]) global.getMethod("getViewRootNames").invoke(all)) {
            View root = (View) global.getMethod("getRootView", String.class).invoke(all, name);
            if (root != null) out.add(0, root);
        }
        return out;
    }

    /** The first shown text in any window of ATAK that is, or holds, {@code text}. On the UI thread. */
    static TextView shown(String text, boolean whole) throws Exception {
        for (View root : windows()) {
            TextView found = in(root, text, whole);
            if (found != null) return found;
        }
        return null;
    }

    private static TextView in(View v, String text, boolean whole) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof TextView) {
            String s = ((TextView) v).getText().toString();
            if (whole ? s.equals(text) : s.contains(text)) return (TextView) v;
        }
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                TextView t = in(((ViewGroup) v).getChildAt(i), text, whole);
                if (t != null) return t;
            }
        return null;
    }

    /** The list that {@code v} is a part of, or null. */
    static ListView listOf(View v) {
        while (v != null && !(v instanceof ListView)) v = v.getParent() instanceof View ? (View) v.getParent() : null;
        return (ListView) v;
    }

    /** An empty folder of this test in ATAK's own files. */
    static File emptyFolder(String name) {
        File dir = new File(instrumentation().getTargetContext().getCacheDir(), "casualtykit-test-" + name);
        delete(dir);
        if (!dir.mkdirs()) fail("could not make " + dir);
        return dir;
    }

    static void delete(File f) {
        assertNotNull(f);
        File[] inside = f.listFiles();
        if (inside != null) for (File x : inside) delete(x);
        f.delete();
    }
}
