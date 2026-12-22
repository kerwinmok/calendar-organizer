package com.calendarorganizer.service;

import com.calendarorganizer.ics.IcsExporter;
import com.calendarorganizer.ics.IcsParser;
import com.calendarorganizer.llm.GeminiProvider;
import com.calendarorganizer.llm.OllamaProvider;
import com.calendarorganizer.llm.ParserMode;
import com.calendarorganizer.llm.ScheduleParserService;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventCategory;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.model.RecurringRule;
import com.calendarorganizer.parser.ParseResultMapper;
import com.calendarorganizer.parser.RuleParser;
import com.calendarorganizer.scheduler.Scheduler;
import com.calendarorganizer.storage.CalendarRepository;
import com.calendarorganizer.storage.DatabaseManager;
import com.calendarorganizer.storage.StorageStats;
import com.calendarorganizer.timer.PomodoroSettings;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalendarServiceTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 16);

    private DatabaseManager db;
    private CalendarService service;

    @BeforeEach
    void setUp(@TempDir Path tempDir) {
        db = new DatabaseManager(tempDir.resolve("calendar.db"));
        db.initialize();
        CalendarRepository repo = new CalendarRepository(db);
        ScheduleParserService parserService = new ScheduleParserService(
                new RuleParser(),
                new OllamaProvider("http://127.0.0.1:1", "none", HttpClient.newHttpClient()),
                new GeminiProvider("", "gemini-flash-lite-latest", "http://127.0.0.1:1", HttpClient.newHttpClient())
        );
        service = new CalendarService(
                repo,
                parserService,
                new ParseResultMapper(),
                new Scheduler(),
                new IcsParser(ZoneId.of("America/Denver")),
                new IcsExporter()
        );
    }

    @Test
    void pomodoroSettingsDefaultRoundTripAndSurviveBadStoredValues() {
        assertEquals(PomodoroSettings.DEFAULTS, service.loadPomodoroSettings());

        PomodoroSettings custom = new PomodoroSettings(50L * 60L, 90L, 20L * 60L, 3, false);
        service.savePomodoroSettings(custom);
        assertEquals(custom, service.loadPomodoroSettings());

        CalendarRepository repo = new CalendarRepository(db);
        for (String bad : new String[]{"", "junk", "1,2,3", "a,b,c,d,true"}) {
            repo.savePreference("pomodoro_settings", bad);
            assertEquals(PomodoroSettings.DEFAULTS, service.loadPomodoroSettings(), "stored: " + bad);
        }
    }

    @AfterEach
    void tearDown() {
        if (service != null) {
            service.shutdown();
        } else if (db != null) {
            db.close();
        }
        AppExecutors.shutdown();
    }

    @Test
    void appliesSentencesCreatesEventsInLayersAndRoundTripsIcs(@TempDir Path tempDir) throws IOException {
        List<CalendarLayer> layers = service.findAllCalendars();
        long workId = layers.get(1).getId();
        long schoolId = layers.get(2).getId();

        ApplySentenceResult workRes = service.applySentence("i work mon-thurs 7-6pm", MONDAY, ParserMode.RULES, workId);
        assertEquals(1, workRes.getAddedRules());
        assertEquals(0, workRes.getUpdatedGoals());
        assertNull(workRes.getScheduleResult());

        ApplySentenceResult schoolRes = service.applySentence(
                "i'm busy at 8pm for 2 hours",
                MONDAY,
                ParserMode.RULES,
                schoolId
        );
        assertEquals(1, schoolRes.getAddedEvents());
        assertEquals(0, schoolRes.getUpdatedGoals());
        assertFalse(schoolRes.isUpdatedSleep());
        assertNull(schoolRes.getScheduleResult());

        List<CalendarEvent> allVisible = service.getVisibleEventsForWeek(
                MONDAY, service.findAllCalendars(), service.findAllRecurringRules()
        );
        assertEquals(5, allVisible.size());

        service.setOnlyCalendarVisible(schoolId);
        List<CalendarEvent> schoolOnly = service.getVisibleEventsForWeek(
                MONDAY, service.findAllCalendars(), service.findAllRecurringRules()
        );
        assertEquals(1, schoolOnly.size());
        assertEquals(schoolId, schoolOnly.get(0).getCalendarId());

        service.setAllCalendarsVisible(true);

        Path exported = tempDir.resolve("week.ics");
        service.exportIcsFile(exported);

        IcsImportSummary imported = service.importIcsFile(exported, workId);
        assertEquals(1, imported.getImportedEvents());
        assertEquals(1, imported.getImportedRules());

        service.saveTheme("paper");
        assertEquals("paper", service.loadTheme());

        StorageStats stats = service.optimizeAndCompact();
        assertTrue(stats.getDatabaseBytes() > 0L);

        int removedPast = service.clearPastEvents(MONDAY.plusDays(7));
        assertTrue(removedPast >= 1);
        assertEquals(0, service.getStorageStats().getEventCount());

        StorageStats resetStats = service.resetCalendarHistoryAndSettings();
        assertEquals(0, resetStats.getEventCount());
        assertEquals(0, resetStats.getRecurringRuleCount());
        assertEquals(3, service.findAllCalendars().size());
    }

    @Test
    void savesAndUpdatesManualEventAndRecurringRuleTimings() {
        CalendarEvent manual = service.saveManualEvent(CalendarEvent.create(
                "Lab Review",
                LocalDateTime.of(2026, 11, 18, 10, 0),
                LocalDateTime.of(2026, 11, 18, 11, 0),
                EventCategory.STUDY,
                EventSource.MANUAL
        ));
        assertTrue(manual.getId() > 0L);

        CalendarEvent moved = new CalendarEvent(
                manual.getId(),
                manual.getUid(),
                "Lab Review Updated",
                LocalDateTime.of(2026, 11, 18, 14, 0),
                LocalDateTime.of(2026, 11, 18, 15, 30),
                EventCategory.BUSY,
                EventSource.MANUAL,
                "Room 204"
        );
        service.updateEvent(moved);

        service.applySentence("i work mon 8-12pm", MONDAY, ParserMode.RULES);
        RecurringRule existingRule = service.findAllRecurringRules().get(0);
        RecurringRule updatedRule = new RecurringRule(
                existingRule.getId(),
                "Lab Duty",
                EnumSet.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY),
                LocalTime.of(9, 30),
                LocalTime.of(13, 0),
                EventCategory.WORK,
                existingRule.getStartDate(),
                existingRule.getEndDate()
        );
        service.updateRecurringRule(updatedRule);

        List<CalendarEvent> weekEvents = service.getEventsForWeek(MONDAY);
        List<CalendarEvent> manualEvents = weekEvents.stream()
                .filter(e -> e.getSource() == EventSource.MANUAL)
                .toList();
        assertEquals(1, manualEvents.size());
        assertEquals("Lab Review Updated", manualEvents.get(0).getTitle());
        assertEquals(LocalDateTime.of(2026, 11, 18, 14, 0), manualEvents.get(0).getStartTime());
        assertEquals(LocalDateTime.of(2026, 11, 18, 15, 30), manualEvents.get(0).getEndTime());

        List<CalendarEvent> recurringEvents = weekEvents.stream()
                .filter(e -> e.getSource() == EventSource.RECURRING)
                .toList();
        assertEquals(2, recurringEvents.size());
        assertEquals(DayOfWeek.TUESDAY, recurringEvents.get(0).getStartTime().getDayOfWeek());
        assertEquals(DayOfWeek.THURSDAY, recurringEvents.get(1).getStartTime().getDayOfWeek());
        assertEquals(LocalTime.of(9, 30), recurringEvents.get(0).getStartTime().toLocalTime());
        assertEquals(LocalTime.of(13, 0), recurringEvents.get(0).getEndTime().toLocalTime());
    }

    @Test
    void persistsAndClearsAiParserPreferences(@TempDir Path tempDir) {
        try (DatabaseManager localDb = new DatabaseManager(tempDir.resolve("ai.db"));
             CalendarService realService = new CalendarService(new CalendarRepository(localDb))) {
            localDb.initialize();

            assertFalse(realService.hasSavedGeminiApiKey());
            realService.saveGeminiApiKey("  sample-key-123  ");
            assertTrue(realService.hasSavedGeminiApiKey());

            realService.clearGeminiApiKey();
            assertFalse(realService.hasSavedGeminiApiKey());

            realService.saveOllamaSettings("http://127.0.0.1:11435", "qwen2.5");
            assertEquals("http://127.0.0.1:11435", realService.loadOllamaHost());
            assertEquals("qwen2.5", realService.loadOllamaModel());

            realService.saveOllamaSettings("", "");
            assertEquals(OllamaProvider.DEFAULT_MODEL, realService.loadOllamaModel());

            assertEquals("name_asc", realService.loadCourseSortOrder());
            realService.saveCourseSortOrder("oldest");
            assertEquals("oldest", realService.loadCourseSortOrder());
        }
    }

    @Test
    void appliesSentenceInAutoModeOnBackgroundExecutorWithoutDeadlock(@TempDir Path tempDir) throws Exception {
        try (DatabaseManager localDb = new DatabaseManager(tempDir.resolve("deadlock.db"));
             CalendarService realService = CalendarService.createWithGeminiKeySupplier(
                     new CalendarRepository(localDb),
                     () -> ""
             )) {
            localDb.initialize();
            realService.saveOllamaSettings("http://127.0.0.1:1", "llama3.2");

            CompletableFuture<ApplySentenceResult> future = CompletableFuture.supplyAsync(
                    () -> realService.applySentence("i work mon-thurs 7-6pm", MONDAY, ParserMode.AUTO),
                    CalendarService.backgroundExecutor()
            );
            try {
                ApplySentenceResult result = future.get(8, TimeUnit.SECONDS);
                assertEquals(1, result.getAddedRules());
                assertEquals("rules", result.getParseResult().getParserUsed());
                assertEquals(1, realService.findAllRecurringRules().size());
            } finally {
                if (!future.isDone()) {
                    future.cancel(true);
                }
                realService.shutdown();
            }
        }
    }

    @Test
    void shutdownTerminatesHttpClientAndExecutorAndAllowsLazyRecreation(@TempDir Path tempDir) throws Exception {
        CalendarService.shutdownHttp();
        waitUntilNoHttpWorkerThreads();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/tags", exchange -> {
            byte[] body = "{\"models\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.createContext("/api/generate", exchange -> {
            String innerJson = "{\"events\":[{\"title\":\"Sync\",\"date\":\"2026-11-16\",\"startTime\":\"14:00\",\"endTime\":\"15:00\",\"category\":\"BUSY\"}],\"recurringRules\":[],\"goals\":[]}";
            JsonObject wrapper = new JsonObject();
            wrapper.addProperty("response", innerJson);
            byte[] body = wrapper.toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.start();
        try {
            String hostUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            try (DatabaseManager localDb = new DatabaseManager(tempDir.resolve("http-lazy.db"));
                 CalendarService realService = new CalendarService(new CalendarRepository(localDb))) {
                localDb.initialize();
                assertFalse(hasLiveThreadPrefix("calendar-http-worker"));

                realService.saveOllamaSettings(hostUrl, "llama3.2");
                ApplySentenceResult first = realService.applySentence("sync at 2pm", MONDAY, ParserMode.OLLAMA);
                assertEquals(1, first.getAddedEvents());
                assertTrue(hasLiveThreadPrefix("calendar-http-worker"));

                realService.shutdown();
                waitUntilNoHttpWorkerThreads();
                assertFalse(hasLiveThreadPrefix("calendar-http-worker"));

                ApplySentenceResult second = realService.applySentence("sync at 2pm", MONDAY, ParserMode.OLLAMA);
                assertEquals(1, second.getAddedEvents());
            }
        } finally {
            server.stop(0);
            CalendarService.shutdownHttp();
        }
    }

    @Test
    void executesAsyncPersistenceHelpersOnIoExecutor() throws Exception {
        CalendarEvent saved = service.saveManualEventAsync(CalendarEvent.create(
                "Async Study",
                LocalDateTime.of(2026, 11, 18, 9, 0),
                LocalDateTime.of(2026, 11, 18, 10, 0),
                EventCategory.STUDY,
                EventSource.MANUAL
        )).get(5, TimeUnit.SECONDS);
        assertTrue(saved.getId() > 0L);

        CalendarEvent updated = new CalendarEvent(
                saved.getId(),
                saved.getUid(),
                "Async Study Updated",
                saved.getStartTime(),
                saved.getEndTime(),
                EventCategory.STUDY,
                EventSource.MANUAL,
                "Updated"
        );
        service.updateEventAsync(updated).get(5, TimeUnit.SECONDS);

        List<CalendarEvent> visible = service.getVisibleEventsForWeekAsync(MONDAY).get(5, TimeUnit.SECONDS);
        assertEquals(1, visible.size());
        assertEquals("Async Study Updated", visible.get(0).getTitle());

        service.saveThemeAsync("paper").get(5, TimeUnit.SECONDS);
        assertEquals("paper", service.loadThemeAsync().get(5, TimeUnit.SECONDS));

        service.saveOllamaSettingsAsync("http://127.0.0.1:11434", "llama3.2").get(5, TimeUnit.SECONDS);
        assertEquals("http://127.0.0.1:11434", service.loadOllamaHostAsync().get(5, TimeUnit.SECONDS));
        assertEquals("llama3.2", service.loadOllamaModelAsync().get(5, TimeUnit.SECONDS));

        StorageStats stats = service.getStorageStatsAsync().get(5, TimeUnit.SECONDS);
        assertEquals(1, stats.getEventCount());

        service.deleteEventAsync(saved.getId()).get(5, TimeUnit.SECONDS);
        assertEquals(0, service.optimizeAndCompactAsync().get(5, TimeUnit.SECONDS).getEventCount());
    }

    @Test
    void loadsDefaultsAndPersistsTimeFormatPreference() {
        assertTrue(service.loadUse24HourFormat());
        service.saveUse24HourFormat(false);
        assertFalse(service.loadUse24HourFormat());
        service.saveUse24HourFormat(true);
        assertTrue(service.loadUse24HourFormat());
    }

    private static void waitUntilNoHttpWorkerThreads() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline && hasLiveThreadPrefix("calendar-http-worker")) {
            Thread.sleep(20);
        }
    }

    private static boolean hasLiveThreadPrefix(String prefix) {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
