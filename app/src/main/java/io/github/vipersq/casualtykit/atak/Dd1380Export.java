package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.preference.PreferenceManager;

import com.atakmap.android.maps.MapView;
import com.atakmap.android.missionpackage.api.MissionPackageApi;
import com.atakmap.android.missionpackage.file.MissionPackageManifest;
import com.atakmap.android.util.FileProviderHelper;
import com.atakmap.coremap.filesystem.FileSystemUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Dd1380;
import io.github.vipersq.casualtykit.core.Dd1380Sheet;
import io.github.vipersq.casualtykit.core.Dd1380Text;
import io.github.vipersq.casualtykit.core.SettingsFile;

/**
 * DD Form 1380 files from one card (docs/plans/dd1380-export.md): a PDF of the whole page on Letter
 * or A4, or PNG / JPEG images of the card area at 200 dpi, one per side. The layout is
 * {@link Dd1380Sheet}; this class draws it on Android and saves, shares or sends the files.
 * Exporting never changes the card.
 */
final class Dd1380Export {
    private Dd1380Export() {}

    enum Format {
        PDF("pdf", "application/pdf"), PNG("png", "image/png"), JPEG("jpg", "image/jpeg");
        final String ext, mime;
        Format(String ext, String mime) { this.ext = ext; this.mime = mime; }
    }

    /** Device setting kept out of settings packages: it is personal (R4.6). */
    static final String KEY_MY_LAST4 = "casualtykit.my_last4";
    /** The privacy notice is shown once per device (R5.1). */
    static final String KEY_NOTICE = "casualtykit.dd1380_notice";
    /** Last choices in the export dialog (R4.2). */
    static final String KEY_FORMAT = "casualtykit.dd1380_format", KEY_ACTION = "casualtykit.dd1380_action";
    static final float DPI = 200f;
    /** The plugin's own context, for the form images in its assets; set when the plugin starts. */
    static volatile Context plugin;
    static final int JPEG_QUALITY = 90;

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    static boolean a4() { return "a4".equals(prefs().getString(SettingsFile.DD1380_PAGE, "letter")); }
    static void setA4(boolean a4) { prefs().edit().putString(SettingsFile.DD1380_PAGE, a4 ? "a4" : "letter").apply(); }
    /** Form language, "en" (the default, the official form) or "zh-TW"; shared in settings packages. */
    static String lang() { return Dd1380Text.of(prefs().getString(SettingsFile.DD1380_LANG, Dd1380Text.EN)).lang; }
    static void setLang(String lang) { prefs().edit().putString(SettingsFile.DD1380_LANG, Dd1380Text.of(lang).lang).apply(); }
    static String myLast4() { return prefs().getString(KEY_MY_LAST4, ""); }
    static void setMyLast4(String v) { prefs().edit().putString(KEY_MY_LAST4, v == null ? "" : v.trim()).apply(); }
    static boolean noticeSeen() { return prefs().getBoolean(KEY_NOTICE, false); }
    static void setNoticeSeen() { prefs().edit().putBoolean(KEY_NOTICE, true).apply(); }
    static int lastFormat() { return Math.max(0, Math.min(2, prefs().getInt(KEY_FORMAT, 0))); }
    static int lastAction() { return Math.max(0, Math.min(2, prefs().getInt(KEY_ACTION, 0))); }
    static void setLast(int format, int action) { prefs().edit().putInt(KEY_FORMAT, format).putInt(KEY_ACTION, action).apply(); }

    /** The plugin version without the ATAK part: "0.7 (1a2b3c4d)". */
    static String version() {
        String v = BuildConfig.VERSION_NAME;
        int cut = v.indexOf(" - [");
        return cut > 0 ? v.substring(0, cut) : v;
    }

    /** The form for a card, with times as the screens show them (Zulu or local). */
    static Dd1380.Form form(Casualty c, String last4, boolean newer, String lang) {
        Dd1380.Options o = new Dd1380.Options();
        o.lang = lang;
        o.zone = TimeDisplay.zulu() ? TimeZone.getTimeZone("UTC") : TimeZone.getDefault();
        o.last4 = last4 == null ? "" : last4;
        o.responderLast4 = myLast4();
        o.newer = newer;
        o.version = version();
        o.now = System.currentTimeMillis();
        // NOTES fill the box as drawn, not by a character count (lines ended up to 60 pt short).
        final Paint measure = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        measure.setTypeface(Typeface.DEFAULT);
        measure.setTextSize(Dd1380Sheet.VALUE);
        o.measure = measure::measureText;
        return Dd1380.of(c, o);
    }

    static Dd1380Sheet sheet(Context plugin, Dd1380.Form f) { return new Dd1380Sheet(f, new AndroidPainter(plugin, null)); }

