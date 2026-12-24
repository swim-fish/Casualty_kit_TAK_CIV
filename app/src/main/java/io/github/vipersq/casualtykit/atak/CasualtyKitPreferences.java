package io.github.vipersq.casualtykit.atak;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Resources;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceGroup;

import com.atakmap.android.preference.PluginPreferenceFragment;

import java.util.ArrayList;
import java.util.List;

/** CasualtyKit's page under ATAK Settings > Tool Preferences. */
public class CasualtyKitPreferences extends PluginPreferenceFragment {

    static final String KEY = "casualtykitPreferences";
    private static Context staticPluginContext;
    /** Null while the plugin is stopped. */
    private static Repo staticRepo;

    /** ATAK recreates fragments with this constructor, after the one-argument one has run once. */
    public CasualtyKitPreferences() {
        super(staticPluginContext, R.xml.casualtykit_preferences);
    }

    @SuppressLint("ValidFragment")
    CasualtyKitPreferences(Context pluginContext, Repo repo) {
        super(pluginContext, R.xml.casualtykit_preferences);
        staticPluginContext = pluginContext;
        staticRepo = repo;
    }

    static void stopped() { staticRepo = null; }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        for (int i = 0; i < getPreferenceScreen().getPreferenceCount(); i++)
            if (getPreferenceScreen().getPreference(i) instanceof PreferenceGroup) attach((PreferenceGroup) getPreferenceScreen().getPreference(i));
        Preference limit = findPreference(PhotoLimit.KEY);
        // Asked before the choice is stored.
        if (limit != null) limit.setOnPreferenceChangeListener((p, value) -> { photosOver(PhotoLimit.index(), PhotoLimit.index(String.valueOf(value))); return true; });
        Preference ver = findPreference("casualtykit.version");
        if (ver != null && staticPluginContext != null) {
            ver.setSummary(Lang.resources(staticPluginContext).getString(
                    R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        }
    }

    /** As on the plugin's own screen. The removals are only there, so this says where. */
    private void photosOver(int was, int now) {
        if (staticRepo == null || staticPluginContext == null || getActivity() == null) return;
        Resources res = Lang.resources(staticPluginContext);
        String message = PhotoLimit.over(res, was, now, staticRepo.photosUsed());
        if (message != null) new AlertDialog.Builder(getActivity())
                .setTitle(res.getString(R.string.photo_over_title))
                .setMessage(message + "\n\n" + res.getString(R.string.photo_over_where))
                .setPositiveButton(res.getString(R.string.ok), null)
                .show();
    }

    /**
     * Puts the settings of a group in it again. ATAK reads the page with the plugin's context and
     * moves only what is at the top of it to its own settings: those inside a group would show and
     * keep their values in a file of the plugin's that nothing reads.
     */
    private static void attach(PreferenceGroup group) {
        List<Preference> in = new ArrayList<>();
        for (int i = 0; i < group.getPreferenceCount(); i++) in.add(group.getPreference(i));
        group.removeAll();
        for (Preference p : in) group.addPreference(p);
    }
}
