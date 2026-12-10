package com.calendarorganizer.e2e.support;

import com.calendarorganizer.course.Course;
import com.calendarorganizer.course.CourseItem;
import com.calendarorganizer.course.CourseManager;
import com.calendarorganizer.course.CourseSection;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.model.RecurringRule;
import com.calendarorganizer.service.CalendarService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Zero-dependency programmatic fixture factory for E2E tests and live GUI verification.
 * Uses only libraries already declared in {@code pom.xml} (PDFBox 3.0.8 and standard JDK APIs).
 */
public final class E2eFixtureFactory {

    private static final DateTimeFormatter ICS_LOCAL_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");

    private E2eFixtureFactory() {
    }

    public static Path createSinglePagePdf(Path target, String title) throws IOException {
        return createPdf(target, 1, title != null ? title : "Single Page Lecture");
    }

    public static Path createFivePagePdf(Path target, String title) throws IOException {
        return createPdf(target, 5, title != null ? title : "Five Page Lecture");
    }

    public static Path createTwentyPagePdf(Path target, String title) throws IOException {
        return createPdf(target, 20, title != null ? title : "Twenty Page Lecture");
    }

    public static Path createPdf(Path target, int pageCount, String titlePrefix) throws IOException {
        if (pageCount <= 0) {
            throw new IllegalArgumentException("pageCount must be >= 1");
        }
        ensureParentDir(target);
        String safeTitle = sanitizeAscii(titlePrefix == null ? "Lecture PDF" : titlePrefix);
        PDType1Font headingFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        PDType1Font bodyFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

        Color[] accents = new Color[]{
                new Color(38, 99, 235),
                new Color(13, 148, 136),
                new Color(124, 58, 237),
                new Color(217, 119, 6),
                new Color(220, 38, 38)
        };

        try (PDDocument document = new PDDocument()) {
            for (int i = 0; i < pageCount; i++) {
                PDPage page = new PDPage(PDRectangle.LETTER);
                document.addPage(page);
                Color accent = accents[i % accents.length];

                try (PDPageContentStream cs = new PDPageContentStream(document, page)) {
                    // Header accent bar
                    cs.setNonStrokingColor(accent);
                    cs.addRect(54, 700, 504, 44);
                    cs.fill();

                    // Title inside bar
                    cs.beginText();
                    cs.setNonStrokingColor(Color.WHITE);
                    cs.setFont(headingFont, 16);
                    cs.newLineAtOffset(70, 716);
                    cs.showText(safeTitle + " - Page " + (i + 1) + " of " + pageCount);
                    cs.endText();

                    // Body paragraph & visual blocks so every page renders distinctly
                    cs.beginText();
                    cs.setNonStrokingColor(new Color(30, 41, 59));
                    cs.setFont(bodyFont, 12);
                    cs.newLineAtOffset(64, 650);
                    cs.showText("Section " + (i + 1) + ": Key concepts, diagrams, and exam checkpoints.");
                    cs.endText();

                    cs.setNonStrokingColor(new Color(241, 245, 249));
                    cs.addRect(64, 470, 484, 150);
                    cs.fill();

                    cs.setNonStrokingColor(accent);
                    cs.addRect(84 + ((i * 23) % 180), 500, 120, 80);
                    cs.fill();

                    cs.beginText();
                    cs.setNonStrokingColor(new Color(71, 85, 105));
                    cs.setFont(bodyFont, 10);
                    cs.newLineAtOffset(64, 440);
                    cs.showText("Fixture marker PAGE_INDEX_" + (i + 1) + " generated for E2E verification.");
                    cs.endText();
                }
            }
            document.save(target.toFile());
        }
        return target;
    }