    // ------------------------------------------------------------------ drawing

    private static final Map<String, Bitmap> BACKGROUNDS = new HashMap<>();
    /** How many dialogs, previews and exports may still draw the form; see {@link #hold}. */
    private static int users;

    /**
     * Keeps the decoded form backgrounds, about 15 MB a side, until {@link #release}, so that a
     * dialog, its previews in either language and the export it starts decode each one once. With
     * the last release they go at once: nothing draws them any more, and waiting for the garbage
     * collector let a phone gather over 100 MB. Whatever draws the form has to hold.
     */
    static synchronized void hold() { users++; }

    static synchronized void release() {
        if (users > 0) users--;
        if (users == 0) recycleAll();
    }

    private static void recycleAll() {
        for (Bitmap b : BACKGROUNDS.values()) b.recycle();
        BACKGROUNDS.clear();
    }

    /** When the plugin stops; an export still being written gives them back itself. */
    static synchronized void clearCache() {
        if (users == 0) recycleAll();
    }

    private static synchronized Bitmap background(Context plugin, String side) {
        Bitmap b = BACKGROUNDS.get(side);
        if (b != null) return b;
        try (InputStream in = plugin.getAssets().open("dd1380/" + side + ".png")) {
            b = BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            throw new IllegalStateException("DD1380 background " + side + " missing", e);
        }
        if (b == null) throw new IllegalStateException("DD1380 background " + side + " could not be decoded");
        BACKGROUNDS.put(side, b);
        return b;
    }

    /** {@link Dd1380Sheet.Painter} on an Android canvas whose units are page points. */
    static final class AndroidPainter implements Dd1380Sheet.Painter {
        private final Context plugin;
        private final Canvas c;
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final RectF dst = new RectF();

        AndroidPainter(Context plugin, Canvas c) {
            this.plugin = plugin; this.c = c;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void background(String side, float x0, float y0, float x1, float y1) {
            dst.set(x0, y0, x1, y1);
            c.drawBitmap(Dd1380Export.background(plugin, side), null, dst, image);
        }

        @Override public void line(float x0, float y0, float x1, float y1, float w, int argb) {
            stroke.setStrokeWidth(w); stroke.setColor(argb);
            c.drawLine(x0, y0, x1, y1, stroke);
        }

        @Override public void outline(float[] xy, float w, int argb) {
            Path p = new Path();
            p.moveTo(xy[0], xy[1]);
            for (int k = 2; k < xy.length; k += 2) p.lineTo(xy[k], xy[k + 1]);
            p.close();
            stroke.setStrokeWidth(w); stroke.setColor(argb);
            c.drawPath(p, stroke);
        }

        private Paint font(float size, boolean bold) {
            text.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            text.setTextSize(size);
            return text;
        }

        @Override public void text(String s, float x, float baseline, float size, boolean bold, int argb) {
            Paint p = font(size, bold);
            p.setColor(argb);
            c.drawText(s, x, baseline, p);
        }

        @Override public float textWidth(String s, float size, boolean bold) { return font(size, bold).measureText(s); }
    }

