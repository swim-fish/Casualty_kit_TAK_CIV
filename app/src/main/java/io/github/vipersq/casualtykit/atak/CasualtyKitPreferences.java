package io.github.vipersq.casualtykit.atak;

import android.annotation.SuppressLint;
import android.content.Context;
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

    /** ATAK recreates fragments with this constructor, after the one-argument one has run once. */
    public CasualtyKitPreferences() {
        super(staticPluginContext, R.xml.casualtykit_preferences);
    }

    @SuppressLint("ValidFragment")
    public CasualtyKitPreferences(Context pluginContext) {
        super(pluginContext, R.xml.casualtykit_preferences);
        staticPluginContext = pluginContext;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        for (int i = 0; i < getPreferenceScreen().getPreferenceCount(); i++)
            if (getPreferenceScreen().getPreference(i) instanceof PreferenceGroup) attach((PreferenceGroup) getPreferenceScreen().getPreference(i));
        Preference ver = findPreference("casualtykit.version");
        if (ver != null && staticPluginContext != null) {
            ver.setSummary(Lang.resources(staticPluginContext).getString(
                    R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        }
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
