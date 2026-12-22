package io.github.vipersq.casualtykit.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ZhuyinTest {
    private static final String NI = "\u310B\u3127\u02C7";

    @Test void symbolsBeingComposedAreLeftOut() {
        assertEquals("AB\u4F60C", Zhuyin.withoutComposing("AB\u4F60" + NI + "C", 3, 6));
        assertEquals("", Zhuyin.withoutComposing(NI, 0, 3));
    }

    @Test void anEnglishWordBeingComposedStays() { assertEquals("one two", Zhuyin.withoutComposing("one two", 4, 7)); }

    @Test void symbolsTypedOnPurposeStay() {
        assertEquals(NI, Zhuyin.withoutComposing(NI, -1, -1));
        assertEquals(NI + "ab", Zhuyin.withoutComposing(NI + "ab", 3, 5));
    }

    @Test void aSpanOutsideTheTextIsHarmless() {
        assertEquals("ab", Zhuyin.withoutComposing("ab", 5, 9));
        assertEquals("a", Zhuyin.withoutComposing("a\u310B", 9, 1));
    }
}
