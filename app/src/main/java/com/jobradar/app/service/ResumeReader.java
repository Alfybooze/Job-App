package com.jobradar.app.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;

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
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);   // keeps two-column resumes in reading order
            return stripper.getText(doc);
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
                .replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]", "")   // control characters; Postgres rejects \0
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