    /** One page of the card area as a bitmap at {@code dpi}: the images and the preview. */
    static Bitmap bitmap(Context plugin, Dd1380Sheet sheet, int page, float dpi) {
        float[] crop = Dd1380Sheet.CROP;
        float k = dpi / 72f;
        Bitmap b = Bitmap.createBitmap(Math.round((crop[2] - crop[0]) * k), Math.round((crop[3] - crop[1]) * k), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(Color.WHITE);
        cv.scale(k, k);
        cv.translate(-crop[0], -crop[1]);
        sheet.draw(page, new AndroidPainter(plugin, cv));
        return b;
    }

    // ------------------------------------------------------------------ files

    /** atak/export/dd1380/ */
    static File folder() {
        File dir = FileSystemUtils.getItem("export/dd1380");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("cannot create " + dir);
        return dir;
    }

    /** DD1380-CAS-&lt;last 4 of uid&gt;-&lt;yyyyMMdd-HHmmss&gt;Z: never the name or the Battle Roster # (R3.1). */
    static String baseName(Casualty c, long now) {
        String uid = c.uid == null ? "" : c.uid.replaceAll("[^A-Za-z0-9]", "");
        String tail = uid.length() >= 4 ? uid.substring(uid.length() - 4) : uid;
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return "DD1380-CAS-" + tail.toUpperCase(Locale.US) + "-" + f.format(new Date(now)) + "Z";
    }

    /**
     * The base name itself, or with "-2", "-3"... when a file of an earlier export already starts
     * with it, so a second export in the same second never overwrites the first.
     */
    static String freeName(File dir, String base) {
        String name = base;
        for (int n = 2; taken(dir, name); n++) name = base + "-" + n;
        return name;
    }

    private static boolean taken(File dir, String name) {
        String[] files = dir.list();
        if (files == null) return false;
        for (String f : files) if (f.equals(name + ".pdf") || f.startsWith(name + "-front.") || f.startsWith(name + "-back.")) return true;
        return false;
    }

    /** Writes the files into {@code dir}; a PDF is one file, images one per page. */
    static List<File> write(Context plugin, Casualty c, Dd1380.Form f, Format fmt, boolean a4, File dir) throws Exception {
        hold();
        try { return writeHeld(plugin, c, f, fmt, a4, dir); } finally { release(); }
    }

    private static List<File> writeHeld(Context plugin, Casualty c, Dd1380.Form f, Format fmt, boolean a4, File dir) throws Exception {
        Dd1380Sheet sheet = sheet(plugin, f);
        String base = freeName(dir, baseName(c, System.currentTimeMillis()));
        List<File> out = new ArrayList<>();
        if (fmt == Format.PDF) {
            float w = a4 ? Dd1380Sheet.A4_W : Dd1380Sheet.LETTER_W, h = a4 ? Dd1380Sheet.A4_H : Dd1380Sheet.LETTER_H;
            File file = new File(dir, base + ".pdf");
            PdfDocument doc = new PdfDocument();
            try {
                for (int i = 0; i < sheet.pageCount(); i++) {
                    PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(Math.round(w), Math.round(h), i + 1).create());
                    Canvas cv = page.getCanvas();
                    cv.translate(Dd1380Sheet.offsetX(a4), 0f);
                    sheet.draw(i, new AndroidPainter(plugin, cv));
                    doc.finishPage(page);
                }
                try (OutputStream o = new java.io.BufferedOutputStream(new FileOutputStream(file), 1 << 16)) { doc.writeTo(o); }
            } finally {
                doc.close();
            }
            // Copied or searched text names 小, not the Kangxi radical Android's writer may name.
            // Stream file-to-file so the PDF is never held in memory multiple times.
            File plain = new File(dir, base + ".pdf.plain");
            try {
                if (io.github.vipersq.casualtykit.core.PdfText.plain(file, plain)) {
                    if (!plain.renameTo(file)) {
                        if (!(file.delete() && plain.renameTo(file))) {
                            if (!file.exists()) file = plain; else plain.delete();
                        }
                    }
                } else {
                    plain.delete();
                }
            } catch (Throwable ignored) {
                plain.delete();
            }
            out.add(file);
            return out;
        }
        for (int i = 0; i < sheet.pageCount(); i++) {
            String side = i == 0 ? "front" : i == 1 ? "back" : "cont" + (i - 1);
            File file = new File(dir, base + "-" + side + "." + fmt.ext);
            Bitmap b = bitmap(plugin, sheet, i, DPI);
            try (OutputStream o = new FileOutputStream(file)) {
                b.compress(fmt == Format.PNG ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, fmt == Format.PNG ? 100 : JPEG_QUALITY, o);
            } finally {
                b.recycle();
            }
            out.add(file);
        }
        return out;
    }

    // ------------------------------------------------------------------ share and send

    /** The Android share sheet with the files (R3.2), through ATAK's own file provider. */
    static void share(List<File> files, Format fmt, String subject) {
        Context atak = MapView.getMapView().getContext();
        Intent i;
        if (files.size() == 1) {
            i = new Intent(Intent.ACTION_SEND);
            i.putExtra(Intent.EXTRA_STREAM, FileProviderHelper.fromFile(atak, files.get(0)));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            ArrayList<Uri> uris = new ArrayList<>();
            for (File f : files) uris.add(FileProviderHelper.fromFile(atak, f));
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        i.setType(fmt.mime);
        i.putExtra(Intent.EXTRA_SUBJECT, subject);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(i, subject);
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        atak.startActivity(chooser);
    }

    /** Opens a saved file in a viewer app (R3.4). */
    static void open(File file, Format fmt) {
        Context atak = MapView.getMapView().getContext();
        Intent i = new Intent(Intent.ACTION_VIEW);
        FileProviderHelper.setDataAndType(atak, i, file, fmt.mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        atak.startActivity(i);
    }

    /**
     * A Mission Package with the files; ATAK asks for contacts or a TAK Server (R3.3). The contact
     * list comes up before the package is built, so cancelling it leaves no zip behind.
     */
    static boolean send(List<File> files, String name) {
        MissionPackageManifest m = MissionPackageApi.CreateTempManifest(name, true, false, null);
        for (File f : files) m.addFile(f, null);
        return MissionPackageApi.prepareSend(m, null, false);
    }
}
