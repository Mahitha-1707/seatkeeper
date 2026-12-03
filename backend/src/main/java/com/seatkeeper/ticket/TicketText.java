package com.seatkeeper.ticket;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.io.IOException;
import java.io.InputStream;
import java.lang.Character.UnicodeScript;
import java.text.Bidi;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.pdfbox.pdmodel.font.PDFont;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Text on the ticket in any of the bundled scripts. The built-in PDF fonts cover Western European
 * text only, so a line is split into runs: what those fonts can show stays ordinary PDF text, and
 * the rest (Indian scripts, Arabic and Urdu, Greek, Cyrillic, emoji and so on) is shaped with a
 * bundled Noto font and drawn as outlines. Shaping matters: Devanagari vowel signs move and
 * consonants join, so placing one glyph per character would misspell names.
 *
 * Fonts load on first use. If a server cannot load them, unsupported characters print as "?" and
 * the ticket still renders.
 */
final class TicketText {

    private static final Logger log = LoggerFactory.getLogger(TicketText.class);

    /** Fonts are laid out at this size and scaled, so hinting never distorts the outlines. */
    private static final float EM = 1000f;
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    /** The font for each script, loaded only when a name needs it. Licence: fonts/OFL.txt. */
    private static final Map<UnicodeScript, String> BY_SCRIPT = Map.of(
            UnicodeScript.DEVANAGARI, "NotoSansDevanagari",
            UnicodeScript.BENGALI, "NotoSansBengali",
            UnicodeScript.GURMUKHI, "NotoSansGurmukhi",
            UnicodeScript.GUJARATI, "NotoSansGujarati",
            UnicodeScript.ORIYA, "NotoSansOriya",
            UnicodeScript.TAMIL, "NotoSansTamil",
            UnicodeScript.TELUGU, "NotoSansTelugu",
            UnicodeScript.KANNADA, "NotoSansKannada",
            UnicodeScript.MALAYALAM, "NotoSansMalayalam",
            UnicodeScript.ARABIC, "NotoSansArabic");

    /** Latin, Greek and Cyrillic letters; emoji and symbols; then marks shared by Indian scripts. */
    private static final List<String> SHARED = List.of("NotoSans", "NotoEmoji", "NotoSansDevanagari");

    private static final Map<String, Optional<Font>> LOADED = new ConcurrentHashMap<>();

    private static final int ZWNJ = 0x200C;
    private static final int ZWJ = 0x200D;

    private TicketText() {
    }

    /** A stretch of text in one font, in visual (left to right) order. {@code glyphs} is null for PDF text. */
    record Run(String text, GlyphVector glyphs) {

        /** Width in units of the font size. */
        double width(PDFont font) throws IOException {
            return glyphs == null
                    ? font.getStringWidth(text) / 1000
                    : glyphs.getGlyphPosition(glyphs.getNumGlyphs()).getX() / EM;
        }

        /** The outline at {@link #unitsPerEm()} units per font size, with y pointing down. */
        Shape outline() {
            return glyphs.getOutline();
        }

        boolean emoji() {
            return glyphs != null && glyphs.getFont().getFamily(Locale.ROOT).contains("Emoji");
        }

        static float unitsPerEm() {
            return EM;
        }
    }

    private static Font font(String name) {
        return LOADED.computeIfAbsent(name, TicketText::load).orElse(null);
    }

    private static Optional<Font> load(String name) {
        try (InputStream in = TicketText.class.getResourceAsStream("/fonts/" + name + ".ttf")) {
            if (in == null) {
                throw new IOException("missing from the application");
            }
            Font font = Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(EM);
            // Lay something out now, so a server without text support fails here and not mid-ticket.
            font.layoutGlyphVector(FRC, new char[] {' '}, 0, 1, Font.LAYOUT_LEFT_TO_RIGHT).getOutline();
            return Optional.of(font);
        } catch (IOException | FontFormatException | RuntimeException | LinkageError | InternalError e) {
            log.warn("ticket_font_unavailable font={} cause={}", name, e.toString());
            return Optional.empty();
        }
    }

