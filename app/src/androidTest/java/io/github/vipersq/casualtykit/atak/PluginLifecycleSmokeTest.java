package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.preference.PreferenceManager;
import android.widget.ListView;
import android.widget.TextView;

import com.atak.plugins.impl.AtakPluginRegistry;
import com.atakmap.android.ipc.AtakBroadcast;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** The plugin as ATAK loaded it: open, look at Settings, close, unload while ATAK runs, load again. */
@RunWith(InPlugin.class)
public class PluginLifecycleSmokeTest {
    private String[] version, settings, add;
    private String since;

    @Before public void atak() throws Exception {
        InAtak.start();
        version = InAtak.texts(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE);
        settings = InAtak.texts(R.string.settings);
        add = InAtak.texts(R.string.add_at_map_centre);
        since = String.format(java.util.Locale.US, "%.3f", System.currentTimeMillis() / 1000.0);
    }

    /** Unloading also turns the plugin off for ATAK's next start, so it is always turned on again. */
    @SuppressWarnings("deprecation")
    @After public void loadedAgain() throws Exception {
        Context atak = InAtak.instrumentation().getTargetContext();
        InAtak.onUi(() -> AtakPluginRegistry.get().loadPlugin(InAtak.PLUGIN));
        assertTrue("written before this process ends", PreferenceManager.getDefaultSharedPreferences(atak).edit().commit());
    }

    @Test public void opensClosesUnloadsAndLoadsAgain() throws Exception {
        openSettings();
        closePane();

        // With the pane open, so that the screen is on when onStop comes.
        openSettings();
        assertTrue(InAtak.onUi(() -> AtakPluginRegistry.get().unloadPlugin(InAtak.PLUGIN)));
        assertFalse(AtakPluginRegistry.get().isPluginLoaded(InAtak.PLUGIN));
        Thread.sleep(1500);
        assertNull("no pane left behind", InAtak.onUi(() -> InAtak.shown(version)));

        assertTrue(InAtak.onUi(() -> AtakPluginRegistry.get().loadPlugin(InAtak.PLUGIN)));
        Thread.sleep(1500);
        openSettings();
        closePane();
        assertEquals("exceptions with the plugin's code in them", "", exceptions());
    }

    private void openSettings() throws Exception {
        AtakBroadcast.getInstance().sendBroadcast(new Intent(CasualtyMenu.OPEN).putExtra("uid", ""));
        // Opened a second time the pane may come back to Settings.
        InAtak.waitFor("the pane", 20, () -> InAtak.onUi(() -> InAtak.shown(add) != null || InAtak.shown(version) != null));
        if (InAtak.onUi(() -> InAtak.shown(version)) != null) return;
        InAtak.waitFor("the Settings button", 20, () -> InAtak.onUi(this::pressSettings));
        InAtak.waitFor("the version in Settings: " + version[0], 10, () -> InAtak.onUi(() -> InAtak.shown(version)) != null);
    }

    /** Presses the button; the list has it at its end, so the list is taken there first. */
    private boolean pressSettings() throws Exception {
        TextView b = InAtak.shown(settings);
        if (b != null) return b.performClick();
        ListView list = InAtak.listOf(InAtak.shown(add));
        if (list != null) list.setSelection(list.getCount() - 1);
        return false;
    }

    private void closePane() throws Exception {
        InAtak.onUi(() -> { com.atakmap.android.dropdown.DropDownManager.getInstance().closeAllDropDowns(); return null; });
        InAtak.waitFor("the pane closed", 10, () -> InAtak.onUi(() -> InAtak.shown(version)) == null);
    }

    /** Stack traces since the test began that go through the plugin; ATAK logs what onStop throws. */
    private String exceptions() throws Exception {
        Process p = new ProcessBuilder("logcat", "-d", "-v", "raw", "-T", since, "--pid=" + android.os.Process.myPid(), "*:W")
                .redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        String line, last = "";
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            while ((line = r.readLine()) != null) {
                if (line.trim().startsWith("at io.github.vipersq.casualtykit.")) out.append(last).append(" ").append(line.trim()).append('\n');
                else if (!line.trim().startsWith("at ")) last = line.trim();
            }
        }
        return out.toString();
    }
}
