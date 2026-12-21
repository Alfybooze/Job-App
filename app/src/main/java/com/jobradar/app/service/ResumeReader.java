package com.jobradar.app.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Pulls the plain text out of an uploaded resume, so the AI can score matches against it. Reads PDF, Word
 * (.docx) and old Word (.doc). The format is decided from the file's first bytes, not its name, so a renamed
 * file is still read correctly and anything else is refused.
 */
@Service
public class ResumeReader {

    /** Largest upload accepted; spring.servlet.multipart.max-file-size must allow at least this. */
    public static final long MAX_BYTES = 5L * 1024 * 1024;

    /**
     * Characters of resume text kept: a two-page resume is usually 4,000-7,000. The text goes into every AI
     * request alongside 10 job descriptions, so this keeps requests within Groq's per-request token limit.
     */
    public static final int MAX_CHARS = 8_000;

    /** Less text than this means a scanned (image-only) document or an empty file. */
    private static final int MIN_CHARS = 100;

    /** File types the upload field offers. */
    public static final String ACCEPT = ".pdf,.docx,.doc,application/pdf,"
            + "application/vnd.openxmlformats-officedocument.wordprocessingml.document,application/msword";

    /** A resume that can't be used; the message is shown to the user. */
    public static class UnreadableResumeException extends Exception {
        public UnreadableResumeException(String message) {
            super(message);
        }
    }

    private enum Format { PDF, DOCX, DOC }

    /** The resume's text, tidied and capped at {@link #MAX_CHARS}. */
    public String read(String fileName, byte[] bytes) throws UnreadableResumeException {
        if (bytes == null || bytes.length == 0) {
            throw new UnreadableResumeException("That file is empty. Choose your resume as a PDF or Word file.");
        }
        if (bytes.length > MAX_BYTES) {
            throw new UnreadableResumeException("That file is over " + (MAX_BYTES / 1024 / 1024)
                    + " MB. Upload a smaller PDF or Word file.");
        }
        Format format = detect(bytes);
        if (format == null) {
            throw new UnreadableResumeException(describe(fileName, true)
                    + " isn't a PDF or Word document. Upload your resume as .pdf, .docx or .doc.");
        }

        String text;
        try {
            text = switch (format) {
                case PDF -> readPdf(bytes);
                case DOCX -> readDocx(bytes);
                case DOC -> readDoc(bytes);
            };
        } catch (InvalidPasswordException e) {
            throw new UnreadableResumeException("That PDF is password-protected. Upload a copy without a password.");
        } catch (IOException | RuntimeException e) {
            // POI and PDFBox throw a variety of runtime exceptions on damaged files.
            throw new UnreadableResumeException(describe(fileName, true)
                    + " couldn't be opened. It may be damaged; try saving it again as a PDF.");
        }

        String cleaned = tidy(text);
        if (cleaned.length() < MIN_CHARS) {
            throw new UnreadableResumeException("Couldn't find enough text in " + describe(fileName, false)
                    + ". If it's a scan or a photo, export your resume from Word or Google Docs as a PDF instead.");
        }
        return cleaned.length() <= MAX_CHARS ? cleaned : cleaned.substring(0, MAX_CHARS).strip();
    }

    private static Format detect(byte[] b) {
        if (startsWith(b, '%', 'P', 'D', 'F')) {
            return Format.PDF;
        }
        if (startsWith(b, 'P', 'K', 3, 4)) {          // a ZIP archive, which is what .docx is
            return Format.DOCX;
        }
        if (startsWith(b, 0xD0, 0xCF, 0x11, 0xE0)) {  // an OLE2 compound file, which is what .doc is
            return Format.DOC;
        }
        return null;
    }

    private static boolean startsWith(byte[] b, int... prefix) {
        if (b.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((b[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static String readPdf(byte[] bytes) throws IOException {
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new GapAwareStripper();
            stripper.setSortByPosition(true);   // keeps two-column resumes in reading order
            return stripper.getText(doc);
        }
    }

    /**
     * PDFBox decides where words end from the font's space width, and misses narrow gaps, so a name heading
     * like "IBE ALFRED" can come out as "IBEALFRED". This also puts a space wherever two letters of one word
     * are clearly further apart than its other letters.
     */
    static class GapAwareStripper extends PDFTextStripper {

        /** A gap this wide (in ems) or wider is a word break; kerning is well under it. */
        private static final float MIN_GAP_EM = 0.08f;

        /** And it must be this much wider (in ems) than the word's usual gap, so letter-spaced headings stay whole. */
        private static final float OVER_USUAL_EM = 0.06f;

        GapAwareStripper() throws IOException {
            super();
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) throws IOException {
            super.writeString(splitAtGaps(text, positions));
        }

        static String splitAtGaps(String text, List<TextPosition> positions) {
            if (positions == null || positions.size() < 2) {
                return text;
            }
            StringBuilder joined = new StringBuilder();
            for (TextPosition p : positions) {
                joined.append(p.getUnicode() == null ? "" : p.getUnicode());
            }
            if (!joined.toString().equals(text)) {
                return text;   // PDFBox reordered or normalised the text; leave it alone
            }

            float[] gaps = new float[positions.size() - 1];
            for (int i = 1; i < positions.size(); i++) {
                TextPosition prev = positions.get(i - 1);
                gaps[i - 1] = positions.get(i).getXDirAdj() - (prev.getXDirAdj() + prev.getWidthDirAdj());
            }
            float[] sorted = gaps.clone();
            Arrays.sort(sorted);
            float usual = Math.max(0, sorted[sorted.length / 2]);

            StringBuilder out = new StringBuilder(text.length() + 4);
            out.append(positions.getFirst().getUnicode() == null ? "" : positions.getFirst().getUnicode());
            for (int i = 1; i < positions.size(); i++) {
                TextPosition p = positions.get(i);
                float em = Math.max(p.getFontSizeInPt(), positions.get(i - 1).getFontSizeInPt());
                String prevText = out.isEmpty() ? " " : out.substring(out.length() - 1);
                String next = p.getUnicode() == null ? "" : p.getUnicode();
                if (em > 0 && gaps[i - 1] >= MIN_GAP_EM * em && gaps[i - 1] >= usual + OVER_USUAL_EM * em
                        && !prevText.isBlank() && !next.isBlank()) {
                    out.append(' ');
                }
                out.append(next);
            }
            return out.toString();
        }
    }

    private static String readDocx(byte[] bytes) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes));
             XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
            return extractor.getText();
        }
    }

    private static String readDoc(byte[] bytes) throws IOException {
        try (WordExtractor extractor = new WordExtractor(new ByteArrayInputStream(bytes))) {
            return extractor.getText();
        }
    }

    /** Normalises line endings and spaces, and collapses runs of blank lines. */
    static String tidy(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n").replace('\r', '\n')
                // Control characters (Postgres rejects \0). Between words they're usually a space glyph whose font
                // doesn't say it's a space, so turn them into one rather than gluing the words together.
                .replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]+", " ")
                .replaceAll("[\\t\\u00A0 ]+", " ")
                .replaceAll(" *\n *", "\n")
                .replaceAll("\n{3,}", "\n\n")
                .strip();
    }

    /** The file's name in quotes, or "the file" (capitalised at the start of a sentence) when it has none. */
    private static String describe(String fileName, boolean sentenceStart) {
        if (fileName == null || fileName.isBlank()) {
            return sentenceStart ? "That file" : "the file";
        }
        return "\"" + fileName.strip() + "\"";
    }
}
