package io.github.vipersq.casualtykit.atak;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.preference.Preference;

import com.atakmap.android.preference.PluginPreferenceFragment;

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
        Preference ver = findPreference("casualtykit.version");
        if (ver != null && staticPluginContext != null) {
            ver.setSummary(Lang.resources(staticPluginContext).getString(
                    R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        }
    }
}
