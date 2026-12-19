package com.calendarorganizer.course;

import javafx.scene.image.WritableImage;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class CourseFilePreviewer {

    public enum PreviewKind {
        PDF,
        PPTX,
        TEXT,
        IMAGE,
        UNSUPPORTED
    }

    public static class PptxPreview {
        private final List<String> slides;
        private final byte[] thumbnailBytes;

        public PptxPreview(List<String> slides, byte[] thumbnailBytes) {
            this.slides = slides;
            this.thumbnailBytes = thumbnailBytes;
        }

        public List<String> getSlides() {
            return slides;
        }

        public byte[] getThumbnailBytes() {
            return thumbnailBytes;
        }
    }

    private static final int MAX_TEXT_BYTES = 262_144;
    private static final int MAX_TEXT_CHARS = 200_000;
    private static final int MAX_THUMBNAIL_BYTES = 524_288;
    private static final int MAX_PPTX_CACHE_ENTRIES = 8;
    private static final Pattern SLIDE_ENTRY_PATTERN = Pattern.compile("^ppt/slides/slide(\\d+)\\.xml$");
    private static final ThreadLocal<XMLInputFactory> SAFE_XML_FACTORY = ThreadLocal.withInitial(() -> {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, Boolean.TRUE);
        return factory;
    });

    private final PdfRenderService pdfRenderService;
    private final ThreadLocal<ActivePdfCallContext> activePdfCallContext = new ThreadLocal<>();
    private final Object pptxCacheLock = new Object();
    private final Map<Path, CachedPptx> pptxCache = new LinkedHashMap<>(12, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Path, CachedPptx> eldest) {
            return size() > MAX_PPTX_CACHE_ENTRIES;
        }
    };

    private static final class CachedPptx {
        final long lastModifiedMillis;
        final List<String> slides;
        byte[] thumbnail;
        boolean thumbnailLoaded;

        CachedPptx(long lastModifiedMillis, List<String> slides) {
            this.lastModifiedMillis = lastModifiedMillis;
            this.slides = slides;
        }
    }

    private record ActivePdfCallContext(long expectedGeneration, BooleanSupplier cancelled) {
    }

    public CourseFilePreviewer() {
        this(new PdfRenderService());
    }

    public CourseFilePreviewer(PdfRenderService pdfRenderService) {
        this.pdfRenderService = pdfRenderService;
    }

    public PreviewKind detectKind(Path file) {
        if (file == null) {
            return PreviewKind.UNSUPPORTED;
        }
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return PreviewKind.UNSUPPORTED;
        }
        String ext = name.substring(dot + 1);
        switch (ext) {
            case "pdf":
                return PreviewKind.PDF;
            case "pptx":
                return PreviewKind.PPTX;
            case "png":
            case "jpg":
            case "jpeg":
            case "gif":
            case "bmp":
                return PreviewKind.IMAGE;
            case "docx":
            case "txt":
            case "csv":
            case "json":
            case "xml":
            case "java":
            case "py":
            case "c":
            case "cpp":
            case "h":
            case "js":
            case "ts":
            case "html":
            case "css":
            case "sql":
            case "log":
            case "yaml":
            case "yml":
                return PreviewKind.TEXT;
            default:
                return PreviewKind.UNSUPPORTED;
        }
    }

    public PptxPreview extractPptx(Path pptxPath) throws IOException {
        Path normalized = pptxPath.toAbsolutePath().normalize();
        CachedPptx cached = getOrLoadPptx(normalized);
        byte[] thumb = readPptxThumbnail(normalized);
        return new PptxPreview(cached.slides, thumb);
    }

    public int countPptxSlides(Path pptxPath) throws IOException {
        Path normalized = pptxPath.toAbsolutePath().normalize();
        return getOrLoadPptx(normalized).slides.size();
    }

    public String extractPptxSlide(Path pptxPath, int slideIndex) throws IOException {
        Path normalized = pptxPath.toAbsolutePath().normalize();
        CachedPptx cached = getOrLoadPptx(normalized);
        List<String> slides = cached.slides;
        if (slideIndex < 0 || slideIndex >= slides.size()) {
            throw new IllegalArgumentException(
                    "Slide index " + slideIndex + " out of range for " + slides.size() + " slide(s)"
            );
        }
        return slides.get(slideIndex);
    }

    public byte[] readPptxThumbnail(Path pptxPath) throws IOException {
        Path normalized = pptxPath.toAbsolutePath().normalize();
        long mtime = readFileModifiedMillis(normalized);
        synchronized (pptxCacheLock) {
            CachedPptx existing = pptxCache.get(normalized);
            if (existing != null && existing.lastModifiedMillis == mtime && existing.thumbnailLoaded) {
                return existing.thumbnail;
            }
        }
        byte[] thumb;
        try (ZipFile zip = new ZipFile(normalized.toFile(), StandardCharsets.UTF_8)) {
            thumb = readOptionalThumbnail(zip);
        }
        synchronized (pptxCacheLock) {
            CachedPptx existing = pptxCache.get(normalized);
            if (existing != null && existing.lastModifiedMillis == mtime) {
                existing.thumbnail = thumb;
                existing.thumbnailLoaded = true;
            }
        }
        return thumb;
    }

    private CachedPptx getOrLoadPptx(Path normalized) throws IOException {
        long mtime = readFileModifiedMillis(normalized);
        synchronized (pptxCacheLock) {
            CachedPptx existing = pptxCache.get(normalized);
            if (existing != null && existing.lastModifiedMillis == mtime) {
                return existing;
            }
        }
        List<String> slideTexts = new ArrayList<>();
        try (ZipFile zip = new ZipFile(normalized.toFile(), StandardCharsets.UTF_8)) {
            List<SlideEntry> slideEntries = listSlideEntries(zip);
            int total = slideEntries.size();
            for (int i = 0; i < total; i++) {
                slideTexts.add(formatSlideText(zip, slideEntries, i));
            }
            if (slideTexts.isEmpty()) {
                slideTexts.add("Slide 1 of 1\n\n[No readable slides found in presentation]");
            }
        }
        CachedPptx loaded = new CachedPptx(mtime, List.copyOf(slideTexts));
        synchronized (pptxCacheLock) {
            pptxCache.put(normalized, loaded);
        }
        return loaded;
    }

    private long readFileModifiedMillis(Path normalized) {
        try {
            return Files.getLastModifiedTime(normalized).toMillis();
        } catch (IOException ex) {
            return 0L;
        }
    }

    public void clearPptxCache() {
        synchronized (pptxCacheLock) {
            pptxCache.clear();
        }
    }

    private List<SlideEntry> listSlideEntries(ZipFile zip) {
        List<SlideEntry> slideEntries = new ArrayList<>();
        var entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            Matcher matcher = SLIDE_ENTRY_PATTERN.matcher(entry.getName());
            if (matcher.matches()) {
                slideEntries.add(new SlideEntry(Integer.parseInt(matcher.group(1)), entry));
            }
        }
        slideEntries.sort(Comparator.comparingInt(s -> s.number));
        return slideEntries;
    }

    private String formatSlideText(ZipFile zip, List<SlideEntry> slideEntries, int index) throws IOException {
        int total = slideEntries.size();
        SlideEntry slideEntry = slideEntries.get(index);
        String body = readXmlParagraphs(zip, slideEntry.entry);
        if (body.isBlank()) {
            body = "[No text on this slide]";
        }
        StringBuilder slideText = new StringBuilder();
        slideText.append("Slide ").append(index + 1).append(" of ").append(total).append("\n\n");
        slideText.append(body);

        String notesPath = findNotesPathForSlide(zip, slideEntry.number);
        if (notesPath != null) {
            ZipEntry notesEntry = zip.getEntry(notesPath);
            if (notesEntry != null) {
                String notes = readXmlParagraphs(zip, notesEntry);
                if (!notes.isBlank()) {
                    slideText.append("\n\n--- Notes ---\n").append(notes);
                }
            }
        }
        return slideText.toString();
    }

    public String extractTextPreview(Path filePath) throws IOException {
        String name = filePath.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".docx")) {
            return extractDocxText(filePath);
        }
        return readBoundedPlainText(filePath);
    }

    public PdfRenderService.PdfMetadata inspectPdf(Path pdfPath) throws IOException {
        ActivePdfCallContext ctx = activePdfCallContext.get();
        if (ctx != null) {
            return pdfRenderService.inspectPdf(pdfPath, ctx.expectedGeneration(), ctx.cancelled());
        }
        return pdfRenderService.inspectPdf(pdfPath);
    }

    public PdfRenderService.PdfMetadata inspectPdf(Path pdfPath,
                                                   long expectedGeneration,
                                                   BooleanSupplier cancelled) throws IOException {
        if (cancelled != null && cancelled.getAsBoolean()) {
            return null;
        }
        ActivePdfCallContext prev = activePdfCallContext.get();
        activePdfCallContext.set(new ActivePdfCallContext(expectedGeneration, cancelled));
        try {
            return inspectPdf(pdfPath);
        } finally {
            if (prev != null) {
                activePdfCallContext.set(prev);
            } else {
                activePdfCallContext.remove();
            }
        }
    }

    public BufferedImage renderPdfPageImage(Path pdfPath, int pageIndex, int targetWidthPx) throws IOException {
        return pdfRenderService.renderPageImage(pdfPath, pageIndex, targetWidthPx);
    }

    public WritableImage renderPdfPageFxImage(Path pdfPath, int pageIndex, int targetWidthPx) throws IOException {
        ActivePdfCallContext ctx = activePdfCallContext.get();
        if (ctx != null) {
            return pdfRenderService.renderPageFxImage(
                    pdfPath,
                    pageIndex,
                    targetWidthPx,
                    ctx.expectedGeneration(),
                    ctx.cancelled()
            );
        }
        return pdfRenderService.renderPageFxImage(pdfPath, pageIndex, targetWidthPx);
    }

    public WritableImage renderPdfPageFxImage(Path pdfPath,
                                              int pageIndex,
                                              int targetWidthPx,
                                              long expectedGeneration,
                                              BooleanSupplier cancelled) throws IOException {
        if (cancelled != null && cancelled.getAsBoolean()) {
            return null;
        }
        ActivePdfCallContext prev = activePdfCallContext.get();
        activePdfCallContext.set(new ActivePdfCallContext(expectedGeneration, cancelled));
        try {
            return renderPdfPageFxImage(pdfPath, pageIndex, targetWidthPx);
        } finally {
            if (prev != null) {
                activePdfCallContext.set(prev);
            } else {
                activePdfCallContext.remove();
            }
        }
    }

    public WritableImage getCachedPdfPageFxImage(Path pdfPath, int pageIndex, int targetWidthPx) {
        return pdfRenderService.getCachedFxImage(pdfPath, pageIndex, targetWidthPx);
    }

    public WritableImage getCachedPdfPageFxImage(Path pdfPath,
                                                 long lastModifiedMillis,
                                                 int pageIndex,
                                                 int targetWidthPx) {
        return pdfRenderService.getCachedFxImage(pdfPath, lastModifiedMillis, pageIndex, targetWidthPx);
    }

    public WritableImage getClosestCachedPdfPageFxImage(Path pdfPath,
                                                        long lastModifiedMillis,
                                                        int pageIndex,
                                                        int targetWidthPx) {
        return pdfRenderService.getClosestCachedFxImage(pdfPath, lastModifiedMillis, pageIndex, targetWidthPx);
    }

    public PdfRenderService getPdfRenderService() {
        return pdfRenderService;
    }

    public void clearPdfMemory() {
        clearPptxCache();
        pdfRenderService.invalidateAndClearAsync();
    }

    public CompletableFuture<Void> clearPdfMemoryAsync() {
        clearPptxCache();
        return pdfRenderService.invalidateAndClearAsync();
    }

    public void cleanupAllPdfCaches() {
        clearPptxCache();
        pdfRenderService.close();
    }

    private String extractDocxText(Path docxPath) throws IOException {
        try (ZipFile zip = new ZipFile(docxPath.toFile(), StandardCharsets.UTF_8)) {
            ZipEntry entry = zip.getEntry("word/document.xml");
            if (entry == null) {
                return "[No readable Word document content found]";
            }
            String text = readXmlParagraphs(zip, entry);
            if (text.length() > MAX_TEXT_CHARS) {
                return text.substring(0, MAX_TEXT_CHARS)
                        + "\n\n[Preview truncated — click Open File to view full document]";
            }
            if (text.isBlank()) {
                return "[Document contains no readable text]";
            }
            return text;
        }
    }

    private String readBoundedPlainText(Path filePath) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        boolean truncated = false;
        try (InputStream is = Files.newInputStream(filePath)) {
            byte[] buf = new byte[8192];
            int remaining = MAX_TEXT_BYTES;
            while (remaining > 0) {
                int toRead = Math.min(buf.length, remaining);
                int read = is.read(buf, 0, toRead);
                if (read < 0) {
                    break;
                }
                out.write(buf, 0, read);
                remaining = remaining - read;
            }
            if (remaining == 0 && is.read() != -1) {
                truncated = true;
            }
        }
        String text = out.toString(StandardCharsets.UTF_8);
        if (truncated) {
            return text + "\n\n[Preview truncated at 256 KB — click Open File to view full file]";
        }
        return text;
    }

    private String findNotesPathForSlide(ZipFile zip, int slideNumber) {
        ZipEntry rels = zip.getEntry("ppt/slides/_rels/slide" + slideNumber + ".xml.rels");
        if (rels == null) {
            return null;
        }
        XMLStreamReader reader = null;
        try (InputStream is = zip.getInputStream(rels)) {
            reader = SAFE_XML_FACTORY.get().createXMLStreamReader(is);
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT
                        && "Relationship".equals(reader.getLocalName())) {
                    String type = reader.getAttributeValue(null, "Type");
                    String target = reader.getAttributeValue(null, "Target");
                    if (type != null && type.endsWith("/notesSlide") && target != null && !target.isBlank()) {
                        String clean = target.replace('\\', '/');
                        if (clean.startsWith("../")) {
                            return "ppt/" + clean.substring(3);
                        }
                        if (clean.startsWith("ppt/")) {
                            return clean;
                        }
                        return "ppt/slides/" + clean;
                    }
                }
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            closeStreamReaderQuietly(reader);
        }
        return null;
    }

    private byte[] readOptionalThumbnail(ZipFile zip) {
        ZipEntry entry = zip.getEntry("docProps/thumbnail.jpeg");
        if (entry == null) {
            entry = zip.getEntry("docProps/thumbnail.png");
        }
        if (entry == null || entry.getSize() > MAX_THUMBNAIL_BYTES) {
            return null;
        }
        try (InputStream is = zip.getInputStream(entry)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int total = 0;
            int read;
            while ((read = is.read(buf)) >= 0) {
                total = total + read;
                if (total > MAX_THUMBNAIL_BYTES) {
                    return null;
                }
                out.write(buf, 0, read);
            }
            return out.toByteArray();
        } catch (IOException ex) {
            return null;
        }
    }

    private String readXmlParagraphs(ZipFile zip, ZipEntry entry) throws IOException {
        XMLStreamReader reader = null;
        try (InputStream is = zip.getInputStream(entry)) {
            reader = SAFE_XML_FACTORY.get().createXMLStreamReader(is);
            StringBuilder out = new StringBuilder();
            StringBuilder line = new StringBuilder();
            int paragraphDepth = 0;
            boolean inTextRun = false;
            while (reader.hasNext() && out.length() <= MAX_TEXT_CHARS + 1024) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String localName = reader.getLocalName();
                    if ("p".equals(localName)) {
                        if (paragraphDepth == 0) {
                            line.setLength(0);
                        }
                        paragraphDepth++;
                    } else if ("t".equals(localName) && paragraphDepth > 0) {
                        inTextRun = true;
                    }
                } else if ((event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA)
                        && inTextRun) {
                    line.append(reader.getText());
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    String localName = reader.getLocalName();
                    if ("t".equals(localName)) {
                        inTextRun = false;
                    } else if ("p".equals(localName) && paragraphDepth > 0) {
                        paragraphDepth--;
                        if (paragraphDepth == 0) {
                            String clean = line.toString().trim();
                            if (!clean.isEmpty()) {
                                if (!out.isEmpty()) {
                                    out.append('\n');
                                }
                                out.append(clean);
                            }
                            line.setLength(0);
                        }
                    }
                }
            }
            return out.toString().trim();
        } catch (Exception ex) {
            throw new IOException("Could not parse XML content: " + ex.getMessage(), ex);
        } finally {
            closeStreamReaderQuietly(reader);
        }
    }

    private void closeStreamReaderQuietly(XMLStreamReader reader) {
        if (reader != null) {
            try {
                reader.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static class SlideEntry {
        final int number;
        final ZipEntry entry;

        SlideEntry(int number, ZipEntry entry) {
            this.number = number;
            this.entry = entry;
        }
    }
}
