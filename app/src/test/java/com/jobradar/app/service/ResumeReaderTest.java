package com.jobradar.app.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResumeReaderTest {

    private static final List<String> RESUME = List.of(
            "Alex Smith - Backend Developer",
            "Summary: Backend developer with 3 years of Java and Spring Boot, looking for remote roles.",
            "Experience: Acme Ltd, 2023 to now. Built payment APIs with Java 21, Spring Boot and Postgres.",
            "Skills: Java, Spring Boot, SQL, Docker, AWS");

    private final ResumeReader reader = new ResumeReader();

    @Test
    void readsPdf() throws Exception {
        String text = reader.read("cv.pdf", pdf(RESUME));
        assertTrue(text.contains("Alex Smith"), text);
        assertTrue(text.contains("Spring Boot, SQL, Docker"), text);
    }

    @Test
    void readsDocx() throws Exception {
        String text = reader.read("cv.docx", docx(RESUME));
        assertTrue(text.contains("Alex Smith"), text);
        assertTrue(text.contains("Built payment APIs"), text);
    }

    @Test
    void goesByContentNotFileName() throws Exception {
        String text = reader.read("cv.doc", pdf(RESUME));   // a PDF with the wrong extension still reads
        assertTrue(text.contains("Alex Smith"), text);
    }

    @Test
    void refusesOtherFiles() {
        var e = assertThrows(ResumeReader.UnreadableResumeException.class,
                () -> reader.read("photo.png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3}));
        assertTrue(e.getMessage().contains("\"photo.png\" isn't a PDF or Word document"), e.getMessage());
        assertThrows(ResumeReader.UnreadableResumeException.class,
                () -> reader.read("notes.txt", "plain text".getBytes(StandardCharsets.UTF_8)));
        assertThrows(ResumeReader.UnreadableResumeException.class, () -> reader.read("empty.pdf", new byte[0]));
    }

    @Test
    void refusesDocumentsWithoutText() throws Exception {
        var e = assertThrows(ResumeReader.UnreadableResumeException.class, () -> reader.read("scan.pdf", pdf(List.of())));
        assertTrue(e.getMessage().contains("scan"), e.getMessage());
    }

    @Test
    void refusesDamagedFiles() {
        byte[] broken = "%PDF-1.7 not really a pdf".getBytes(StandardCharsets.US_ASCII);
        var e = assertThrows(ResumeReader.UnreadableResumeException.class, () -> reader.read("cv.pdf", broken));
        assertTrue(e.getMessage().contains("couldn't be opened"), e.getMessage());
    }

    @Test
    void capsLongResumes() throws Exception {
        String line = "Java Spring Boot Postgres Docker Kubernetes AWS ".repeat(10);
        String text = reader.read("long.docx", docx(java.util.Collections.nCopies(60, line)));
        assertEquals(ResumeReader.MAX_CHARS, text.length(), "capped");
    }

    @Test
    void tidiesWhitespace() {
        assertEquals("a b\nc\n\nd", ResumeReader.tidy("a \t b\r\n  c\n\n\n\n d\u0000"));
    }

    @Test
    void keepsSpaceWhenFontDoesNotMapItsSpaceGlyph() {
        // Some heading fonts give the space glyph an unmapped code, which PDFBox returns as a control character.
        assertEquals("IBE ALFRED NWACHUKWU", ResumeReader.tidy("IBE\u0003ALFRED NWACHUKWU"));
    }

    @Test
    void splitsWordsSetWithANarrowGapAndNoSpace() throws Exception {
        // A big bold name heading, each word placed on its own with a gap of 0.1 em and no space character.
        String text = reader.read("cv.pdf", pdfWithHeading(List.of("IBE", "ALFRED", "NWACHUKWU"), 0.1f, 0));
        assertTrue(text.startsWith("IBE ALFRED NWACHUKWU\n"), text);
    }

    @Test
    void keepsLetterSpacedHeadingsWhole() throws Exception {
        String text = reader.read("cv.pdf", pdfWithHeading(List.of("EXPERIENCE"), 0, 2));
        assertTrue(text.startsWith("EXPERIENCE\n"), text);
    }

    /** A 24pt bold heading made of words drawn separately, gapEm apart, with letter spacing tc; then the resume. */
    private static byte[] pdfWithHeading(List<String> words, float gapEm, float tc) throws IOException {
        PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        float size = 24;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                content.beginText();
                content.setFont(bold, size);
                content.setCharacterSpacing(tc);
                content.newLineAtOffset(40, 760);
                float x = 0;
                for (String word : words) {
                    content.showText(word);
                    float advance = bold.getStringWidth(word) / 1000 * size + word.length() * tc + gapEm * size;
                    content.newLineAtOffset(advance, 0);
                    x += advance;
                }
                content.setCharacterSpacing(0);
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                content.newLineAtOffset(-x, -30);
                for (String line : RESUME) {
                    content.showText(line);
                    content.newLineAtOffset(0, -16);
                }
                content.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] pdf(List<String> lines) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                content.newLineAtOffset(40, 740);
                for (String line : lines) {
                    content.showText(line);
                    content.newLineAtOffset(0, -16);
                }
                content.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] docx(List<String> lines) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String line : lines) {
                doc.createParagraph().createRun().setText(line);
            }
            doc.write(out);
            return out.toByteArray();
        }
    }
}
