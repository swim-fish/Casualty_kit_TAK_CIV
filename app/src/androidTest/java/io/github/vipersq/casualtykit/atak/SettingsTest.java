package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.widget.Button;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/** The settings screen of the running plugin: its groups, and that it stays where it is scrolled to. */
@RunWith(InPlugin.class)
public class SettingsTest {
    /** The groups in order, each with what is in it. */
    private static final int[][] GROUPS = {
            { R.string.settings_general, R.string.language, R.string.time_display },
            { R.string.settings_cards, R.string.nationality_default, R.string.incident_current, R.string.incident_change, R.string.burn_marking },
            { R.string.section_photos, R.string.photo_reminder, R.string.photo_limit, R.string.photos_remove, R.string.photos_remove_unneeded,
                    R.string.photos_remove_old, R.string.photos_remove_all },
            { R.string.section_handover, R.string.handover_teams, R.string.handover_teams_edit, R.string.handover_places, R.string.handover_teams_edit },
            { R.string.dd1380_title, R.string.dd1380_settings_note, R.string.dd1380_my_last4_edit },
            { R.string.settings_sync, R.string.catch_up_title, R.string.catch_up_button, R.string.share_title, R.string.share_export, R.string.share_import,
                    R.string.share_send },
            { R.string.settings_data, R.string.remove_data, R.string.remove_drafts_note, R.string.remove_note, R.string.remove_everything,
                    R.string.remove_everything_note } };
    private String language;
    private int time;

    @Before public void open() throws Exception {
        Live.begin();
        language = Lang.TAGS[Lang.index()];
        time = TimeDisplay.index();
    }

    @After public void clean() throws Exception {
        Lang.set(language);
        TimeDisplay.set(time);
        Live.end();
    }

    @Test public void everySettingIsInItsGroupInBothLanguages() throws Exception {
        for (int l = 0; l < 2; l++) {
            Lang.set(Lang.TAGS[l + 1]);
            MessagesTest.settings();
            Live.waitText(InAtak.texts(R.string.settings_general)[l]);
            List<String> on = Live.paneTexts();
            int at = -1;
            for (int[] group : GROUPS) for (int id : group) {
                String t = InAtak.texts(id)[l];
                int next = -1;
                for (int i = at + 1; i < on.size() && next < 0; i++) if (on.get(i).equals(t)) next = i;
                assertTrue("\"" + t + "\" after \"" + (at < 0 ? "" : on.get(at)) + "\" in " + on, next >= 0);
                at = next;
            }
        }
    }

    @Test public void theScreenStaysWhereItIsScrolledTo() throws Exception {
        MessagesTest.settings();
        InAtak.waitFor("something to scroll", 10, () -> Live.scrollTo(100_000) > 0);
        int y = Live.scrollTo(Live.scrolled() / 2);
        Live.pick(R.string.time_display, R.array.time_entries, 1 - time);
        stays(y, "a choice");
        Live.tap(R.string.incident_change);
        Live.tap(R.string.ok);
        stays(y, "the incident");
        Live.tap(R.string.handover_teams_edit);
        Live.tap(R.string.ok);
        stays(y, "a list");
        Live.tap(R.string.photos_remove_old);
        Live.waitFor(android.widget.TextView.class, Live.has(InAtak.texts(R.string.photos_older, 30, "")), "the ages");
        Live.tap(R.string.cancel);
        stays(y, "looking for photos");
        // Its texts are of other lengths in the other language, so only near.
        int to = Live.shows(Live.is(InAtak.texts(R.string.settings_general)[0])) ? 2 : 1;
        Live.tap(Button.class, Live.has(InAtak.texts(R.string.language)), "the language");
        Live.pick(to == 2 ? InAtak.texts(R.string.language_zh_tw) : InAtak.texts(R.string.language_en));
        Live.waitText(InAtak.texts(R.string.settings_general)[to - 1]);
        Thread.sleep(800);
        assertTrue("not back at the top", Live.scrolled() > 0);
    }

    /** Also after the redraw that follows a changed setting. */
    private static void stays(int y, String after) throws Exception {
        Thread.sleep(800);
        assertEquals("after " + after, y, Live.scrolled());
    }
}
