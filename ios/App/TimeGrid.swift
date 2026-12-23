import CalendarCore
import SwiftUI

/// A scrolling 24 hour grid with one column per day.
struct TimeGrid: View {
    static let gutter: CGFloat = 52
    private static let hourHeight: CGFloat = 56

    @Environment(AppModel.self) private var model
    let days: [Day]
    let today: Day
    let transition: AnyTransition
    let onAdd: (LocalStamp) -> Void
    let onHold: (LocalStamp) -> Void
    let onEdit: (CalendarEvent) -> Void
    let onCopy: (CalendarEvent) -> Void
    let onDelete: (CalendarEvent) -> Void

    var body: some View {
        let events = model.data.visibleEvents(from: days[0], to: days[days.count - 1])
        VStack(spacing: 0) {
            allDayRow(events)
            ScrollViewReader { reader in
                ScrollView {
                    HStack(alignment: .top, spacing: 0) {
                        hourLabels
                        ZStack {
                            HStack(alignment: .top, spacing: 0) {
                                ForEach(days, id: \.self) { column($0, events) }
                            }
                            .id(days[0].number * 10 + days.count)
                            .transition(transition)
                        }
                        .background(alignment: .top) { hourLines }
                        .clipped()
                    }
                    .padding(.vertical, 8)
                }
                .onAppear {
                    let hour = days.contains(today) ? LocalStamp.now.time.hour - 2 : 8
                    reader.scrollTo(min(max(hour, 7), 14), anchor: .top)
                }
            }
        }
    }

    @ViewBuilder
    private func allDayRow(_ events: [CalendarEvent]) -> some View {
        if events.contains(where: { event in days.contains { DayLayout.coversWholeDay(event, $0) } }) {
            HStack(alignment: .top, spacing: 0) {
                Text("all day")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .frame(width: Self.gutter)
                ForEach(days, id: \.self) { day in
                    VStack(spacing: 2) {
                        ForEach(events.filter { DayLayout.coversWholeDay($0, day) }) { event in
                            EventCard(event: event, compact: true, showsTime: false)
                                .frame(height: 22)
                                .onTapGesture { onEdit(event) }
                                .contextMenu { menu(event) }
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(.vertical, 4)
            .dynamicTypeSize(...DynamicTypeSize.xLarge)
            Divider()
        }
    }

    private var hourLabels: some View {
        VStack(spacing: 0) {
            ForEach(0..<24, id: \.self) { hour in
                Text(hour == 0 ? " " : LocalStamp(days[0], ClockTime(hour, 0)).date.formatted(.dateTime.hour()))
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                    .offset(y: -7)
                    .frame(width: Self.gutter, height: Self.hourHeight, alignment: .top)
                    .id(hour)
            }
        }
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
        .accessibilityHidden(true)
    }

    private var hourLines: some View {
        VStack(spacing: 0) {
            ForEach(0..<24, id: \.self) { _ in
                Divider().frame(height: Self.hourHeight, alignment: .top)
            }
        }
    }

    private func column(_ day: Day, _ events: [CalendarEvent]) -> some View {
        GeometryReader { space in
            ZStack(alignment: .topLeading) {
                Color.clear
                    .contentShape(.rect)
                    .onTapGesture { onAdd(stamp(day, $0)) }
                    .gesture(HoldGesture { onHold(stamp(day, $0)) })
                ForEach(DayLayout.place(events, on: day)) { item in
                    let width = space.size.width / CGFloat(item.lanes)
                    let height = max(CGFloat(item.end - item.start) / 3600 * Self.hourHeight, 18)
                    EventCard(event: item.event, compact: days.count > 1, showsTime: height > 38)
                        .frame(width: max(width - 2, 1), height: height - 1)
                        .onTapGesture { onEdit(item.event) }
                        .contextMenu { menu(item.event) }
                        .offset(x: width * CGFloat(item.lane) + 1, y: CGFloat(item.start) / 3600 * Self.hourHeight)
                }
                if day == today { nowLine }
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: Self.hourHeight * 24)
        .overlay(alignment: .leading) { if days.count > 1 { Divider() } }
    }

    private func stamp(_ day: Day, _ point: CGPoint) -> LocalStamp {
        let halfHours = min(max(Int(point.y / Self.hourHeight * 2), 0), 47)
        return LocalStamp(day, ClockTime(seconds: halfHours * 1800))
    }

    @ViewBuilder
    private func menu(_ event: CalendarEvent) -> some View {
        Menu("Color", systemImage: "paintpalette") {
            ForEach(EventColor.allCases, id: \.self) { choice in
                Button { model.change { $0.setColor(choice, of: event) } } label: {
                    Label { Text(choice.label) } icon: {
                        Image(uiImage: choice.dot(or: model.data.calendars.first { $0.id == event.calendarId }?.color))
                    }
                }
            }
        }
        Button("Edit", systemImage: "pencil") { onEdit(event) }
        Button("Duplicate", systemImage: "plus.square.on.square") { onCopy(event) }
        Button("Delete", systemImage: "trash", role: .destructive) { onDelete(event) }
    }

    private var nowLine: some View {
        TimelineView(.everyMinute) { _ in
            HStack(spacing: 0) {
                Circle().frame(width: 7, height: 7)
                Rectangle().frame(height: 1.5)
            }
            .foregroundStyle(.red)
            .offset(y: CGFloat(LocalStamp.now.time.seconds) / 3600 * Self.hourHeight - 3.5)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// A long press that reports where it happened and leaves scrolling alone.
private struct HoldGesture: UIGestureRecognizerRepresentable {
    let action: (CGPoint) -> Void

    func makeUIGestureRecognizer(context: Context) -> UILongPressGestureRecognizer { UILongPressGestureRecognizer() }

    func handleUIGestureRecognizerAction(_ recognizer: UILongPressGestureRecognizer, context: Context) {
        guard recognizer.state == .began else { return }
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        action(context.converter.localLocation)
    }
}

private struct EventCard: View {
    @Environment(AppModel.self) private var model
    let event: CalendarEvent
    let compact: Bool
    let showsTime: Bool

    var body: some View {
        let name = model.data.color(of: event)
        let color = name.color
        HStack(alignment: .top, spacing: 0) {
            color.frame(width: 3)
            VStack(alignment: .leading, spacing: 1) {
                Text(event.title)
                    .font(compact ? .system(size: 10, weight: .semibold) : .subheadline.weight(.semibold))
                    .lineLimit(compact && showsTime ? 4 : showsTime ? 2 : 1)
                if showsTime && !compact {
                    Text(event.timeText).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
            }
            .padding(.horizontal, compact ? 3 : 8)
            .padding(.vertical, compact ? 2 : 3)
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(color.opacity(0.26))
        .background(Color(.systemBackground))
        .clipShape(.rect(cornerRadius: 5))
        .contentShape(.rect)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(event.title), \(event.timeText)")
        .accessibilityValue(name.label)
        .accessibilityAddTraits(.isButton)
    }
}
