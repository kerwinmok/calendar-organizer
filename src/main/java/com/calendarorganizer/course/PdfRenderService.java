package com.calendarorganizer.course;

import com.calendarorganizer.service.AppExecutors;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

public class PdfRenderService implements AutoCloseable {

    public static final class PdfMetadata {
        private final int pageCount;
        private final double[] aspectRatios;
        private final long lastModifiedMillis;

        public PdfMetadata(int pageCount, double[] aspectRatios) {
            this(pageCount, aspectRatios, 0L);
        }

        public PdfMetadata(int pageCount, double[] aspectRatios, long lastModifiedMillis) {
            this.pageCount = pageCount;
            this.aspectRatios = aspectRatios;
            this.lastModifiedMillis = lastModifiedMillis;
        }

        public int getPageCount() {
            return pageCount;
        }

        public long getLastModifiedMillis() {
            return lastModifiedMillis;
        }

        public double getAspectRatio(int pageIndex) {
            if (aspectRatios == null || aspectRatios.length == 0) {
                return 792.0 / 612.0;
            }
            int safe = Math.max(0, Math.min(aspectRatios.length - 1, pageIndex));
            return aspectRatios[safe];
        }
    }

    private static final class PdfDocHandle {
        final long lastModifiedMillis;
        final PDDocument document;
        final PDFRenderer renderer;
        final Object renderLock = new Object();
        boolean closed;

        PdfDocHandle(long lastModifiedMillis, PDDocument document) {
            this.lastModifiedMillis = lastModifiedMillis;
            this.document = document;
            this.renderer = new PDFRenderer(document);
            this.renderer.setSubsamplingAllowed(true);
        }

