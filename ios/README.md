# Calendar Organizer for iPhone

A small native version of Calendar Organizer: day and week calendar, type-to-schedule, and a Pomodoro timer.
It needs iOS 26. It has no accounts and no background modes, and keeps its own calendar on the phone.
It works offline. The internet is used only if you add your own Gemini, OpenAI or Claude key under **Settings > AI assistant**,
and then only to read the sentences you type. Keys stay in the iPhone's Keychain.

Hold an event to change its color, duplicate or delete it. Hold an empty time to add something quickly.
It does not sync with the Windows app, but it can import and export `.ics` files.

## Install from a Windows PC with a free Apple ID

1. Download `CalendarOrganizer.ipa` from the [iPhone preview release](https://github.com/kerwinmok/calendar-organizer/releases/tag/ios-preview).
2. Install [Sideloadly](https://sideloadly.io) and, if it asks, Apple's own iTunes and iCloud installers (not the Microsoft Store ones).
   Sideloadly is a third-party tool that signs in with your Apple ID, so consider using a spare one.
3. Connect the iPhone by cable, unlock it and tap **Trust**.
4. Drag the `.ipa` into Sideloadly, enter the Apple ID and press **Start**.
5. On the iPhone, open **Settings > General > VPN & Device Management** and trust the Apple ID.
6. Turn on **Settings > Privacy & Security > Developer Mode**, which restarts the phone.

With a free Apple ID the app stops opening after 7 days. Repeat step 4 with the same Apple ID to renew it without
removing the app. Deleting the app deletes its calendar, so use **Settings > Import and export** first.

## Build

- `CalendarCore/` has the logic and its tests, with no UI. Run `swift test --package-path CalendarCore`.
- `App/` has the SwiftUI screens and `UITests/` drives them in a simulator.
- On a Mac with Xcode 26, run `xcodegen generate` and open `CalendarOrganizer.xcodeproj`.
- Every push to the `ios` branch builds, tests and updates the preview release through `.github/workflows/ios.yml`.

`Fixtures/desktop.json` records what the Windows app's parser, `.ics` code and timer produce for the same inputs,
so the two versions can be checked against each other.