    /**
     * Text ready to lay out: one line, composed accents, no invisible control characters, and "?" in
     * place of anything no font can show.
     */
    static String clean(PDFont font, String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        Normalizer.normalize(value, Normalizer.Form.NFC).codePoints().forEach(cp -> {
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp) || Character.isISOControl(cp)) {
                sb.append(' ');
            } else if (isDropped(cp)) {
                return;
            } else if (encodes(font, cp) || fontFor(cp) != null) {
                sb.appendCodePoint(cp);
            } else if (!isJoining(cp)) {
                sb.append('?');
            }
        });
        return sb.toString();
    }

    /** Splits cleaned text into runs, in the order they are drawn from left to right. */
    static List<Run> runs(PDFont font, String cleaned) {
        if (cleaned.codePoints().allMatch(cp -> encodes(font, cp))) {
            return cleaned.isEmpty() ? List.of() : List.of(new Run(cleaned, null));
        }
        Bidi bidi = new Bidi(cleaned, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
        int[] cps = cleaned.codePoints().toArray();
        Font[] chosen = new Font[cps.length]; // null: the PDF font
        byte[] levels = new byte[cps.length];
        for (int i = 0, at = 0; i < cps.length; at += Character.charCount(cps[i]), i++) {
            levels[i] = (byte) bidi.getLevelAt(at);
            boolean rightToLeft = (levels[i] & 1) == 1;
            if (i > 0 && isJoining(cps[i])) {
                // Accents, vowel signs and joiners belong to the character before them.
                Font previous = chosen[i - 1];
                if (previous != null && previous.canDisplay(cps[i])) {
                    chosen[i] = previous;
                    continue;
                }
                chosen[i] = fontFor(cps[i]);
                if (previous == null && chosen[i] != null && chosen[i].canDisplay(cps[i - 1])) {
                    chosen[i - 1] = chosen[i];
                }
            } else if (rightToLeft || !encodes(font, cps[i])) {
                // Right-to-left runs stay in one shaped font so brackets mirror and letters join.
                Font previous = i > 0 && levels[i] == levels[i - 1] ? chosen[i - 1] : null;
                chosen[i] = previous != null && previous.canDisplay(cps[i]) ? previous : fontFor(cps[i]);
            }
        }

        List<Run> runs = new ArrayList<>();
        List<Byte> runLevels = new ArrayList<>();
        for (int start = 0; start < cps.length; ) {
            int end = start + 1;
            while (end < cps.length && chosen[end] == chosen[start] && levels[end] == levels[start]) {
                end++;
            }
            String text = new String(cps, start, end - start);
            GlyphVector glyphs = null;
            if (chosen[start] != null) {
                char[] chars = text.toCharArray();
                glyphs = chosen[start].layoutGlyphVector(FRC, chars, 0, chars.length,
                        (levels[start] & 1) == 1 ? Font.LAYOUT_RIGHT_TO_LEFT : Font.LAYOUT_LEFT_TO_RIGHT);
            }
            runs.add(new Run(text, glyphs));
            runLevels.add(levels[start]);
            start = end;
        }
        Run[] visual = runs.toArray(Run[]::new);
        byte[] order = new byte[visual.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = runLevels.get(i);
        }
        Bidi.reorderVisually(order, 0, visual, 0, visual.length);
        return List.of(visual);
    }

    private static Font fontFor(int cp) {
        String own = BY_SCRIPT.get(UnicodeScript.of(cp));
        for (String name : own == null ? SHARED : List.of(own)) {
            Font font = font(name);
            if (font != null && font.canDisplay(cp)) {
                return font;
            }
        }
        return null;
    }

    private static boolean encodes(PDFont font, int cp) {
        try {
            font.encode(Character.toString(cp));
            return true;
        } catch (IllegalArgumentException | IOException unsupported) {
            return false;
        }
    }

    /** Characters that attach to the one before them. */
    private static boolean isJoining(int cp) {
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK || cp == ZWJ || cp == ZWNJ;
    }

    /** Invisible direction and formatting controls, and emoji colour selectors. */
    private static boolean isDropped(int cp) {
        return (Character.getType(cp) == Character.FORMAT && cp != ZWJ && cp != ZWNJ)
                || (cp >= 0xFE00 && cp <= 0xFE0F);
    }
}
