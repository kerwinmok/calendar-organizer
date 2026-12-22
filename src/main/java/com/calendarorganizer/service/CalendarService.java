package com.calendarorganizer.service;

import com.calendarorganizer.ics.IcsExporter;
import com.calendarorganizer.ics.IcsParseResult;
import com.calendarorganizer.ics.IcsParser;
import com.calendarorganizer.llm.GeminiProvider;
import com.calendarorganizer.llm.OllamaProvider;
import com.calendarorganizer.llm.ParserMode;
import com.calendarorganizer.llm.ScheduleParserService;
import com.calendarorganizer.model.CalendarEvent;
import com.calendarorganizer.model.CalendarLayer;
import com.calendarorganizer.model.EventColor;
import com.calendarorganizer.model.EventSource;
import com.calendarorganizer.model.RecurringRule;
import com.calendarorganizer.model.ScheduleGoal;
import com.calendarorganizer.model.SchedulePreferences;
import com.calendarorganizer.parser.ParseResult;
import com.calendarorganizer.parser.ParseResultMapper;
import com.calendarorganizer.parser.RuleParser;
import com.calendarorganizer.scheduler.ScheduleResult;
import com.calendarorganizer.scheduler.Scheduler;
import com.calendarorganizer.storage.CalendarRepository;
import com.calendarorganizer.storage.StorageStats;
import com.calendarorganizer.timer.PomodoroSettings;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public class CalendarService implements AutoCloseable {

    private static final String PREF_GEMINI_API_KEY = "gemini_api_key";
    private static final String PREF_OLLAMA_HOST = "ollama_host";
    private static final String PREF_OLLAMA_MODEL = "ollama_model";
    private static final String PREF_COURSE_SORT = "course_sort_order";
    private static final String PREF_WORKSPACE_LAYOUT = "workspace_layout";
    private static final String PREF_TIME_FORMAT_24H = "time_format_24h";
    private static final String PREF_POMODORO = "pomodoro_settings";

    private static final Object HTTP_CLIENT_LOCK = new Object();
    private static ThreadPoolExecutor httpExecutor;
    private static volatile HttpClient lazyHttpClient;

    private static final int MAX_CACHED_WEEKS = 16;

    private final CalendarRepository repository;
    private final ScheduleParserService parserService;
    private final ParseResultMapper mapper;
    private final Scheduler scheduler;
    private final IcsParser icsParser;
    private final IcsExporter icsExporter;
    private final Object cacheLock = new Object();
    private List<CalendarLayer> cachedCalendars;
    private List<RecurringRule> cachedRecurringRules;
    private final Map<LocalDate, List<CalendarEvent>> cachedWeekEvents = new LinkedHashMap<>(24, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<LocalDate, List<CalendarEvent>> eldest) {
            return size() > MAX_CACHED_WEEKS;
        }
    };

    public CalendarService(CalendarRepository repository) {
        this(repository, createSharedParserService(
                repository,
                () -> resolvePreferenceOrEnv(repository, PREF_GEMINI_API_KEY, "GEMINI_API_KEY", "")
        ));
    }

    static CalendarService createWithGeminiKeySupplier(CalendarRepository repository,
                                                       Supplier<String> geminiApiKeySupplier) {
        return new CalendarService(repository, createSharedParserService(repository, geminiApiKeySupplier));
    }

    private CalendarService(CalendarRepository repository, ScheduleParserService parserService) {
        this(
                repository,
                parserService,
                new ParseResultMapper(),
                new Scheduler(),
                new IcsParser(),
                new IcsExporter()
        );
    }

    private static ThreadPoolExecutor createHttpExecutor() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                1,
                2,
                30L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                runnable -> {
                    Thread thread = new Thread(runnable, "calendar-http-worker");
                    thread.setDaemon(true);
                    return thread;
                }
        );
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private static HttpClient getOrCreateHttpClient() {
        HttpClient client = lazyHttpClient;
        if (client != null) {
            return client;
        }
        synchronized (HTTP_CLIENT_LOCK) {
            if (lazyHttpClient == null) {
                if (httpExecutor == null || httpExecutor.isShutdown()) {
                    httpExecutor = createHttpExecutor();
                }
                lazyHttpClient = HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(3))
                        .executor(httpExecutor)
                        .build();
            }
            return lazyHttpClient;
        }
    }

    public static void shutdownHttp() {
        HttpClient clientToClose;
        ThreadPoolExecutor executorToClose;
        synchronized (HTTP_CLIENT_LOCK) {
            clientToClose = lazyHttpClient;
            lazyHttpClient = null;
            executorToClose = httpExecutor;
            httpExecutor = null;
        }
        if (clientToClose != null) {
            clientToClose.shutdownNow();
        }
        if (executorToClose != null) {
            executorToClose.shutdownNow();
            try {
                executorToClose.awaitTermination(2L, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static ScheduleParserService createSharedParserService(CalendarRepository repository,
                                                                     Supplier<String> geminiApiKeySupplier) {
        return new ScheduleParserService(
                new RuleParser(),
                new OllamaProvider(
                        () -> resolvePreferenceOrEnv(repository, PREF_OLLAMA_HOST, "OLLAMA_HOST", OllamaProvider.DEFAULT_HOST),
                        () -> resolvePreferenceOrEnv(repository, PREF_OLLAMA_MODEL, "OLLAMA_MODEL", OllamaProvider.DEFAULT_MODEL),
                        CalendarService::getOrCreateHttpClient
                ),
                new GeminiProvider(
                        geminiApiKeySupplier != null ? geminiApiKeySupplier : () -> "",
                        () -> resolveEnv("GEMINI_MODEL", GeminiProvider.DEFAULT_MODEL),
                        GeminiProvider.DEFAULT_BASE_URL,
                        CalendarService::getOrCreateHttpClient
                )
        );
    }

    private static String resolvePreferenceOrEnv(CalendarRepository repository,
                                                 String prefKey,
                                                 String envKey,
                                                 String fallback) {
        String saved = repository.loadPreference(prefKey, "");
        if (saved != null && !saved.isBlank()) {
            return saved.trim();
        }
        return resolveEnv(envKey, fallback);
    }

    private static String resolveEnv(String envKey, String fallback) {
        String envVal = System.getenv(envKey);
        if (envVal != null && !envVal.isBlank()) {
            return envVal.trim();
        }
        return fallback;
    }

    public static Executor backgroundExecutor() {
        return AppExecutors.ioExecutor();
    }

    public CalendarService(CalendarRepository repository,
                           ScheduleParserService parserService,
                           ParseResultMapper mapper,
                           Scheduler scheduler,
                           IcsParser icsParser,
                           IcsExporter icsExporter) {
        this.repository = repository;
        this.parserService = parserService;
        this.mapper = mapper;
        this.scheduler = scheduler;
        this.icsParser = icsParser;
        this.icsExporter = icsExporter;
    }

    public LocalDate weekStartOf(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    public ApplySentenceResult applySentence(String sentence, LocalDate referenceDate, ParserMode mode) {
        return applySentence(sentence, referenceDate, mode, 1L);
    }

    public ApplySentenceResult applySentence(String sentence,
                                             LocalDate referenceDate,
                                             ParserMode mode,
                                             long targetCalendarId) {
        long safeCalendarId = targetCalendarId;
        if (safeCalendarId <= 0L) {
            safeCalendarId = 1L;
        }
        ParseResult parseResult = parserService.parse(sentence, referenceDate, mode);
        List<CalendarEvent> mappedEvents = mapper.toEvents(parseResult, referenceDate);
        List<CalendarEvent> targetedEvents = new ArrayList<>(mappedEvents.size());
        for (CalendarEvent event : mappedEvents) {
            targetedEvents.add(event.withCalendarId(safeCalendarId));
        }
        List<RecurringRule> mappedRules = mapper.toRecurringRules(parseResult);
        List<RecurringRule> targetedRules = new ArrayList<>(mappedRules.size());
        for (RecurringRule rule : mappedRules) {
            targetedRules.add(rule.withCalendarId(safeCalendarId));
        }

        repository.saveEvents(targetedEvents);
        repository.saveRecurringRules(targetedRules);
        invalidateCache();

        return new ApplySentenceResult(
                parseResult,
                targetedEvents.size(),
                targetedRules.size(),
                0,
                false,
                null
        );
    }

    public ScheduleResult rescheduleWeek(LocalDate weekStart) {
        repository.deleteScheduledEventsInRange(weekStart.atStartOfDay(), weekStart.plusDays(7).atStartOfDay());
        List<CalendarEvent> existing = repository.findEventsInRange(
                weekStart.minusDays(1).atStartOfDay(),
                weekStart.plusDays(8).atStartOfDay()
        );
        List<RecurringRule> rules = repository.findAllRecurringRules();
        List<ScheduleGoal> goals = repository.findAllGoals();
        SchedulePreferences prefs = repository.loadPreferences();

        ScheduleResult result = scheduler.scheduleWeek(weekStart, existing, rules, goals, prefs);
        repository.saveEvents(result.getScheduledEvents());
        invalidateCache();
        return result;
    }

    public void invalidateCache() {
        synchronized (cacheLock) {
            cachedCalendars = null;
            cachedRecurringRules = null;
            cachedWeekEvents.clear();
        }
    }

    void invalidateCacheForTest() {
        invalidateCache();
    }

    public List<CalendarEvent> getEventsForWeek(LocalDate weekStart) {
        return getEventsForWeek(weekStart, findAllRecurringRules());
    }

    public List<CalendarEvent> getEventsForWeek(LocalDate weekStart, List<RecurringRule> preloadedRules) {
        boolean canUseCache = false;
        synchronized (cacheLock) {
            if (preloadedRules == null || preloadedRules == cachedRecurringRules) {
                canUseCache = true;
                List<CalendarEvent> cached = cachedWeekEvents.get(weekStart);
                if (cached != null) {
                    return cached;
                }
            }
        }
        List<CalendarEvent> combined = new ArrayList<>();
        combined.addAll(repository.findEventsInRange(
                weekStart.atStartOfDay(),
                weekStart.plusDays(7).atStartOfDay()
        ));
        LocalDate weekEndDay = weekStart.plusDays(6);
        List<RecurringRule> rules;
        if (preloadedRules != null) {
            rules = preloadedRules;
        } else {
            rules = List.of();
        }
        for (RecurringRule rule : rules) {
            combined.addAll(rule.expandForRange(weekStart, weekEndDay));
        }
        combined.sort(Comparator.comparing(CalendarEvent::getStartTime).thenComparing(CalendarEvent::getEndTime));
        List<CalendarEvent> snapshot = List.copyOf(combined);
        if (canUseCache) {
            synchronized (cacheLock) {
                if (preloadedRules == null || preloadedRules == cachedRecurringRules) {
                    cachedWeekEvents.put(weekStart, snapshot);
                }
            }
        }
        return snapshot;
    }

    public List<CalendarEvent> getVisibleEventsForWeek(LocalDate weekStart,
                                                       List<CalendarLayer> calendars,
                                                       List<RecurringRule> preloadedRules) {
        List<CalendarEvent> all = getEventsForWeek(weekStart, preloadedRules);
        if (calendars == null || calendars.isEmpty()) {
            return all;
        }
        Set<Long> knownIds = new HashSet<>();
        Set<Long> visibleIds = new HashSet<>();
        for (CalendarLayer layer : calendars) {
            knownIds.add(layer.getId());
            if (layer.isVisible()) {
                visibleIds.add(layer.getId());
            }
        }
        List<CalendarEvent> filtered = new ArrayList<>();
        for (CalendarEvent event : all) {
            long cid = event.getCalendarId();
            if (!knownIds.contains(cid) || visibleIds.contains(cid)) {
                filtered.add(event);
            }
        }
        return filtered;
    }

    public IcsImportSummary importIcsFile(Path file) throws IOException {
        return importIcsFile(file, 1L);
    }

    public IcsImportSummary importIcsFile(Path file, long calendarId) throws IOException {
        IcsParseResult parsed = icsParser.parseFile(file);
        return persistIcsResult(parsed, calendarId);
    }

    public IcsImportSummary importIcsText(String icsText) {
        return importIcsText(icsText, 1L);
    }

    public IcsImportSummary importIcsText(String icsText, long calendarId) {
        IcsParseResult parsed = icsParser.parseText(icsText);
        return persistIcsResult(parsed, calendarId);
    }

    private IcsImportSummary persistIcsResult(IcsParseResult parsed, long calendarId) {
        long safeCalendarId = calendarId;
        if (safeCalendarId <= 0L) {
            safeCalendarId = 1L;
        }
        List<CalendarEvent> targetedEvents = new ArrayList<>(parsed.getEvents().size());
        for (CalendarEvent event : parsed.getEvents()) {
            targetedEvents.add(event.withCalendarId(safeCalendarId));
        }
        List<RecurringRule> targetedRules = new ArrayList<>(parsed.getRecurringRules().size());
        for (RecurringRule rule : parsed.getRecurringRules()) {
            targetedRules.add(rule.withCalendarId(safeCalendarId));
        }
        repository.upsertEventsByUid(targetedEvents);
        repository.saveRecurringRules(targetedRules);
        invalidateCache();
        return new IcsImportSummary(targetedEvents.size(), targetedRules.size(), parsed.getWarnings());
    }

    public void exportIcsFile(Path targetFile) throws IOException {
        List<CalendarEvent> events = repository.findAllEvents();
        List<RecurringRule> rules = repository.findAllRecurringRules();
        icsExporter.exportToFile(events, rules, targetFile);
    }

    public List<RecurringRule> findAllRecurringRules() {
        synchronized (cacheLock) {
            if (cachedRecurringRules != null) {
                return cachedRecurringRules;
            }
        }
        List<RecurringRule> loaded = List.copyOf(repository.findAllRecurringRules());
        synchronized (cacheLock) {
            if (cachedRecurringRules == null) {
                cachedRecurringRules = loaded;
            }
            return cachedRecurringRules;
        }
    }

    public List<ScheduleGoal> findAllGoals() {
        return repository.findAllGoals();
    }

    public SchedulePreferences loadPreferences() {
        return repository.loadPreferences();
    }

    public void updateSleepTime(LocalTime sleepTime) {
        SchedulePreferences current = repository.loadPreferences();
        repository.savePreferences(new SchedulePreferences(sleepTime, current.getSleepDurationHours()));
    }

    public void deleteEvent(long id) {
        repository.deleteEvent(id);
        invalidateCache();
    }

    public CalendarEvent saveManualEvent(CalendarEvent event) {
        CalendarEvent saved = repository.saveEvent(event);
        invalidateCache();
        return saved;
    }

    public void updateEvent(CalendarEvent event) {
        repository.updateEvent(event);
        invalidateCache();
    }

    public RecurringRule saveRecurringRule(RecurringRule rule) {
        RecurringRule saved = repository.saveRecurringRule(rule);
        invalidateCache();
        return saved;
    }

    public void deleteRecurringRule(long id) {
        repository.deleteRecurringRule(id);
        invalidateCache();
    }

    public void updateRecurringRule(RecurringRule rule) {
        repository.updateRecurringRule(rule);
        invalidateCache();
    }

    public List<CalendarLayer> findAllCalendars() {
        synchronized (cacheLock) {
            if (cachedCalendars != null) {
                return cachedCalendars;
            }
        }
        List<CalendarLayer> loaded = List.copyOf(repository.findAllCalendars());
        synchronized (cacheLock) {
            if (cachedCalendars == null) {
                cachedCalendars = loaded;
            }
            return cachedCalendars;
        }
    }

    public CalendarLayer createCalendar(String name, EventColor color) {
        CalendarLayer created = repository.createCalendar(name, color);
        invalidateCache();
        return created;
    }

    public void updateCalendar(CalendarLayer layer) {
        repository.updateCalendar(layer);
        invalidateCache();
    }

    public void setCalendarVisible(long id, boolean visible) {
        repository.setCalendarVisible(id, visible);
        invalidateCache();
    }

    public void setOnlyCalendarVisible(long id) {
        repository.setOnlyCalendarVisible(id);
        invalidateCache();
    }

    public void setAllCalendarsVisible(boolean visible) {
        repository.setAllCalendarsVisible(visible);
        invalidateCache();
    }

    public void deleteCalendar(long deleteId, long fallbackCalendarId) {
        repository.deleteCalendarAndReassign(deleteId, fallbackCalendarId);
        invalidateCache();
    }

    public void deleteGoal(long id) {
        repository.deleteGoal(id);
    }

    public void clearScheduledEvents() {
        repository.deleteEventsBySource(EventSource.SCHEDULED);
        invalidateCache();
    }

    public int clearPastEvents(LocalDate beforeDate) {
        int removed = repository.deleteEventsEndingBefore(beforeDate.atStartOfDay());
        invalidateCache();
        return removed;
    }

    public StorageStats resetCalendarHistoryAndSettings() {
        StorageStats stats = repository.clearAllCalendarData();
        invalidateCache();
        return stats;
    }

    public StorageStats getStorageStats() {
        return repository.getStorageStats();
    }

    public StorageStats optimizeAndCompact() {
        StorageStats stats = repository.optimizeDatabase();
        invalidateCache();
        return stats;
    }

    public String loadTheme() {
        return repository.loadTheme();
    }

    public void saveTheme(String themeId) {
        repository.saveTheme(themeId);
    }

    public boolean hasSavedGeminiApiKey() {
        return !repository.loadPreference(PREF_GEMINI_API_KEY, "").isBlank();
    }

    public boolean hasEnvGeminiApiKey() {
        String envVal = System.getenv("GEMINI_API_KEY");
        return envVal != null && !envVal.isBlank();
    }

    public void saveGeminiApiKey(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            repository.deletePreference(PREF_GEMINI_API_KEY);
        } else {
            repository.savePreference(PREF_GEMINI_API_KEY, apiKey.trim());
        }
    }

    public void clearGeminiApiKey() {
        repository.deletePreference(PREF_GEMINI_API_KEY);
    }

    public String loadOllamaHost() {
        return resolvePreferenceOrEnv(repository, PREF_OLLAMA_HOST, "OLLAMA_HOST", OllamaProvider.DEFAULT_HOST);
    }

    public String loadOllamaModel() {
        return resolvePreferenceOrEnv(repository, PREF_OLLAMA_MODEL, "OLLAMA_MODEL", OllamaProvider.DEFAULT_MODEL);
    }

    public void saveOllamaSettings(String host, String model) {
        if (host == null || host.isBlank()) {
            repository.deletePreference(PREF_OLLAMA_HOST);
        } else {
            repository.savePreference(PREF_OLLAMA_HOST, host.trim());
        }
        if (model == null || model.isBlank()) {
            repository.deletePreference(PREF_OLLAMA_MODEL);
        } else {
            repository.savePreference(PREF_OLLAMA_MODEL, model.trim());
        }
    }

    public String loadCourseSortOrder() {
        return repository.loadPreference(PREF_COURSE_SORT, "name_asc");
    }

    public void saveCourseSortOrder(String sortId) {
        repository.savePreference(PREF_COURSE_SORT, sortId);
    }

    public String loadWorkspaceLayout() {
        return repository.loadPreference(PREF_WORKSPACE_LAYOUT, "");
    }

    public void saveWorkspaceLayout(String layoutJson) {
        if (layoutJson == null || layoutJson.isBlank()) {
            repository.deletePreference(PREF_WORKSPACE_LAYOUT);
        } else {
            repository.savePreference(PREF_WORKSPACE_LAYOUT, layoutJson);
        }
    }

    public boolean loadUse24HourFormat() {
        String raw = repository.loadPreference(PREF_TIME_FORMAT_24H, "true");
        if (raw == null || raw.isBlank()) {
            return true;
        }
        return !"false".equalsIgnoreCase(raw.trim());
    }

    public void saveUse24HourFormat(boolean use24Hour) {
        repository.savePreference(PREF_TIME_FORMAT_24H, Boolean.toString(use24Hour));
    }

    public PomodoroSettings loadPomodoroSettings() {
        return PomodoroSettings.decode(repository.loadPreference(PREF_POMODORO, null));
    }

    public void savePomodoroSettings(PomodoroSettings settings) {
        repository.savePreference(PREF_POMODORO, settings.encode());
    }

    public CompletableFuture<Void> saveUse24HourFormatAsync(boolean use24Hour) {
        return CompletableFuture.runAsync(() -> saveUse24HourFormat(use24Hour), AppExecutors.ioExecutor());
    }

    @Override
    public void close() {
        repository.close();
    }

    public void shutdown() {
        close();
        shutdownHttp();
    }

    public CompletableFuture<StorageStats> getStorageStatsAsync() {
        return CompletableFuture.supplyAsync(this::getStorageStats, AppExecutors.ioExecutor());
    }

    public CompletableFuture<StorageStats> optimizeAndCompactAsync() {
        return CompletableFuture.supplyAsync(this::optimizeAndCompact, AppExecutors.ioExecutor());
    }

    public CompletableFuture<StorageStats> resetCalendarHistoryAndSettingsAsync() {
        return CompletableFuture.supplyAsync(this::resetCalendarHistoryAndSettings, AppExecutors.ioExecutor());
    }

    public CompletableFuture<Integer> clearPastEventsAsync(LocalDate beforeDate) {
        return CompletableFuture.supplyAsync(() -> clearPastEvents(beforeDate), AppExecutors.ioExecutor());
    }

    public CompletableFuture<CalendarEvent> saveManualEventAsync(CalendarEvent event) {
        return CompletableFuture.supplyAsync(() -> saveManualEvent(event), AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> updateEventAsync(CalendarEvent event) {
        return CompletableFuture.runAsync(() -> updateEvent(event), AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> deleteEventAsync(long id) {
        return CompletableFuture.runAsync(() -> deleteEvent(id), AppExecutors.ioExecutor());
    }

    public CompletableFuture<RecurringRule> saveRecurringRuleAsync(RecurringRule rule) {
        return CompletableFuture.supplyAsync(() -> saveRecurringRule(rule), AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> updateRecurringRuleAsync(RecurringRule rule) {
        return CompletableFuture.runAsync(() -> updateRecurringRule(rule), AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> deleteRecurringRuleAsync(long id) {
        return CompletableFuture.runAsync(() -> deleteRecurringRule(id), AppExecutors.ioExecutor());
    }

    public CompletableFuture<List<CalendarLayer>> findAllCalendarsAsync() {
        return CompletableFuture.supplyAsync(this::findAllCalendars, AppExecutors.ioExecutor());
    }

    public CompletableFuture<List<RecurringRule>> findAllRecurringRulesAsync() {
        return CompletableFuture.supplyAsync(this::findAllRecurringRules, AppExecutors.ioExecutor());
    }

    public CompletableFuture<List<CalendarEvent>> getVisibleEventsForWeekAsync(LocalDate weekStart) {
        return CompletableFuture.supplyAsync(() -> {
            List<CalendarLayer> calendars = findAllCalendars();
            List<RecurringRule> rules = findAllRecurringRules();
            return getVisibleEventsForWeek(weekStart, calendars, rules);
        }, AppExecutors.ioExecutor());
    }

    public CompletableFuture<List<CalendarEvent>> getVisibleEventsForWeekAsync(LocalDate weekStart,
                                                                               List<CalendarLayer> calendars,
                                                                               List<RecurringRule> preloadedRules) {
        return CompletableFuture.supplyAsync(
                () -> getVisibleEventsForWeek(weekStart, calendars, preloadedRules),
                AppExecutors.ioExecutor()
        );
    }

    public CompletableFuture<String> loadThemeAsync() {
        return CompletableFuture.supplyAsync(this::loadTheme, AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> saveThemeAsync(String themeId) {
        return CompletableFuture.runAsync(() -> saveTheme(themeId), AppExecutors.ioExecutor());
    }

    public CompletableFuture<Boolean> hasSavedGeminiApiKeyAsync() {
        return CompletableFuture.supplyAsync(this::hasSavedGeminiApiKey, AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> saveGeminiApiKeyAsync(String apiKey) {
        return CompletableFuture.runAsync(() -> saveGeminiApiKey(apiKey), AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> clearGeminiApiKeyAsync() {
        return CompletableFuture.runAsync(this::clearGeminiApiKey, AppExecutors.ioExecutor());
    }

    public CompletableFuture<String> loadOllamaHostAsync() {
        return CompletableFuture.supplyAsync(this::loadOllamaHost, AppExecutors.ioExecutor());
    }

    public CompletableFuture<String> loadOllamaModelAsync() {
        return CompletableFuture.supplyAsync(this::loadOllamaModel, AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> saveOllamaSettingsAsync(String host, String model) {
        return CompletableFuture.runAsync(() -> saveOllamaSettings(host, model), AppExecutors.ioExecutor());
    }

    public CompletableFuture<String> loadCourseSortOrderAsync() {
        return CompletableFuture.supplyAsync(this::loadCourseSortOrder, AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> saveCourseSortOrderAsync(String sortId) {
        return CompletableFuture.runAsync(() -> saveCourseSortOrder(sortId), AppExecutors.ioExecutor());
    }

    public CompletableFuture<String> loadWorkspaceLayoutAsync() {
        return CompletableFuture.supplyAsync(this::loadWorkspaceLayout, AppExecutors.ioExecutor());
    }

    public CompletableFuture<Void> saveWorkspaceLayoutAsync(String layoutJson) {
        return CompletableFuture.runAsync(() -> saveWorkspaceLayout(layoutJson), AppExecutors.ioExecutor());
    }
}
