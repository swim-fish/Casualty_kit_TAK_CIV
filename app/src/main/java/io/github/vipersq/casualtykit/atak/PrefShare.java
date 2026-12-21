package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;
import com.atakmap.android.missionpackage.api.MissionPackageApi;
import com.atakmap.android.missionpackage.file.MissionPackageManifest;
import com.atakmap.coremap.filesystem.FileSystemUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import io.github.vipersq.casualtykit.core.SettingsFile;

/**
 * Settings shared as ATAK preference files: written to {@code atak/config/prefs} (where ATAK's own
 * "Load preferences" lists them) or packed in a data package, and read back from either. Only
 * the CasualtyKit keys of {@link SettingsFile} are ever written or applied.
 */
final class PrefShare {
    private PrefShare() {}

    /** The name inside a data package; ATAK copies it to config/prefs under this name. */
    static final String ENTRY = "casualtykit-settings.pref";

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    /** The settings on this device now; a time display never chosen counts as local. */
    static Map<String, String> current() {
        Map<String, String> m = new LinkedHashMap<>();
        for (String k : SettingsFile.KEYS) {
            String v = prefs().getString(k, SettingsFile.TIME.equals(k) ? "local" : "");
            m.put(k, v == null ? "" : v);
        }
        return m;
    }

    /** Writes {@code values} to the given settings, as an import does: each one replaces what was there. */
    static void apply(Map<String, String> values) {
        SharedPreferences.Editor e = prefs().edit();
        for (Map.Entry<String, String> v : values.entrySet())
            if (SettingsFile.KEYS.contains(v.getKey())) e.putString(v.getKey(), v.getValue() == null ? "" : v.getValue());
        e.apply();
    }

    private static String stamp() { return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()); }

    /** atak/config/prefs/casualtykit-settings-&lt;time&gt;.pref */
    static File writePref(Map<String, String> values) throws Exception {
        File dir = FileSystemUtils.getItem("config/prefs");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("cannot create " + dir);
        File f = new File(dir, "casualtykit-settings-" + stamp() + ".pref");
        try (OutputStream out = new FileOutputStream(f)) { out.write(SettingsFile.write(values).getBytes(StandardCharsets.UTF_8)); }
        return f;
    }

    /**
     * atak/export/casualtykit-settings-&lt;time&gt;.dpk: a data package with a new uid, the settings
     * as "ATAK Preferences" to be applied on import, kept after import.
     */
    static File writeDpk(Map<String, String> values) throws Exception {
        File dir = FileSystemUtils.getItem("export");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("cannot create " + dir);
        String stamp = stamp();
        File f = new File(dir, "casualtykit-settings-" + stamp + ".dpk");
        String manifest = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<MissionPackageManifest version=\"2\">\n"
                + "  <Configuration>\n"
                + "    <Parameter name=\"uid\" value=\"" + UUID.randomUUID() + "\"/>\n"
                + "    <Parameter name=\"name\" value=\"casualtykit-settings-" + stamp + "\"/>\n"
                + "    <Parameter name=\"onReceiveImport\" value=\"true\"/>\n"
                + "    <Parameter name=\"onReceiveDelete\" value=\"false\"/>\n"
                + "  </Configuration>\n  <Contents>\n"
                + "    <Content ignore=\"false\" zipEntry=\"" + ENTRY + "\"><Parameter name=\"contentType\" value=\"ATAK Preferences\"/></Content>\n"
                + "  </Contents>\n</MissionPackageManifest>\n";
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.putNextEntry(new ZipEntry("MANIFEST/manifest.xml"));
            z.write(manifest.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry(ENTRY));
            z.write(SettingsFile.write(values).getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return f;
    }

    /**
     * Sends the settings as a data package; ATAK asks for the receivers. A receiving ATAK applies
     * them on its own, without asking (unless its preference import is set to prompt or deny).
     * The receivers are picked before the package is built, so cancelling leaves no zip behind.
     */
    static boolean send(Context ctx, Map<String, String> values) throws Exception {
        // A folder of its own, so the card store in tools/casualtykit never sees it.
        File dir = new File(ctx.getCacheDir(), "casualtykit-share");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("cannot create " + dir);
        File tmp = new File(dir, ENTRY);
        try (OutputStream out = new FileOutputStream(tmp)) { out.write(SettingsFile.write(values).getBytes(StandardCharsets.UTF_8)); }
        MissionPackageManifest m = MissionPackageApi.CreateTempManifest("casualtykit-settings-" + stamp(), true, false, null);
        m.addFile(tmp, "ATAK Preferences", null);
        return MissionPackageApi.prepareSend(m, null, false);
    }

    /** .pref, .dpk and .zip files a person may import, the newest first. */
    static List<File> candidates() {
        List<File> out = new ArrayList<>();
        for (String d : new String[] { "config/prefs", "export" }) addAll(out, FileSystemUtils.getItem(d));
        addAll(out, android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS));
        Collections.sort(out, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out;
    }

    private static void addAll(List<File> out, File dir) {
        File[] fs = dir == null ? null : dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (f.isFile() && (n.endsWith(".pref") || n.endsWith(".dpk") || n.endsWith(".zip"))) out.add(f);
        }
    }

    /** Upper bound on a .pref XML file read from external storage or a data package. */
    static final int MAX_PREF_BYTES = 256 * 1024;

    /** The CasualtyKit settings in a .pref, or in the first .pref inside a data package that has any. */
    static Map<String, String> read(File f) throws Exception {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".pref")) {
            if (f.length() > MAX_PREF_BYTES) throw new java.io.IOException("preference file too large");
            try (InputStream in = bounded(new FileInputStream(f), MAX_PREF_BYTES)) { return SettingsFile.read(in); }
        }
        try (ZipFile z = new ZipFile(f)) {
            java.util.Enumeration<? extends ZipEntry> es = z.entries();
            while (es.hasMoreElements()) {
                ZipEntry e = es.nextElement();
                if (e.isDirectory() || !e.getName().toLowerCase(Locale.ROOT).endsWith(".pref")) continue;
                if (e.getSize() > MAX_PREF_BYTES) continue;
                try (InputStream in = bounded(z.getInputStream(e), MAX_PREF_BYTES)) {
                    Map<String, String> m = SettingsFile.read(in);
                    if (!m.isEmpty()) return m;
                } catch (Exception ignored) { }
            }
        }
        return new LinkedHashMap<>();
    }

    /** Limits bytes read from {@code in} to {@code max}, throwing {@link java.io.IOException} if exceeded. */
    private static InputStream bounded(final InputStream in, final int max) {
        return new java.io.FilterInputStream(in) {
            private int seen;
            @Override public int read() throws java.io.IOException {
                int b = super.read();
                if (b >= 0 && ++seen > max) throw new java.io.IOException("preference file too large");
                return b;
            }
            @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
                int n = super.read(b, off, len);
                if (n > 0) {
                    seen += n;
                    if (seen > max) throw new java.io.IOException("preference file too large");
                }
                return n;
            }
        };
    }
}