    public static Path createPptx(Path target,
                                  List<String> slideTexts,
                                  Map<Integer, String> slideNotes,
                                  boolean includeThumbnail) throws IOException {
        ensureParentDir(target);
        List<String> slides = (slideTexts == null || slideTexts.isEmpty())
                ? List.of("Intro Slide", "Core Topic", "Summary")
                : slideTexts;

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(target), StandardCharsets.UTF_8)) {
            writeZipString(zos, "[Content_Types].xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                            + "<Default Extension=\"png\" ContentType=\"image/png\"/>"
                            + "</Types>");

            for (int i = 0; i < slides.size(); i++) {
                int slideNum = i + 1;
                writeZipString(zos, "ppt/slides/slide" + slideNum + ".xml", buildSlideXml(slides.get(i)));

                if (slideNotes != null && slideNotes.containsKey(slideNum)) {
                    String note = slideNotes.get(slideNum);
                    writeZipString(zos, "ppt/slides/_rels/slide" + slideNum + ".xml.rels",
                            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                                    + "<Relationship Id=\"rId1\" "
                                    + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide\" "
                                    + "Target=\"../notesSlides/notesSlide" + slideNum + ".xml\"/>"
                                    + "</Relationships>");
                    writeZipString(zos, "ppt/notesSlides/notesSlide" + slideNum + ".xml", buildSlideXml(note));
                }
            }

            if (includeThumbnail) {
                byte[] thumbPng = renderImageBytes("png", 320, 180, "Deck Thumbnail");
                zos.putNextEntry(new ZipEntry("docProps/thumbnail.png"));
                zos.write(thumbPng);
                zos.closeEntry();
            }
        }
        return target;
    }

    public static Path createDocx(Path target, List<String> paragraphs) throws IOException {
        ensureParentDir(target);
        List<String> lines = (paragraphs == null || paragraphs.isEmpty())
                ? List.of("Course Syllabus Overview", "Weekly readings and office hours.")
                : paragraphs;

        StringBuilder body = new StringBuilder();
        for (String line : lines) {
            body.append("<w:p><w:r><w:t>")
                    .append(escapeXml(line))
                    .append("</w:t></w:r></w:p>");
        }
        String xml = "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body>" + body + "</w:body></w:document>";

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(target), StandardCharsets.UTF_8)) {
            writeZipString(zos, "word/document.xml", xml);
        }
        return target;
    }

    public static Path createPng(Path target, int width, int height, String label) throws IOException {
        ensureParentDir(target);
        BufferedImage img = buildTestGraphic(width, height, label, BufferedImage.TYPE_INT_ARGB);
        ImageIO.write(img, "png", target.toFile());
        return target;
    }

    public static Path createJpg(Path target, int width, int height, String label) throws IOException {
        ensureParentDir(target);
        BufferedImage img = buildTestGraphic(width, height, label, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(img, "jpg", target.toFile());
        return target;
    }

    public static Path createMarkdown(Path target, String markdownContent) throws IOException {
        ensureParentDir(target);
        Files.writeString(target, markdownContent == null ? "" : markdownContent, StandardCharsets.UTF_8);
        return target;
    }

    public static Path createText(Path target, String textContent) throws IOException {
        ensureParentDir(target);
        Files.writeString(target, textContent == null ? "" : textContent, StandardCharsets.UTF_8);
        return target;
    }

    public static Path createUnsupportedBinary(Path target, int byteLength) throws IOException {
        ensureParentDir(target);
        int len = Math.max(16, byteLength);
        byte[] bytes = new byte[len];
        for (int i = 0; i < len; i++) {
            bytes[i] = (byte) ((i * 31 + 7) & 0xFF);
        }
        Files.write(target, bytes);
        return target;
    }

    public static Path createIcsSingleAndWeekly(Path target, LocalDate weekStart) throws IOException {
        ensureParentDir(target);
        LocalDate monday = weekStart != null
                ? weekStart
                : LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate wednesday = monday.plusDays(2);

        String singleStart = monday.atTime(14, 0).format(ICS_LOCAL_FMT);
        String singleEnd = monday.atTime(15, 30).format(ICS_LOCAL_FMT);
        String recurStart = wednesday.atTime(11, 0).format(ICS_LOCAL_FMT);
        String recurEnd = wednesday.atTime(12, 0).format(ICS_LOCAL_FMT);

        String ics = "BEGIN:VCALENDAR\r\n"
                + "VERSION:2.0\r\n"
                + "PRODID:-//Calendar Organizer E2E//EN\r\n"
                + "BEGIN:VEVENT\r\n"
                + "UID:e2e-single-seminar@calendar-organizer\r\n"
                + "SUMMARY:Systems Design Seminar\r\n"
                + "DESCRIPTION:Imported single ICS event\r\n"
                + "DTSTART:" + singleStart + "\r\n"
                + "DTEND:" + singleEnd + "\r\n"
                + "END:VEVENT\r\n"
                + "BEGIN:VEVENT\r\n"
                + "UID:e2e-weekly-lab@calendar-organizer\r\n"
                + "SUMMARY:Weekly Algorithms Lab\r\n"
                + "DESCRIPTION:Imported recurring ICS lab\r\n"
                + "DTSTART:" + recurStart + "\r\n"
                + "DTEND:" + recurEnd + "\r\n"
                + "RRULE:FREQ=WEEKLY;BYDAY=MO,WE,FR\r\n"
                + "END:VEVENT\r\n"
                + "END:VCALENDAR\r\n";
        Files.writeString(target, ics, StandardCharsets.UTF_8);
        return target;
    }

    /**
     * Seeds a realistic course populated with multi-format assets (5-page PDF, PPTX with notes + thumbnail,
     * DOCX, PNG, JPG, Markdown note, plain text, and unsupported binary).
     */
    public static SeededCourseAssets seedCourseWithMultiFormatAssets(CourseManager courseManager,
                                                                     Path stagingTempDir,
                                                                     String courseName) throws IOException {
        Files.createDirectories(stagingTempDir);
        Course course = courseManager.createCourse(courseName);

        Path pdfSrc = createFivePagePdf(stagingTempDir.resolve("lecture-01-trees.pdf"), courseName + " Trees");
        Path pptxSrc = createPptx(
                stagingTempDir.resolve("slides-02-heaps.pptx"),
                List.of("Binary Heap Invariants", "Heapify in O(n)", "Priority Queue Applications"),
                Map.of(2, "Remember bottom-up build complexity proof."),
                true
        );
        Path docxSrc = createDocx(
                stagingTempDir.resolve("syllabus.docx"),
                List.of(courseName + " Course Syllabus", "Midterm: Week 6", "Final: Cumulative")
        );
        Path pngSrc = createPng(stagingTempDir.resolve("avl-diagram.png"), 640, 360, "AVL Rotation");
        Path jpgSrc = createJpg(stagingTempDir.resolve("whiteboard.jpg"), 480, 320, "Graph Sketch");
        Path txtSrc = createText(stagingTempDir.resolve("reading-list.txt"), "Chapter 1: Asymptotics\nChapter 2: Trees\n");
        Path binSrc = createUnsupportedBinary(stagingTempDir.resolve("dataset.bin"), 128);

        CourseItem pdfItem = courseManager.importExternalFile(course, CourseSection.LECTURES, pdfSrc);
        CourseItem pptxItem = courseManager.importExternalFile(course, CourseSection.LECTURES, pptxSrc);
        CourseItem pngItem = courseManager.importExternalFile(course, CourseSection.LECTURES, pngSrc);
        CourseItem jpgItem = courseManager.importExternalFile(course, CourseSection.NOTES, jpgSrc);
        CourseItem docxItem = courseManager.importExternalFile(course, CourseSection.COURSEWORK, docxSrc);
        CourseItem txtItem = courseManager.importExternalFile(course, CourseSection.COURSEWORK, txtSrc);
        CourseItem binItem = courseManager.importExternalFile(course, CourseSection.COURSEWORK, binSrc);
        CourseItem noteItem = courseManager.createItem(
                course,
                CourseSection.NOTES,
                "exam-review",
                "# " + course.getDisplayName() + " Exam Review\n\n- Red-Black trees\n- Dijkstra shortest paths\n"
        );

        return new SeededCourseAssets(course, pdfItem, pptxItem, docxItem, pngItem, jpgItem, noteItem, txtItem, binItem);
    }

    /**
     * Seeds current-week events across default/created calendars including single events,
     * overlapping cluster events, and a recurring weekly lecture series.
     */
    public static List<CalendarEvent> seedCurrentWeekEvents(CalendarService calendarService, LocalDate referenceDate) {
        LocalDate base = referenceDate != null ? referenceDate : LocalDate.now();
        LocalDate weekStart = calendarService.weekStartOf(base);

        List<CalendarLayer> layers = calendarService.findAllCalendars();
        long generalId = layers.isEmpty() ? 1L : layers.get(0).getId();
        long schoolId = layers.size() >= 3 ? layers.get(2).getId() : generalId;

        List<CalendarEvent> created = new ArrayList<>();

        created.add(calendarService.saveManualEvent(new CalendarEvent(
                0L, null,
                "CMPT 201 Lecture",
                LocalDateTime.of(weekStart, LocalTime.of(9, 30)),
                LocalDateTime.of(weekStart, LocalTime.of(11, 0)),
                EventCategory.STUDY,
                EventSource.MANUAL,
                "Room AQ3150 - Balanced Search Trees",
                schoolId,
                EventColor.AMBER
        )));

        created.add(calendarService.saveManualEvent(new CalendarEvent(
                0L, null,
                "Algorithms Study Block",
                LocalDateTime.of(weekStart.plusDays(1), LocalTime.of(13, 0)),
                LocalDateTime.of(weekStart.plusDays(1), LocalTime.of(14, 30)),
                EventCategory.STUDY,
                EventSource.MANUAL,
                "Review lecture slides and markdown summary",
                schoolId,
                EventColor.BLUE
        )));

        // Overlapping events on Wednesday afternoon for collision/cluster visual check
        LocalDate wed = weekStart.plusDays(2);
        created.add(calendarService.saveManualEvent(new CalendarEvent(
                0L, null,
                "Lab Check-In",
                LocalDateTime.of(wed, LocalTime.of(14, 0)),
                LocalDateTime.of(wed, LocalTime.of(15, 0)),
                EventCategory.WORK,
                EventSource.MANUAL,
                "TA office hours",
                generalId,
                EventColor.TEAL
        )));
        created.add(calendarService.saveManualEvent(new CalendarEvent(
                0L, null,
                "Team Sync",
                LocalDateTime.of(wed, LocalTime.of(14, 15)),
                LocalDateTime.of(wed, LocalTime.of(15, 15)),
                EventCategory.WORK,
                EventSource.MANUAL,
                "Sprint milestone check",
                generalId,
                EventColor.PURPLE
        )));

        created.add(calendarService.saveManualEvent(new CalendarEvent(
                0L, null,
                "Evening Workout",
                LocalDateTime.of(weekStart.plusDays(3), LocalTime.of(17, 30)),
                LocalDateTime.of(weekStart.plusDays(3), LocalTime.of(18, 30)),
                EventCategory.WORKOUT,
                EventSource.MANUAL,
                "Gym session",
                generalId,
                EventColor.GREEN
        )));

        calendarService.saveRecurringRule(new RecurringRule(
                0L,
                "Morning Standup",
                EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
                LocalTime.of(8, 30),
                LocalTime.of(9, 0),
                EventCategory.WORK,
                weekStart.minusWeeks(1),
                weekStart.plusWeeks(6),
                generalId,
                EventColor.TEAL,
                "15m sync"
        ));

        return created;
    }

    private static byte[] renderImageBytes(String format, int width, int height, String label) throws IOException {
        int type = "jpg".equalsIgnoreCase(format) || "jpeg".equalsIgnoreCase(format)
                ? BufferedImage.TYPE_INT_RGB
                : BufferedImage.TYPE_INT_ARGB;
        BufferedImage img = buildTestGraphic(width, height, label, type);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, format, baos);
        return baos.toByteArray();
    }

    private static BufferedImage buildTestGraphic(int width, int height, String label, int imageType) {
        int w = Math.max(32, width);
        int h = Math.max(32, height);
        BufferedImage img = new BufferedImage(w, h, imageType);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(0, 0, new Color(30, 64, 175), w, h, new Color(15, 118, 110)));
            g.fillRect(0, 0, w, h);

            g.setColor(new Color(255, 255, 255, 220));
            g.fillRoundRect(w / 8, h / 5, (w * 3) / 4, (h * 3) / 5, 18, 18);

            g.setColor(new Color(37, 99, 235));
            g.fillOval(w / 6, h / 3, Math.min(w, h) / 4, Math.min(w, h) / 4);

            g.setColor(new Color(15, 23, 42));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(12, Math.min(24, w / 18))));
            g.drawString(label != null ? label : "Fixture Image", w / 6, (h * 2) / 3);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static String buildSlideXml(String text) {
        return "<p:sld xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" "
                + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
                + "<p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>"
                + escapeXml(text)
                + "</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>";
    }

    private static void writeZipString(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static String escapeXml(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    private static String sanitizeAscii(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= 32 && c <= 126) {
                sb.append(c);
            } else {
                sb.append(' ');
            }
        }
        String out = sb.toString().trim();
        return out.isEmpty() ? "Document" : out;
    }

    private static void ensureParentDir(Path target) throws IOException {
        Path parent = target.toAbsolutePath().normalize().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }

    public static final class SeededCourseAssets {
        private final Course course;
        private final CourseItem pdfItem;
        private final CourseItem pptxItem;
        private final CourseItem docxItem;
        private final CourseItem pngItem;
        private final CourseItem jpgItem;
        private final CourseItem noteItem;
        private final CourseItem txtItem;
        private final CourseItem unsupportedItem;

        public SeededCourseAssets(Course course,
                                  CourseItem pdfItem,
                                  CourseItem pptxItem,
                                  CourseItem docxItem,
                                  CourseItem pngItem,
                                  CourseItem jpgItem,
                                  CourseItem noteItem,
                                  CourseItem txtItem,
                                  CourseItem unsupportedItem) {
            this.course = course;
            this.pdfItem = pdfItem;
            this.pptxItem = pptxItem;
            this.docxItem = docxItem;
            this.pngItem = pngItem;
            this.jpgItem = jpgItem;
            this.noteItem = noteItem;
            this.txtItem = txtItem;
            this.unsupportedItem = unsupportedItem;
        }

        public Course getCourse() {
            return course;
        }

        public CourseItem getPdfItem() {
            return pdfItem;
        }

        public CourseItem getPptxItem() {
            return pptxItem;
        }

        public CourseItem getDocxItem() {
            return docxItem;
        }

        public CourseItem getPngItem() {
            return pngItem;
        }

        public CourseItem getJpgItem() {
            return jpgItem;
        }

        public CourseItem getNoteItem() {
            return noteItem;
        }

        public CourseItem getTxtItem() {
            return txtItem;
        }

        public CourseItem getUnsupportedItem() {
            return unsupportedItem;
        }
    }
}
