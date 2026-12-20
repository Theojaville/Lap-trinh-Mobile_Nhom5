package com.prosumerchat.app.ui.common;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class VietnameseTelexEngineTest {

    private static String type(String keys) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keys.length(); i++) {
            char c = keys.charAt(i);
            if (!Character.isLetter(c)) {
                sb.append(c);
                continue;
            }
            int wordStart = sb.length();
            while (wordStart > 0 && Character.isLetter(sb.charAt(wordStart - 1))) {
                wordStart--;
            }
            String word = sb.substring(wordStart);
            String res = VietnameseTelexEngine.processKey(word, c);
            if (res != null) {
                sb.replace(wordStart, sb.length(), res);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    @Test
    public void testBasicVietnameseWords() {
        assertEquals("tiếng việt", type("tieengs vieetj"));
        assertEquals("xin chào", type("xin chaof"));
        assertEquals("được", type("dduwowcj"));
        assertEquals("được", type("dduocwj"));
        assertEquals("người", type("nguwowif"));
        assertEquals("người", type("nguoiwf"));
        assertEquals("nước", type("nuowcs"));
        assertEquals("hoà", type("hoaf"));
        assertEquals("thuỷ", type("thuyr"));
        assertEquals("quá", type("quas"));
        assertEquals("giá", type("gias"));
        assertEquals("bạn khoẻ không", type("banj khoer khoong"));
        assertEquals("trăng", type("trawng"));
        assertEquals("nhưng", type("nhuwng"));
    }

    @Test
    public void testUppercasePreservation() {
        assertEquals("Đà Nẵng", type("Ddaf Nawngx"));
        assertEquals("TIẾNG VIỆT", type("TIEENGS VIEETJ"));
        assertEquals("Ước", type("Uwowcs"));
        assertEquals("Ước", type("Wowcs"));
    }

    @Test
    public void testUndoAndToneRemoval() {
        assertEquals("aa", type("aaa"));
        assertEquals("dd", type("ddd"));
        assertEquals("as", type("ass"));
        assertEquals("ban", type("banfz"));
    }

    @Test
    public void testEnglishNonVietnameseOnsetsUntouched() {
        assertEquals("android", type("android"));
        assertEquals("firebase", type("firebase"));
        assertEquals("friends", type("friends"));
        assertEquals("scroll", type("scroll"));
    }
}
