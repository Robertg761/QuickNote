# QuickNote

Open the app and start talking or typing right away. Claude turns each raw thought into a clean note,
gives it a priority and category, works out any date, and puts events and deadlines on your calendar.

## Install
1. Copy `QuickNote.apk` to your phone and open it. Allow "install unknown apps" for your file manager or browser if Android asks.
2. Open QuickNote. On first launch it shows **Settings**. Paste an Anthropic API key from
   console.anthropic.com → API Keys. The key is stored only on the phone.
3. Allow calendar access when asked. Allow microphone access the first time you tap the mic.

## How it works
- **Capture**: the text box gets focus at launch with the keyboard up. Tap the mic to dictate with
  Android's built-in speech recognizer (free). By default the note saves when you stop talking.
- **Organize**: every note goes to Claude Haiku 5.5 (`claude-haiku-5-5`) as one structured-output
  request. It returns a title, a cleaned-up body, a priority (high/medium/low), a category
  (task/event/reminder/idea/note/shopping/journal), a due date and time, tags, and whether the note belongs on the calendar.
  It costs a fraction of a cent per note.
- **Calendar**: events go through Android's calendar provider, so they appear in your Google Calendar (or any synced
  account) with no extra sign-in. Timed events get a reminder: 60 minutes before for high priority, 15 for others. You can let
  Claude see the next 7 days of your calendar so notes like "after my dentist appointment" get the right date.
- **Offline**: notes save immediately. If there's no key or no connection, they wait and get processed later.

## Features
- Filters: All / High / Upcoming / Open / Done, plus search across text and tags
- Tap a card to expand it: change priority, edit, re-run Claude, add to or remove from calendar, share, delete (with undo)
- Check off done items, then "Clear completed"
- **Plan my day** (calendar icon): a short briefing that combines today's calendar with your open tasks. You can save it as a note
- Share text from any app to QuickNote to capture it
- Long-press the app icon and pick **Voice note** to start listening immediately
- Export all notes as Markdown

## Build
Needs JDK 17+ and the Android SDK (platform 35). Run `./gradlew assembleRelease`; the APK lands in
`app/build/outputs/apk/release/`. The bundled signing key (`app/quicknote-release.jks`, password `quicknote`)
is for personal sideloading only.
