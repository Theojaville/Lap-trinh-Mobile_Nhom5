package com.prosumerchat.app.ui.common;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure Java Vietnamese Telex composition engine for external/hardware keyboards
 * (e.g., Android Emulator PC keyboard or USB/Bluetooth keyboards without a Vietnamese hardware IME).
 *
 * Supports:
 * - Diacritics: aa->â, aw->ă, ee->ê, oo->ô, ow->ơ, uw->ư, dd->đ, uow/uo+w->ươ, standalone w->ư
 * - Tones: s (sắc), f (huyền), r (hỏi), x (ngã), j (nặng), z (remove tone)
 * - Standard Vietnamese tone placement (including qu-, gi-, ươ, diphthongs, triphthongs)
 * - Double-key undo (aaa->aa, ass->as, ddd->dd, aww->aw, etc.)
 * - Uppercase preservation & Vietnamese syllable validation to avoid mangling English words
 */
public final class VietnameseTelexEngine {

    private static final int TONE_NONE = 0;
    private static final int TONE_SAC = 1;    // s
    private static final int TONE_HUYEN = 2;  // f
    private static final int TONE_HOI = 3;    // r
    private static final int TONE_NGA = 4;    // x
    private static final int TONE_NANG = 5;   // j

    // Vowel families: [base, sắc, huyền, hỏi, ngã, nặng]
    private static final char[][] VOWEL_TABLE = {
            {'a', 'á', 'à', 'ả', 'ã', 'ạ'},
            {'ă', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ'},
            {'â', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ'},
            {'e', 'é', 'è', 'ẻ', 'ẽ', 'ẹ'},
            {'ê', 'ế', 'ề', 'ể', 'ễ', 'ệ'},
            {'i', 'í', 'ì', 'ỉ', 'ĩ', 'ị'},
            {'o', 'ó', 'ò', 'ỏ', 'õ', 'ọ'},
            {'ô', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ'},
            {'ơ', 'ớ', 'ờ', 'ở', 'ỡ', 'ợ'},
            {'u', 'ú', 'ù', 'ủ', 'ũ', 'ụ'},
            {'ư', 'ứ', 'ừ', 'ử', 'ữ', 'ự'},
            {'y', 'ý', 'ỳ', 'ỷ', 'ỹ', 'ỵ'}
    };

    private static final Map<Character, int[]> CHAR_TO_VOWEL_INFO = new HashMap<>();

    private static final Set<String> VALID_ONSETS = new HashSet<>(Arrays.asList(
            "", "b", "c", "ch", "d", "đ", "g", "gh", "gi", "h",
            "k", "kh", "l", "m", "n", "ng", "ngh", "nh", "p", "ph",
            "qu", "r", "s", "t", "th", "tr", "v", "x"
    ));

    private static final Set<String> VALID_CODAS = new HashSet<>(Arrays.asList(
            "", "c", "ch", "m", "n", "ng", "nh", "p", "t"
    ));

    static {
        for (int row = 0; row < VOWEL_TABLE.length; row++) {
            for (int tone = 0; tone < 6; tone++) {
                char lower = VOWEL_TABLE[row][tone];
                char upper = Character.toUpperCase(lower);
                CHAR_TO_VOWEL_INFO.put(lower, new int[]{row, tone, 0});
                CHAR_TO_VOWEL_INFO.put(upper, new int[]{row, tone, 1});
            }
        }
    }

    private VietnameseTelexEngine() {
    }

    /**
     * Attempts to apply a single Telex key to the current word immediately before the cursor.
     *
     * @param word the contiguous word of letters immediately before the cursor (may be empty)
     * @param key  the ASCII letter typed on the external keyboard
     * @return the transformed word if a Telex rule applied, or {@code null} to let the raw key be inserted
     */
    @Nullable
    public static String processKey(@NonNull String word, char key) {
        if (!isAsciiLetter(key)) {
            return null;
        }
        char lowerKey = Character.toLowerCase(key);
        boolean keyUpper = Character.isUpperCase(key);

        // Standalone 'w' -> 'ư' (when word is empty or ends with a valid Vietnamese onset)
        if (lowerKey == 'w' && isOnlyValidOnset(word)) {
            return word + (keyUpper ? 'Ư' : 'ư');
        }

        if (word.isEmpty()) {
            return null;
        }

        // Only process words made purely of Vietnamese letters
        if (!isVietnameseLettersOnly(word)) {
            return null;
        }

        // 1. Handle dd -> đ (and undo đ + d -> dd)
        if (lowerKey == 'd') {
            return handleKeyD(word, key);
        }

        // Validate syllable structure (onset + vowels + coda) for vowel/tone rules
        Syllable syl = parseSyllable(word);
        if (syl == null || syl.vowelStart < 0) {
            return null;
        }

        // 2. Vowel shape keys: a (aa->â), e (ee->ê), o (oo->ô), w (aw->ă, ow->ơ, uw->ư, uo+w->ươ)
        if (lowerKey == 'a' || lowerKey == 'e' || lowerKey == 'o') {
            String res = handleCircumflexKey(word, syl, lowerKey, key);
            if (res != null) {
                return res;
            }
        }
        if (lowerKey == 'w') {
            String res = handleKeyW(word, syl, key);
            if (res != null) {
                return res;
            }
        }

        // 3. Tone keys: s, f, r, x, j, z
        int tone = keyToTone(lowerKey);
        if (tone >= 0) {
            return handleToneKey(word, syl, tone, key);
        }

        return null;
    }

    @Nullable
    private static String handleKeyD(@NonNull String word, char rawKey) {
        char first = word.charAt(0);
        char firstLower = Character.toLowerCase(first);
        if (firstLower == 'd') {
            // Only transform if word starts with 'd' and has a valid Vietnamese rest (or just "d")
            if (word.length() == 1 || parseSyllable(word) != null) {
                char replacement = Character.isUpperCase(first) ? 'Đ' : 'đ';
                return replacement + word.substring(1);
            }
        } else if (firstLower == 'đ') {
            // Undo: đ... + d -> d... + d (only if user types d right after đ or at end of syllable)
            char replacement = Character.isUpperCase(first) ? 'D' : 'd';
            return replacement + word.substring(1) + rawKey;
        }
        return null;
    }

    @Nullable
    private static String handleCircumflexKey(@NonNull String word,
                                              @NonNull Syllable syl,
                                              char lowerKey,
                                              char rawKey) {
        int baseRow;
        int circumflexRow;
        if (lowerKey == 'a') {
            baseRow = 0;       // a
            circumflexRow = 2; // â
        } else if (lowerKey == 'e') {
            baseRow = 3;       // e
            circumflexRow = 4; // ê
        } else {
            baseRow = 6;       // o
            circumflexRow = 7; // ô
        }

        char[] chars = word.toCharArray();
        // Look inside vowel nucleus for baseRow -> circumflexRow, or circumflexRow -> undo
        for (int i = syl.vowelStart; i < syl.vowelEnd; i++) {
            int[] info = CHAR_TO_VOWEL_INFO.get(chars[i]);
            if (info == null) {
                continue;
            }
            if (info[0] == baseRow) {
                chars[i] = getVowel(circumflexRow, info[1], info[2] == 1);
                return renormalizeTone(new String(chars));
            }
            if (info[0] == circumflexRow) {
                // Undo circumflex and append raw key (e.g. â + a -> aa)
                chars[i] = getVowel(baseRow, info[1], info[2] == 1);
                return new String(chars) + rawKey;
            }
        }
        return null;
    }

    @Nullable
    private static String handleKeyW(@NonNull String word, @NonNull Syllable syl, char rawKey) {
        char[] chars = word.toCharArray();

        // Special case: uo / ưo / uơ -> ươ (e.g. duoc + w -> dươc, duowc -> dươc)
        for (int i = syl.vowelStart; i < syl.vowelEnd - 1; i++) {
            int[] first = CHAR_TO_VOWEL_INFO.get(chars[i]);
            int[] second = CHAR_TO_VOWEL_INFO.get(chars[i + 1]);
            if (first == null || second == null) {
                continue;
            }
            boolean isU = (first[0] == 9 || first[0] == 10);  // u or ư
            boolean isO = (second[0] == 6 || second[0] == 8); // o or ơ
            if (isU && isO) {
                if (first[0] == 10 && second[0] == 8) {
                    // Undo ươ + w -> uo + w
                    chars[i] = getVowel(9, first[1], first[2] == 1);
                    chars[i + 1] = getVowel(6, second[1], second[2] == 1);
                    return new String(chars) + rawKey;
                }
                // Transform to ươ, preserving tone on whichever carried it
                int carriedTone = first[1] != TONE_NONE ? first[1] : second[1];
                chars[i] = getVowel(10, TONE_NONE, first[2] == 1);
                chars[i + 1] = getVowel(8, carriedTone, second[2] == 1);
                return new String(chars);
            }
        }

        // Check single vowel: a->ă, o->ơ, u->ư (and reverse undo)
        for (int i = syl.vowelEnd - 1; i >= syl.vowelStart; i--) {
            int[] info = CHAR_TO_VOWEL_INFO.get(chars[i]);
            if (info == null) {
                continue;
            }
            int row = info[0];
            if (row == 0) { // a -> ă
                chars[i] = getVowel(1, info[1], info[2] == 1);
                return renormalizeTone(new String(chars));
            }
            if (row == 1) { // ă -> a + w (undo)
                chars[i] = getVowel(0, info[1], info[2] == 1);
                return new String(chars) + rawKey;
            }
            if (row == 6) { // o -> ơ
                chars[i] = getVowel(8, info[1], info[2] == 1);
                return renormalizeTone(new String(chars));
            }
            if (row == 8) { // ơ -> o + w (undo)
                chars[i] = getVowel(6, info[1], info[2] == 1);
                return new String(chars) + rawKey;
            }
            if (row == 9) { // u -> ư
                chars[i] = getVowel(10, info[1], info[2] == 1);
                return renormalizeTone(new String(chars));
            }
            if (row == 10) { // ư -> u + w (undo)
                chars[i] = getVowel(9, info[1], info[2] == 1);
                return new String(chars) + rawKey;
            }
        }
        return null;
    }

    @Nullable
    private static String handleToneKey(@NonNull String word,
                                        @NonNull Syllable syl,
                                        int targetTone,
                                        char rawKey) {
        char[] chars = word.toCharArray();

        // Find existing tone in syllable (including onset gi/qu edge case)
        int existingTone = TONE_NONE;
        int existingToneIdx = -1;
        for (int i = 0; i < chars.length; i++) {
            int[] info = CHAR_TO_VOWEL_INFO.get(chars[i]);
            if (info != null && info[1] != TONE_NONE) {
                existingTone = info[1];
                existingToneIdx = i;
                break;
            }
        }

        // 'z' removes existing tone; if no tone exists, let raw 'z' pass through
        if (targetTone == TONE_NONE) {
            if (existingTone == TONE_NONE) {
                return null;
            }
            int[] info = CHAR_TO_VOWEL_INFO.get(chars[existingToneIdx]);
            if (info != null) {
                chars[existingToneIdx] = getVowel(info[0], TONE_NONE, info[2] == 1);
            }
            return new String(chars);
        }

        // Pressing the SAME tone key again removes tone and appends raw key (undo: á + s -> as)
        if (existingTone == targetTone && existingToneIdx >= 0) {
            int[] info = CHAR_TO_VOWEL_INFO.get(chars[existingToneIdx]);
            if (info != null) {
                chars[existingToneIdx] = getVowel(info[0], TONE_NONE, info[2] == 1);
            }
            return new String(chars) + rawKey;
        }

        // Strip any previous tone first
        if (existingToneIdx >= 0) {
            int[] info = CHAR_TO_VOWEL_INFO.get(chars[existingToneIdx]);
            if (info != null) {
                chars[existingToneIdx] = getVowel(info[0], TONE_NONE, info[2] == 1);
            }
        }

        int toneTargetIdx = chooseToneIndex(chars, syl);
        if (toneTargetIdx < 0) {
            return null;
        }
        int[] targetInfo = CHAR_TO_VOWEL_INFO.get(chars[toneTargetIdx]);
        if (targetInfo == null) {
            return null;
        }
        chars[toneTargetIdx] = getVowel(targetInfo[0], targetTone, targetInfo[2] == 1);
        return new String(chars);
    }

    /**
     * Re-places an existing tone mark onto the proper vowel after a vowel shape change (e.g. tiengs -> tiếng).
     */
    @NonNull
    private static String renormalizeTone(@NonNull String word) {
        Syllable syl = parseSyllable(word);
        if (syl == null || syl.vowelStart < 0) {
            return word;
        }
        char[] chars = word.toCharArray();
        int existingTone = TONE_NONE;
        int existingIdx = -1;
        for (int i = 0; i < chars.length; i++) {
            int[] info = CHAR_TO_VOWEL_INFO.get(chars[i]);
            if (info != null && info[1] != TONE_NONE) {
                existingTone = info[1];
                existingIdx = i;
                break;
            }
        }
        if (existingTone == TONE_NONE) {
            return word;
        }
        int targetIdx = chooseToneIndex(chars, syl);
        if (targetIdx < 0 || targetIdx == existingIdx) {
            return word;
        }
        int[] oldInfo = CHAR_TO_VOWEL_INFO.get(chars[existingIdx]);
        int[] newInfo = CHAR_TO_VOWEL_INFO.get(chars[targetIdx]);
        if (oldInfo == null || newInfo == null) {
            return word;
        }
        chars[existingIdx] = getVowel(oldInfo[0], TONE_NONE, oldInfo[2] == 1);
        chars[targetIdx] = getVowel(newInfo[0], existingTone, newInfo[2] == 1);
        return new String(chars);
    }

    private static int chooseToneIndex(@NonNull char[] chars, @NonNull Syllable syl) {
        int count = syl.vowelEnd - syl.vowelStart;
        if (count <= 0) {
            return -1;
        }
        if (count == 1) {
            return syl.vowelStart;
        }

        // Priority 1: ê (4), ơ (8) take precedence in diphthongs/triphthongs like ươ, iê, yê, uô
        for (int i = syl.vowelStart; i < syl.vowelEnd; i++) {
            int[] info = CHAR_TO_VOWEL_INFO.get(chars[i]);
            if (info != null && (info[0] == 4 || info[0] == 8)) {
                return i;
            }
        }
        // Priority 2: any modified vowel (ă=1, â=2, ô=7, ư=10)
        for (int i = syl.vowelStart; i < syl.vowelEnd; i++) {
            int[] info = CHAR_TO_VOWEL_INFO.get(chars[i]);
            if (info != null && (info[0] == 1 || info[0] == 2 || info[0] == 7 || info[0] == 10)) {
                return i;
            }
        }

        // Priority 3: 3-vowel cluster -> middle vowel (oai, uye, ieu, yeu, uoi, ...)
        if (count >= 3) {
            return syl.vowelStart + 1;
        }

        // Priority 4: 2-vowel cluster
        boolean hasCoda = syl.vowelEnd < chars.length;
        if (hasCoda) {
            return syl.vowelStart + 1;
        }
        // Open syllable 2-vowel cluster: oa, oe, uy -> 2nd vowel; others (ai, ao, au, ay, ia, ua, oi, ui...) -> 1st vowel
        int[] v1 = CHAR_TO_VOWEL_INFO.get(chars[syl.vowelStart]);
        int[] v2 = CHAR_TO_VOWEL_INFO.get(chars[syl.vowelStart + 1]);
        if (v1 != null && v2 != null) {
            boolean isOaOe = (v1[0] == 6) && (v2[0] == 0 || v2[0] == 3); // oa, oe
            boolean isUy = (v1[0] == 9) && (v2[0] == 11);                // uy
            if (isOaOe || isUy) {
                return syl.vowelStart + 1;
            }
        }
        return syl.vowelStart;
    }

    @Nullable
    private static Syllable parseSyllable(@NonNull String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        int len = lower.length();
        int idx = 0;

        // Special onset: "qu" followed by another vowel -> treat "qu" as onset
        if (len >= 3 && lower.startsWith("qu") && isVowel(lower.charAt(2))) {
            idx = 2;
        } else if (len >= 3 && lower.startsWith("gi") && isVowel(lower.charAt(2))) {
            // Special onset: "gi" followed by another vowel -> treat "gi" as onset
            idx = 2;
        } else {
            while (idx < len && !isVowel(lower.charAt(idx))) {
                idx++;
            }
        }

        String onset = lower.substring(0, idx);
        if (!VALID_ONSETS.contains(onset)) {
            return null;
        }

        int vowelStart = idx;
        while (idx < len && isVowel(lower.charAt(idx))) {
            idx++;
        }
        int vowelEnd = idx;
        if (vowelEnd == vowelStart || (vowelEnd - vowelStart) > 3) {
            return null;
        }

        String coda = lower.substring(vowelEnd);
        if (!VALID_CODAS.contains(coda)) {
            return null;
        }
        return new Syllable(vowelStart, vowelEnd);
    }

    private static boolean isOnlyValidOnset(@NonNull String word) {
        if (word.isEmpty()) {
            return true;
        }
        String lower = word.toLowerCase(Locale.ROOT);
        return VALID_ONSETS.contains(lower);
    }

    private static boolean isVietnameseLettersOnly(@NonNull String word) {
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (!Character.isLetter(c)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isVowel(char c) {
        return CHAR_TO_VOWEL_INFO.containsKey(c);
    }

    private static char getVowel(int row, int tone, boolean uppercase) {
        char base = VOWEL_TABLE[row][tone];
        return uppercase ? Character.toUpperCase(base) : base;
    }

    private static int keyToTone(char lowerKey) {
        switch (lowerKey) {
            case 's':
                return TONE_SAC;
            case 'f':
                return TONE_HUYEN;
            case 'r':
                return TONE_HOI;
            case 'x':
                return TONE_NGA;
            case 'j':
                return TONE_NANG;
            case 'z':
                return TONE_NONE;
            default:
                return -1;
        }
    }

    private static final class Syllable {
        final int vowelStart;
        final int vowelEnd;

        Syllable(int vowelStart, int vowelEnd) {
            this.vowelStart = vowelStart;
            this.vowelEnd = vowelEnd;
        }
    }
}
