package com.calendarorganizer.course;

import com.calendarorganizer.service.AppExecutors;
import javafx.scene.image.WritableImage;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfRenderServiceTest {

    @AfterEach
    void tearDown() {
        AppExecutors.shutdown();
    }

    @Test
    void staleGenerationRenderDoesNotRepopulatePageCacheAndInvalidateReturnsWithoutBlocking(@TempDir Path tempDir)
            throws Exception {
        Path pdf = createSamplePdf(tempDir.resolve("concurrent.pdf"), 2);
        CountDownLatch renderEntered = new CountDownLatch(1);
        CountDownLatch releaseRender = new CountDownLatch(1);

        PdfRenderService service = new PdfRenderService() {
            @Override
            protected BufferedImage renderDocumentPage(PDFRenderer renderer, int pageIndex, float scale) throws IOException {
                renderEntered.countDown();
                try {
                    if (!releaseRender.await(5, TimeUnit.SECONDS)) {
                        throw new IOException("Timed out waiting to release render");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", ex);
                }
                return super.renderDocumentPage(renderer, pageIndex, scale);
            }
        };

        try {
            CompletableFuture<WritableImage> inFlight = CompletableFuture.supplyAsync(() -> {
                try {
                    return service.renderPageFxImage(pdf, 0, 512);
                } catch (IOException ex) {
                    throw new RuntimeException(ex);
                }
            }, AppExecutors.renderExecutor());

            assertTrue(renderEntered.await(5, TimeUnit.SECONDS));

            long startNanos = System.nanoTime();
            CompletableFuture<Void> clearFuture = service.invalidateAndClearAsync();
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

            assertTrue(elapsedMs < 500, "invalidateAndClearAsync must not block on renderLock, took " + elapsedMs + "ms");
            assertEquals(1L, service.getRenderGeneration());
            assertEquals(0, service.getPageCache().size());

            releaseRender.countDown();

            WritableImage staleResult = inFlight.get(5, TimeUnit.SECONDS);
            assertNull(staleResult);
            clearFuture.get(5, TimeUnit.SECONDS);
            assertEquals(0, service.getPageCache().size());
            assertEquals(0L, service.getPageCache().currentBytes());
        } finally {
            service.close();
        }
    }

    @Test
    void multiRoundConcurrentRenderAndInvalidateNeverLeaksIntoPageCache(@TempDir Path tempDir) throws Exception {
        Path pdf = createSamplePdf(tempDir.resolve("toctou-race.pdf"), 1);
        AtomicReference<CountDownLatch> enteredRef = new AtomicReference<>(new CountDownLatch(1));

        PdfRenderService service = new PdfRenderService() {
            @Override
            protected BufferedImage renderDocumentPage(PDFRenderer renderer, int pageIndex, float scale) throws IOException {
                CountDownLatch latch = enteredRef.get();
                if (latch != null) {
                    latch.countDown();
                }
                return super.renderDocumentPage(renderer, pageIndex, scale);
            }
        };

        int rounds = 1500;
        int totalLeaks = 0;
        try {
            for (int round = 0; round < rounds; round++) {
                CountDownLatch entered = new CountDownLatch(1);
                enteredRef.set(entered);

                CompletableFuture<WritableImage> renderFuture = CompletableFuture.supplyAsync(() -> {
                    try {
                        return service.renderPageFxImage(pdf, 0, 240);
                    } catch (IOException ex) {
                        throw new RuntimeException(ex);
                    }
                }, AppExecutors.renderExecutor());

                assertTrue(entered.await(5, TimeUnit.SECONDS), "renderDocumentPage did not enter at round " + round);

                CompletableFuture<Void> clearFuture = service.invalidateAndClearAsync();
                renderFuture.get(5, TimeUnit.SECONDS);
                clearFuture.get(5, TimeUnit.SECONDS);

                if (service.getPageCache().size() != 0 || service.getPageCache().currentBytes() != 0L) {
                    totalLeaks++;
                }
            }
            assertEquals(0, totalLeaks, "Post-clear PdfPageCache leak detected");
            assertEquals(0, service.getPageCache().size());
            assertEquals(0L, service.getPageCache().currentBytes());
        } finally {
            service.close();
        }
    }

    @Test
    void preGenerationMismatchAndCancellationAbortBeforeOpeningPdfOrCaching(@TempDir Path tempDir) throws Exception {
        Path pdf = createSamplePdf(tempDir.resolve("pre-gen.pdf"), 2);
        AtomicInteger renderCalls = new AtomicInteger(0);
        PdfRenderService service = new PdfRenderService() {
            @Override
            protected BufferedImage renderDocumentPage(PDFRenderer renderer, int pageIndex, float scale) throws IOException {
                renderCalls.incrementAndGet();
                return super.renderDocumentPage(renderer, pageIndex, scale);
            }
        };

        try {
            long staleGen = service.getRenderGeneration();
            service.invalidateAndClearAsync().get(5, TimeUnit.SECONDS);

            assertNull(service.inspectPdf(pdf, staleGen, () -> false));
            assertEquals(0, service.getMetadataCacheCount());
            assertEquals(0, service.getOpenDocsCount());

            assertNull(service.renderPageFxImage(pdf, 0, 512, staleGen, () -> false));
            assertEquals(0, renderCalls.get());
            assertEquals(0, service.getOpenDocsCount());
            assertEquals(0, service.getPageCache().size());

            long currentGen = service.getRenderGeneration();
            assertNull(service.inspectPdf(pdf, currentGen, () -> true));
            assertEquals(0, service.getMetadataCacheCount());
            assertEquals(0, service.getOpenDocsCount());

            assertNull(service.renderPageFxImage(pdf, 0, 512, currentGen, () -> true));
            assertEquals(0, renderCalls.get());
            assertEquals(0, service.getOpenDocsCount());
            assertEquals(0, service.getPageCache().size());
        } finally {
            service.close();
        }
    }

    private Path createSamplePdf(Path target, int pageCount) throws IOException {
        List<String> objs = new ArrayList<>();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pageCount; i++) {
            if (i > 0) {
                kids.append(' ');
            }
            kids.append(3 + i).append(" 0 R");
        }
        int contentId = 3 + pageCount;
        int fontId = contentId + 1;
        objs.add("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n");
        objs.add("2 0 obj << /Type /Pages /Kids [" + kids + "] /Count " + pageCount + " >> endobj\n");
        for (int i = 0; i < pageCount; i++) {
            objs.add((3 + i) + " 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
                    + "/Contents " + contentId + " 0 R /Resources << /Font << /F1 " + fontId + " 0 R >> >> >> endobj\n");
        }
        objs.add(contentId + " 0 obj << /Length 49 >> stream\nBT /F1 24 Tf 72 700 Td (Render Guard Test) Tj ET\nendstream endobj\n");
        objs.add(fontId + " 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n");

        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        for (String obj : objs) {
            offsets.add(pdf.length());
            pdf.append(obj);
        }
        int xrefPos = pdf.length();
        pdf.append("xref\n0 ").append(objs.size() + 1).append("\n0000000000 65535 f \n");
        for (int offset : offsets) {
            pdf.append(String.format("%010d 00000 n \n", offset));
        }
        pdf.append("trailer << /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n")
                .append(xrefPos).append("\n%%EOF\n");
        Files.writeString(target, pdf.toString(), StandardCharsets.US_ASCII);
        return target;
    }
}
