# Progress Log

## Milestone 1: Project Skeleton and Empty JavaFX Window (Completed)
- Maven build configured for Java 21, JavaFX 21, SQLite JDBC, Gson, and JUnit 5.
- `MainApp` and `Launcher` open an empty JavaFX window titled `Calendar Organizer`.
- `AppPaths` resolves the local data directory with overrides, covered by `AppPathsTest`.

## Milestone 2: Data Model and SQLite Storage (Completed)
- `CalendarEvent`, `RecurringRule`, `ScheduleGoal`, `SchedulePreferences`, `EventCategory`, `EventSource`, and `GoalType`.
- `DatabaseManager` and `CalendarRepository` persist and query events, recurring rules, goals, and preferences in SQLite.

## Milestone 3: ICS Import and Export (Completed)
- `IcsParser` supports `.ics` files and pasted text with UTC/`TZID`/date handling, `DURATION`, line unfolding, and weekly `RRULE`.
- `IcsExporter` produces RFC 5545 output with escaping and 75-character folding, verified by round-trip tests.

## Milestone 4: Rule-Based Parser for Schedule Phrases (Completed)
- `DayParser`, `TimeRangeParser`, `RuleParser`, and `ParseResultMapper` parse plain schedule phrases offline.

## Milestone 5: LLM Provider Interface, Ollama, and Gemini (Completed)
- `LlmProvider` interface with `OllamaProvider`, `GeminiProvider`, `ScheduleParserService`, and `RuleParser` fallback.

## Milestone 6: Deterministic Scheduler (Completed)
- `TimeInterval` and `Scheduler` place workout and study sessions deterministically around fixed blocks, recurring rules, midnight-crossing events, and sleep hours.

## Milestone 7: Calendar UI (Completed)
- `CalendarService`, `WeekGridView`, `CalendarTabView`, and `MainWindow` deliver week rendering, sentence input, `.ics` import/export, and sidebar management.

## Milestone 8: Course Organizer (Completed)
- `Course`, `CourseSection`, `CourseItem`, `CourseManager`, and `CourseTabView` store courses by course number with lectures, notes, and coursework markdown files.

## Milestone 9: Zip and Markdown Export (Completed)
- `CourseExporter` exports a single course or all courses into a `.zip` archive with normalized `.md` files, `README.md`, and `combined.md`, wired into `CourseTabView`.

## Milestone 10: Windows jpackage Build, Final Docs, and Review (Completed)
- **What works**:
  - `scripts/package-windows.ps1` builds a trimmed JDK 21 `jpackage --type app-image` bundle with custom `app-icon.ico` into `target/dist/CalendarOrganizer/CalendarOrganizer.exe` plus portable `target/dist/CalendarOrganizer-windows-x64.zip`, with optional `-Install -DesktopShortcut` deployment into `%LOCALAPPDATA%\Programs\CalendarOrganizer\` and Direct3D-accelerated rendering (`-Dprism.order=d3d,sw`, `-Dprism.maxvram=64m`, `-Xmx192m`, `SerialGC`, bounded `AppExecutors`, and lazy preview initialization).
  - Double-clicking `Calendar Organizer` on the Desktop or extracting the portable archive launches the self-contained bundle with zero system Java install required.
  - LightCraft-inspired single-chrome UI (`MainWindow`, `SettingsDialog` with optional in-app Gemini/Ollama configuration, `UiTheme` with System/Charcoal/Midnight/Paper themes), static-grid coalesced `WeekGridView`, SQLite WAL + indexes + compaction (`VACUUM` / `PRAGMA optimize`), and one-click reset of calendar history and settings.
  - `CalendarGridMath` and `EventFormValidator` back interactive calendar zooming, drag-to-create/move/resize, manual event editing, recurring rule editing, course sorting (`CourseSortOrder`), and built-in lecture previews (`CourseFilePreviewer`, `PdfRenderService`, `PdfPageCache`, `LectureRenderModel`, `LectureRenderPane` using in-process Apache PDFBox for lazy virtualized PDF page scrolling with zoom, `.pptx`, `.docx`, images, and plain text with automatic cache cleanup on switch/exit).
  - Both `mvn javafx:run` and the standalone `CalendarOrganizer.exe` launch on Windows cleanly.
  - Multi-pane **Study Workspace** (`StudyWorkspaceView`, `WorkspaceLayoutConfig`, `LectureWorkspacePane`, `CalendarWorkspacePane`, `NotesWorkspacePane`) supports 2–4 resizable native panes (`Horizontal`, `Vertical`, `2x2 Grid`, and `PDF + Notes + Calendar`), `+ Add Pane`, draggable header tabs (`⋮⋮`) to reorder panes, type swapper, pane close (`×`), SQLite layout persistence, `F11` / `Esc` full screen, and full dark/light theme matching, alongside a toggleable **Render** / **Close Render** button and non-truncating `✕ Close` / zoom controls on `LectureRenderPane`. (Experimental Gemini Notebook sync is preserved on the `test` branch.)
  - All 65 JUnit 5 tests pass.
- **What's next**:
  - Ready for everyday use; set `$env:GEMINI_API_KEY` or run local Ollama optionally for LLM sentence parsing.

## Milestone 11: Pomodoro Timer Tab (Completed)
- Moved the focus timer out of the Calendar inspector into its own `Timer` tab (`TimerTabView`) with focus, short break, and long break phases, saved settings, and a bottom-bar pill.
- `PomodoroSession` replaces the single countdown and its calendar event link; covered by `PomodoroSessionTest` and `TimerTabFxTest`.
