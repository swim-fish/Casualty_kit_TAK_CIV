package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RadialMenuXmlTest {
    static final String ICON = "base64://aWNvbg==", ACTION = "base64://YWN0aW9u";

    /** ATAK 5.8's menus/b-m-p-s-m.xml, shortened to its shape: nine buttons of 40 degrees. */
    static String stock(int buttons, String rootAttrs) {
        StringBuilder s = new StringBuilder("<menu" + rootAttrs + ">\n\n");
        s.append("    <button angle='-90'\n            icon='icons/delete.png'\n"
                + "            onClick='actions/remove.xml'\n            disabled='!{${removable}}' />\n\n");
        for (int i = 1; i < buttons; i++) s.append("    <button icon='icons/b").append(i).append(".png'\n"
                + "            onClick='actions/b").append(i).append(".xml'/>\n\n");
        return s.append("</menu>\n").toString();
    }

    static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) n++;
        return n;
    }

    @Test
    void addsTheButtonLastAndKeepsTheRest() {
        String in = stock(9, " buttonRadius='65' buttonSpan='40' buttonWidth='90' buttonBg='bgs/button.xml'");
        String out = RadialMenuXml.withButton(in, ICON, ACTION);
        assertNotNull(out);
        assertEquals(10, count(out, "<button"));
        int ours = out.indexOf("icon='" + ICON + "'");
        assertTrue(ours > out.indexOf("icons/b8.png") && ours < out.indexOf("</menu>"), out);
        assertTrue(out.contains("onClick='" + ACTION + "'"), out);
        // ATAK's placeholders and the other attributes are left as they were.
        assertTrue(out.contains("disabled='!{${removable}}'"), out);
        assertTrue(out.startsWith("<menu buttonRadius='65' buttonSpan='36.0' buttonWidth='90' buttonBg='bgs/button.xml'>"), out);
        assertTrue(out.endsWith("</menu>\n"), out);
    }

    @Test
    void nineLineMenuGetsASixthButton() {
        // ATAK 5.8's menus/damaged_friendly.xml, the menu of 9-line markers: five buttons of 72 degrees.
        String in = stock(5, " buttonRadius='65' buttonSpan='72' buttonWidth='90' buttonBg='bgs/button.xml'");
        String out = RadialMenuXml.withButton(in, ICON, ACTION);
        assertEquals(6, count(out, "<button"));
        assertTrue(out.startsWith("<menu buttonRadius='65' buttonSpan='60.0' buttonWidth='90'"), out);
    }

    @Test
    void spanKeptWhenTheButtonsStillFit() {
        String out = RadialMenuXml.withButton(stock(5, " buttonSpan=\"40\""), ICON, ACTION);
        assertTrue(out.startsWith("<menu buttonSpan=\"40\">"), out);
    }

    @Test
    void spanAddedWhenTheMenuHasNone() {
        // Without buttonSpan ATAK uses 40 degrees: nine plus one no longer fit.
        String out = RadialMenuXml.withButton(stock(9, ""), ICON, ACTION);
        assertTrue(out.startsWith("<menu buttonSpan='36.0'>"), out);
    }

    @Test
    void prologAndCommentsAreHandled() {
        String in = "<?xml version='1.0' encoding='UTF-8'?>\n<!-- a <button> in a comment -->\n" + stock(2, " buttonSpan='40'");
        String out = RadialMenuXml.withButton(in, ICON, ACTION);
        assertNotNull(out);
        assertTrue(out.matches("(?s)<\\?xml version='1.0' encoding='UTF-8'\\?>\\s*<menu buttonSpan='40'>.*"), out);
        assertEquals(3, count(out, "<button"));
        assertFalse(out.contains("<!--"), out);
    }

    @Test
    void valuesAreEscaped() {
        String out = RadialMenuXml.withButton(stock(1, ""), "a'b<c", "x&y\"z");
        assertTrue(out.contains("icon='a&apos;b&lt;c'"), out);
        assertTrue(out.contains("onClick='x&amp;y&quot;z'"), out);
    }

    @Test
    void refusesWhatIsNotAPlainMenu() {
        String ok = stock(2, "");
        assertNull(RadialMenuXml.withButton("<!DOCTYPE menu [<!ENTITY a 'b'>]>" + ok, ICON, ACTION));
        assertNull(RadialMenuXml.withButton(ok.replace("</menu>", "<![CDATA[x]]></menu>"), ICON, ACTION));
        assertNull(RadialMenuXml.withButton("<menus>" + ok + "</menus>", ICON, ACTION));
        assertNull(RadialMenuXml.withButton("<menuitem/>", ICON, ACTION));
        assertNull(RadialMenuXml.withButton("<menu/>", ICON, ACTION));
        assertNull(RadialMenuXml.withButton(ok.replace("</menu>", ""), ICON, ACTION));
        assertNull(RadialMenuXml.withButton(ok + "<button/>", ICON, ACTION));
        assertNull(RadialMenuXml.withButton(ok.replace("<menu>", "<menu buttonSpan='wide'>"), ICON, ACTION));
        assertNull(RadialMenuXml.withButton(ok + "<!-- open", ICON, ACTION));
        assertNull(RadialMenuXml.withButton(ok, "", ACTION));
        assertNull(RadialMenuXml.withButton(ok, ICON, null));
        assertNull(RadialMenuXml.withButton(null, ICON, ACTION));
        StringBuilder big = new StringBuilder(ok);
        while (big.length() <= RadialMenuXml.MAX_LENGTH) big.insert(6, "    ");
        assertNull(RadialMenuXml.withButton(big.toString(), ICON, ACTION));
    }
}
