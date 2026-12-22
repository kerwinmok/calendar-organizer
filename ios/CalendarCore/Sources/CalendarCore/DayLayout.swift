import Foundation

/// Where an event sits in one day's column. Overlapping events share the width side by side.
public struct PlacedEvent: Identifiable, Hashable, Sendable {
    public var event: CalendarEvent
    /// Seconds after this day's midnight, cut to the day.
    public var start: Int
    public var end: Int
    public var lane: Int
    public var lanes: Int

    public var id: String { event.id }
}

public enum DayLayout {
    /// Events covering the entire day belong in the all-day row instead of the grid.
    public static func coversWholeDay(_ event: CalendarEvent, _ day: Day) -> Bool {
        event.start <= LocalStamp(day) && event.end >= LocalStamp(day + 1)
    }

    public static func place(_ events: [CalendarEvent], on day: Day) -> [PlacedEvent] {
        let midnight = LocalStamp(day).seconds
        let items = events
            .filter { $0.start < LocalStamp(day + 1) && $0.end > LocalStamp(day) && !coversWholeDay($0, day) }
            .map { PlacedEvent(event: $0, start: max(0, $0.start.seconds - midnight),
                               end: min(86_400, $0.end.seconds - midnight), lane: 0, lanes: 1) }
            .sorted { ($0.start, -$0.end, $0.id) < ($1.start, -$1.end, $1.id) }

        var result: [PlacedEvent] = []
        var group: [PlacedEvent] = []
        var laneEnds: [Int] = []
        func closeGroup() {
            result += group.map { item in
                var item = item
                item.lanes = laneEnds.count
                return item
            }
            group = []
            laneEnds = []
        }
        for var item in items {
            if let latest = laneEnds.max(), item.start >= latest { closeGroup() }
            if let free = laneEnds.firstIndex(where: { $0 <= item.start }) {
                item.lane = free
                laneEnds[free] = item.end
            } else {
                item.lane = laneEnds.count
                laneEnds.append(item.end)
            }
            group.append(item)
        }
        closeGroup()
        return result
    }
}
