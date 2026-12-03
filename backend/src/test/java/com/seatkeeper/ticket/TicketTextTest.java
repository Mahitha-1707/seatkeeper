package com.seatkeeper.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;

import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

/** Ticket text outside Western European languages is kept, shaped and measured, not printed as "?". */
class TicketTextTest {

    private final PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

    private double width(String text) throws IOException {
        double total = 0;
        for (TicketText.Run run : TicketText.runs(font, TicketText.clean(font, text))) {
            total += run.width(font);
        }
        return total;
    }

    @Test
    void everyBundledScriptIsKept() {
        for (String name : List.of("हिन्दी काव्य।", "রবীন্দ্র সদন", "ਗੁਰੂ ਨਾਨਕ", "ગુજરાતી", "ଓଡ଼ିଆ", "சுப்பிரமணியன்",
                "తెలుగు సంస్కృతి", "ಕನ್ನಡ ರಾಜ್ಯೋತ್ಸವ", "തൃശ്ശൂർ", "مشاعرہ اردو", "Łukasz Şahin", "Πάρτι", "Вечер", "Đà Nẵng", "Party 🎉")) {
            assertThat(TicketText.clean(font, name)).as(name).doesNotContain("?");
            assertThat(TicketText.runs(font, TicketText.clean(font, name))).as(name).anyMatch(r -> r.glyphs() != null);
        }
        // Not bundled: still a ticket, with "?" for those characters.
        assertThat(TicketText.clean(font, "漢字 café")).isEqualTo("?? café");
    }

    @Test
    void lettersJoinInsteadOfStandingSideBySide() throws IOException {
        // The conjunct is one shape, narrower than its two letters next to each other.
        assertThat(width("क्ष")).isLessThan(width("क") + width("ष"));
        assertThat(width("لا")).isLessThan(width("ل") + width("ا"));
    }

    @Test
    void westernTextStaysSelectableAndMixedLinesKeepTheirOrder() {
        assertThat(TicketText.runs(font, "Café night")).singleElement().satisfies(r -> assertThat(r.glyphs()).isNull());
        List<TicketText.Run> mixed = TicketText.runs(font, "Type काव्य 2026");
        assertThat(mixed).extracting(TicketText.Run::text).containsExactly("Type ", "काव्य", " 2026");
        assertThat(mixed.get(0).glyphs()).isNull();
        assertThat(mixed.get(1).glyphs()).isNotNull();
        // Urdu reads right to left, so its first word is drawn last.
        List<TicketText.Run> urdu = TicketText.runs(font, "اردو Town Hall");
        assertThat(urdu.get(0).text()).isEqualTo("Town Hall");
        assertThat(urdu.get(urdu.size() - 1).text()).contains("اردو");
    }

    @Test
    void invisibleControlsAreRemoved() {
        assertThat(TicketText.clean(font, "Open‮ day\u0007\n⁦x")).isEqualTo("Open day  x");
        assertThat(TicketText.clean(font, null)).isEmpty();
    }
}