        void closeQuietly() {
            synchronized (renderLock) {
                if (closed) {
                    return;
                }
                closed = true;
                try {
                    document.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static final int MAX_OPEN_DOCS = 2;
    private static final int MIN_WIDTH_PX = 240;
    private static final int MAX_WIDTH_PX = 1024;
    private static final long MAX_RENDER_PIXELS = 950_000L;
    private static final long MAX_PDF_STREAM_MEMORY_BYTES = 4L * 1024L * 1024L;
    private static final int MAX_METADATA_CACHE_ENTRIES = 64;
    private static final long STAT_CACHE_TTL_NANOS = 250_000_000L;

    private static final class StatEntry {
        final long lastModifiedMillis;
        final long checkedAtNanos;

        StatEntry(long lastModifiedMillis, long checkedAtNanos) {
            this.lastModifiedMillis = lastModifiedMillis;
            this.checkedAtNanos = checkedAtNanos;
        }
    }

    private final PdfPageCache pageCache;
    private final Object docsLock = new Object();
    private final Object metadataLock = new Object();
    private final ConcurrentHashMap<Path, StatEntry> statCache = new ConcurrentHashMap<>();
    private final AtomicLong renderGeneration = new AtomicLong(0L);
    private final Set<CompletableFuture<Void>> pendingCloses = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;
    private final Map<Path, PdfDocHandle> openDocs = new LinkedHashMap<>(4, 0.75f, true);
    private final Map<Path, PdfMetadata> metadataCache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Path, PdfMetadata> eldest) {
            return size() > MAX_METADATA_CACHE_ENTRIES;
        }
    };

    public PdfRenderService() {
        this(new PdfPageCache());
    }

    public PdfRenderService(PdfPageCache pageCache) {
        this.pageCache = pageCache;
    }

    public long getRenderGeneration() {
        return renderGeneration.get();
    }

    private boolean isAborted(long expectedGen, BooleanSupplier cancelled) {
        return closed
                || (expectedGen >= 0L && renderGeneration.get() != expectedGen)
                || (cancelled != null && cancelled.getAsBoolean());
    }

    public PdfMetadata inspectPdf(Path pdfPath) throws IOException {
        return inspectPdfInternal(pdfPath, true, 0L, null, false);
    }

    public PdfMetadata inspectPdf(Path pdfPath,
                                  long expectedGeneration,
                                  BooleanSupplier cancelled) throws IOException {
        return inspectPdfInternal(pdfPath, false, expectedGeneration, cancelled, true);
    }

    private PdfMetadata inspectPdfInternal(Path pdfPath,
                                           boolean captureCurrentGen,
                                           long expectedGen,
                                           BooleanSupplier cancelled,
                                           boolean returnNullOnAbort) throws IOException {
        if (returnNullOnAbort && isAborted(expectedGen, cancelled)) {
            return null;
        }
        Path normalized = validatePdfPath(pdfPath);
        long mtime = readModifiedMillis(normalized);
        long gen = captureCurrentGen ? renderGeneration.get() : expectedGen;

        synchronized (metadataLock) {
            if (returnNullOnAbort && isAborted(gen, cancelled)) {
                return null;
            }
            PdfMetadata cachedMeta = metadataCache.get(normalized);
            if (cachedMeta != null && cachedMeta.getLastModifiedMillis() == mtime) {
                return cachedMeta;
            }
        }

        if (returnNullOnAbort && isAborted(gen, cancelled)) {
            return null;
        }

        PdfMetadata extracted = null;
        PdfDocHandle cached = peekOpenHandle(normalized, mtime);
        if (cached != null) {
            synchronized (cached.renderLock) {
                if (!cached.closed && !(returnNullOnAbort && isAborted(gen, cancelled))) {
                    extracted = extractMetadata(cached.document, mtime);
                }
            }
        }

        if (extracted == null) {
            if (returnNullOnAbort && isAborted(gen, cancelled)) {
                return null;
            }
            try (PDDocument doc = loadDocument(normalized)) {
                if (returnNullOnAbort && isAborted(gen, cancelled)) {
                    return null;
                }
                extracted = extractMetadata(doc, mtime);
            }
        }

        if (!isAborted(gen, cancelled)) {
            synchronized (metadataLock) {
                if (!isAborted(gen, cancelled)) {
                    metadataCache.put(normalized, extracted);
                } else if (returnNullOnAbort) {
                    return null;
                }
            }
        } else if (returnNullOnAbort) {
            return null;
        }
        return extracted;
    }

    public BufferedImage renderPageImage(Path pdfPath, int pageIndex, int targetWidthPx) throws IOException {
        Path normalized = validatePdfPath(pdfPath);
        int clampedWidth = clampWidth(targetWidthPx);
        long mtime = readModifiedMillis(normalized);

        for (int attempt = 0; attempt < 2; attempt++) {
            PdfDocHandle handle = acquireDocHandle(normalized, mtime, -1L, null);
            if (handle == null) {
                break;
            }
            synchronized (handle.renderLock) {
                if (handle.closed) {
                    continue;
                }
                return renderWithHandle(handle, pageIndex, clampedWidth);
            }
        }
        throw new IOException("Could not open PDF document for rendering.");
    }

    public WritableImage getCachedFxImage(Path pdfPath, int pageIndex, int targetWidthPx) {
        if (pdfPath == null) {
            return null;
        }
        Path normalized = pdfPath.toAbsolutePath().normalize();
        long mtime = readModifiedMillis(normalized);
        int bucket = toWidthBucket(targetWidthPx);
        return pageCache.get(new PdfPageCache.PageCacheKey(normalized, mtime, Math.max(0, pageIndex), bucket));
    }

    public WritableImage getCachedFxImage(Path pdfPath, long lastModifiedMillis, int pageIndex, int targetWidthPx) {
        if (pdfPath == null) {
            return null;
        }
        Path normalized = pdfPath.toAbsolutePath().normalize();
        long effectiveMtime = lastModifiedMillis;
        if (effectiveMtime <= 0L) {
            effectiveMtime = readModifiedMillis(normalized);
        }
        int bucket = toWidthBucket(targetWidthPx);
        return pageCache.get(new PdfPageCache.PageCacheKey(normalized, effectiveMtime, Math.max(0, pageIndex), bucket));
    }

    public WritableImage getClosestCachedFxImage(Path pdfPath, long lastModifiedMillis, int pageIndex, int targetWidthPx) {
        if (pdfPath == null) {
            return null;
        }
        Path normalized = pdfPath.toAbsolutePath().normalize();
        long effectiveMtime = lastModifiedMillis;
        if (effectiveMtime <= 0L) {
            effectiveMtime = readModifiedMillis(normalized);
        }
        int bucket = toWidthBucket(targetWidthPx);
        return pageCache.getClosestForPage(normalized, effectiveMtime, Math.max(0, pageIndex), bucket);
    }

    public WritableImage renderPageFxImage(Path pdfPath, int pageIndex, int targetWidthPx) throws IOException {
        return renderPageFxImageInternal(pdfPath, pageIndex, targetWidthPx, true, 0L, null);
    }

    public WritableImage renderPageFxImage(Path pdfPath,
                                           int pageIndex,
                                           int targetWidthPx,
                                           long expectedGeneration,
                                           BooleanSupplier cancelled) throws IOException {
        return renderPageFxImageInternal(pdfPath, pageIndex, targetWidthPx, false, expectedGeneration, cancelled);
    }

    private WritableImage renderPageFxImageInternal(Path pdfPath,
                                                    int pageIndex,
                                                    int targetWidthPx,
                                                    boolean captureCurrentGen,
                                                    long expectedGen,
                                                    BooleanSupplier cancelled) throws IOException {
        long gen = captureCurrentGen ? renderGeneration.get() : expectedGen;
        if (isAborted(gen, cancelled)) {
            return null;
        }
        if (pdfPath == null) {
            throw new IOException("PDF path cannot be null.");
        }
        Path normalized = pdfPath.toAbsolutePath().normalize();
        int safePage = Math.max(0, pageIndex);
        int bucket = toWidthBucket(targetWidthPx);
        long fastMtime = resolveFreshMtimeForCacheHit(normalized);
        if (fastMtime >= 0L) {
            PdfPageCache.PageCacheKey fastKey = new PdfPageCache.PageCacheKey(normalized, fastMtime, safePage, bucket);
            synchronized (pageCache) {
                if (isAborted(gen, cancelled)) {
                    return null;
                }
                WritableImage cached = pageCache.get(fastKey);
                if (cached != null) {
                    return cached;
                }
            }
        }
        normalized = validatePdfPath(pdfPath);
        long mtime = readModifiedMillis(normalized);
        statCache.put(normalized, new StatEntry(mtime, System.nanoTime()));
        if (captureCurrentGen) {
            gen = renderGeneration.get();
        }
        if (isAborted(gen, cancelled)) {
            return null;
        }
        PdfPageCache.PageCacheKey key = new PdfPageCache.PageCacheKey(normalized, mtime, safePage, bucket);

        synchronized (pageCache) {
            if (isAborted(gen, cancelled)) {
                return null;
            }
            WritableImage cached = pageCache.get(key);
            if (cached != null) {
                return cached;
            }
        }

        for (int attempt = 0; attempt < 2; attempt++) {
            if (isAborted(gen, cancelled)) {
                return null;
            }
            PdfDocHandle handle = acquireDocHandle(normalized, mtime, gen, cancelled);
            if (handle == null) {
                return null;
            }
            synchronized (handle.renderLock) {
                if (handle.closed) {
                    continue;
                }
                if (isAborted(gen, cancelled)) {
                    return null;
                }
                synchronized (pageCache) {
                    if (isAborted(gen, cancelled)) {
                        return null;
                    }
                    WritableImage rechecked = pageCache.get(key);
                    if (rechecked != null) {
                        return rechecked;
                    }
                }
                BufferedImage buffered = renderWithHandle(handle, safePage, bucket);
                WritableImage fxImage;
                try {
                    if (isAborted(gen, cancelled)) {
                        return null;
                    }
                    fxImage = toWritableImage(buffered);
                } finally {
                    buffered.flush();
                }
                long estimateBytes = (long) buffered.getWidth() * buffered.getHeight() * 4L;
                synchronized (pageCache) {
                    if (isAborted(gen, cancelled)) {
                        return null;
                    }
                    pageCache.put(key, fxImage, estimateBytes);
                }
                return fxImage;
            }
        }
        throw new IOException("Could not open PDF document for rendering.");
    }

    public void evictFile(Path pdfPath) {
        if (pdfPath == null) {
            return;
        }
        Path normalized = pdfPath.toAbsolutePath().normalize();
        statCache.remove(normalized);
        synchronized (metadataLock) {
            metadataCache.remove(normalized);
        }
        pageCache.evictFile(normalized);
        PdfDocHandle removed;
        synchronized (docsLock) {
            removed = openDocs.remove(normalized);
        }
        if (removed != null) {
            removed.closeQuietly();
        }
    }

    public CompletableFuture<Void> invalidateAndClearAsync() {
        synchronized (pageCache) {
            renderGeneration.incrementAndGet();
            pageCache.clear();
        }
        synchronized (metadataLock) {
            metadataCache.clear();
        }
        statCache.clear();
        List<PdfDocHandle> toClose;
        synchronized (docsLock) {
            toClose = new ArrayList<>(openDocs.values());
            openDocs.clear();
        }
        if (toClose.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> future = new CompletableFuture<>();
        pendingCloses.add(future);
        Runnable closeTask = () -> {
            try {
                for (PdfDocHandle handle : toClose) {
                    handle.closeQuietly();
                }
                future.complete(null);
            } catch (Throwable ex) {
                future.completeExceptionally(ex);
            } finally {
                pendingCloses.remove(future);
            }
        };
        try {
            AppExecutors.ioExecutor().execute(closeTask);
        } catch (Throwable rejected) {
            Thread fallback = new Thread(closeTask, "pdf-close-fallback");
            fallback.setDaemon(true);
            fallback.start();
        }
        return future;
    }

    public void clearCache() {
        synchronized (pageCache) {
            renderGeneration.incrementAndGet();
            pageCache.clear();
        }
        synchronized (metadataLock) {
            metadataCache.clear();
        }
        statCache.clear();
    }

    public void closeAllDocuments() {
        List<PdfDocHandle> toClose;
        synchronized (docsLock) {
            toClose = new ArrayList<>(openDocs.values());
            openDocs.clear();
        }
        for (PdfDocHandle handle : toClose) {
            handle.closeQuietly();
        }
    }

    @Override
    public void close() {
        closed = true;
        synchronized (pageCache) {
            renderGeneration.incrementAndGet();
            pageCache.clear();
        }
        synchronized (metadataLock) {
            metadataCache.clear();
        }
        statCache.clear();
        closeAllDocuments();
        CompletableFuture<?>[] remaining = pendingCloses.toArray(new CompletableFuture[0]);
        if (remaining.length > 0) {
            try {
                CompletableFuture.allOf(remaining).get(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (Exception ignored) {
            }
        }
    }

    public PdfPageCache getPageCache() {
        return pageCache;
    }

    public int getOpenDocsCount() {
        synchronized (docsLock) {
            return openDocs.size();
        }
    }

    public int getMetadataCacheCount() {
        synchronized (metadataLock) {
            return metadataCache.size();
        }
    }

    private BufferedImage renderWithHandle(PdfDocHandle handle, int pageIndex, int targetWidthPx) throws IOException {
        int count = handle.document.getNumberOfPages();
        if (count <= 0) {
            throw new IOException("PDF has no pages.");
        }
        int safePage = Math.max(0, Math.min(count - 1, pageIndex));
        PDPage page = handle.document.getPage(safePage);
        PageSize size = readPageSize(page);
        float scale = (float) (targetWidthPx / size.widthPt);
        if (scale <= 0f || Float.isNaN(scale) || Float.isInfinite(scale)) {
            scale = 1.0f;
        }
        double estWidth = size.widthPt * scale;
        double estHeight = size.heightPt * scale;
        double estPixels = estWidth * estHeight;
        if (estPixels > MAX_RENDER_PIXELS && estPixels > 0.0) {
            scale = (float) (scale * Math.sqrt(MAX_RENDER_PIXELS / estPixels));
        }
        return renderDocumentPage(handle.renderer, safePage, scale);
    }

    protected BufferedImage renderDocumentPage(PDFRenderer renderer, int pageIndex, float scale) throws IOException {
        return renderer.renderImage(pageIndex, scale, ImageType.RGB);
    }

    private PdfMetadata extractMetadata(PDDocument doc, long lastModifiedMillis) throws IOException {
        int count = doc.getNumberOfPages();
        if (count <= 0) {
            throw new IOException("PDF has no pages.");
        }
        double[] ratios = new double[count];
        for (int i = 0; i < count; i++) {
            PageSize size = readPageSize(doc.getPage(i));
            double ratio = size.heightPt / size.widthPt;
            ratios[i] = Math.max(0.35, Math.min(3.0, ratio));
        }
        return new PdfMetadata(count, ratios, lastModifiedMillis);
    }

    private PageSize readPageSize(PDPage page) {
        PDRectangle box = page.getCropBox();
        if (box == null) {
            box = page.getMediaBox();
        }
        double w = box != null ? box.getWidth() : 612.0;
        double h = box != null ? box.getHeight() : 792.0;
        if (w <= 0.0 || h <= 0.0) {
            w = 612.0;
            h = 792.0;
        }
        int rot = ((page.getRotation() % 360) + 360) % 360;
        if (rot == 90 || rot == 270) {
            return new PageSize(h, w);
        }
        return new PageSize(w, h);
    }

    private WritableImage toWritableImage(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage rgbImage = source;
        if (source.getType() != BufferedImage.TYPE_INT_RGB
                || !(source.getRaster().getDataBuffer() instanceof DataBufferInt)) {
            rgbImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = rgbImage.createGraphics();
            try {
                g.drawImage(source, 0, 0, null);
            } finally {
                g.dispose();
            }
        }
        int[] pixels = ((DataBufferInt) rgbImage.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] |= 0xFF000000;
        }
        WritableImage fxImage = new WritableImage(width, height);
        fxImage.getPixelWriter().setPixels(0, 0, width, height, PixelFormat.getIntArgbPreInstance(), pixels, 0, width);
        return fxImage;
    }

    private PdfDocHandle peekOpenHandle(Path normalized, long mtime) {
        synchronized (docsLock) {
            PdfDocHandle existing = openDocs.get(normalized);
            if (existing != null && existing.lastModifiedMillis == mtime && !existing.closed) {
                return existing;
            }
            return null;
        }
    }

    private PdfDocHandle acquireDocHandle(Path normalized,
                                         long mtime,
                                         long expectedGen,
                                         BooleanSupplier cancelled) throws IOException {
        if (isAborted(expectedGen, cancelled)) {
            return null;
        }
        PdfDocHandle stale = null;
        synchronized (docsLock) {
            if (isAborted(expectedGen, cancelled)) {
                return null;
            }
            PdfDocHandle existing = openDocs.get(normalized);
            if (existing != null) {
                if (existing.lastModifiedMillis == mtime && !existing.closed) {
                    return existing;
                }
                openDocs.remove(normalized);
                stale = existing;
            }
        }
        if (stale != null) {
            stale.closeQuietly();
            pageCache.evictFile(normalized);
        }

        if (isAborted(expectedGen, cancelled)) {
            return null;
        }
        PDDocument loaded = loadDocument(normalized);
        PdfDocHandle created = new PdfDocHandle(mtime, loaded);
        List<PdfDocHandle> evicted = new ArrayList<>();
        PdfDocHandle result = created;
        synchronized (docsLock) {
            if (isAborted(expectedGen, cancelled)) {
                evicted.add(created);
                result = null;
            } else {
                PdfDocHandle racing = openDocs.get(normalized);
                if (racing != null && racing.lastModifiedMillis == mtime && !racing.closed) {
                    evicted.add(created);
                    result = racing;
                } else {
                    if (racing != null) {
                        openDocs.remove(normalized);
                        evicted.add(racing);
                    }
                    openDocs.put(normalized, created);
                    while (openDocs.size() > MAX_OPEN_DOCS) {
                        Iterator<Map.Entry<Path, PdfDocHandle>> it = openDocs.entrySet().iterator();
                        if (!it.hasNext()) {
                            break;
                        }
                        Map.Entry<Path, PdfDocHandle> eldest = it.next();
                        if (eldest.getValue() == created) {
                            break;
                        }
                        evicted.add(eldest.getValue());
                        it.remove();
                    }
                }
            }
        }
        for (PdfDocHandle handle : evicted) {
            handle.closeQuietly();
        }
        return result;
    }

    private PDDocument loadDocument(Path normalized) throws IOException {
        return Loader.loadPDF(
                normalized.toFile(),
                MemoryUsageSetting.setupMixed(MAX_PDF_STREAM_MEMORY_BYTES).streamCache
        );
    }

    private Path validatePdfPath(Path pdfPath) throws IOException {
        if (pdfPath == null) {
            throw new IOException("PDF path cannot be null.");
        }
        Path normalized = pdfPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IOException("PDF file does not exist: " + normalized.getFileName());
        }
        return normalized;
    }

    private long resolveFreshMtimeForCacheHit(Path normalized) {
        StatEntry entry = statCache.get(normalized);
        if (entry == null) {
            return -1L;
        }
        if (System.nanoTime() - entry.checkedAtNanos < STAT_CACHE_TTL_NANOS) {
            return entry.lastModifiedMillis;
        }
        return -1L;
    }

    private long readModifiedMillis(Path normalized) {
        try {
            return Files.getLastModifiedTime(normalized).toMillis();
        } catch (IOException ex) {
            return 0L;
        }
    }

    private int clampWidth(int widthPx) {
        return Math.max(MIN_WIDTH_PX, Math.min(MAX_WIDTH_PX, widthPx));
    }

    public static int toWidthBucket(int targetWidthPx) {
        int clamped = Math.max(MIN_WIDTH_PX, Math.min(MAX_WIDTH_PX, targetWidthPx));
        int bucket = ((clamped + 63) / 128) * 128;
        if (bucket < 256) {
            bucket = 256;
        }
        if (bucket > MAX_WIDTH_PX) {
            bucket = MAX_WIDTH_PX;
        }
        return bucket;
    }

    private static final class PageSize {
        final double widthPt;
        final double heightPt;

        PageSize(double widthPt, double heightPt) {
            this.widthPt = widthPt;
            this.heightPt = heightPt;
        }
    }
}
