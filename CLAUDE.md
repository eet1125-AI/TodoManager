# To Do Manager (repo: TodoManager)

Eric Taylor's personal to-do app (he co-owns ARMSCO Doors & Docks, Houston). It was renamed from "Task Manager" in Dec 2026, and before that it was "To-Do". Two lists, Business and Personal, plus To Do Today and One Day tabs. It also has task alarms, a full-screen widget, photo/paste import with duplicate merging, phone and tablet sync, and a web version. `README.md` is the user manual. Read it before changing how a feature works, and update it in the same plain style when you change one.

## About Eric
- He isn't a programmer and mostly works from his phone through Claude. Explain changes in plain words: what he will see and what he needs to tap. No jargon.
- He wants answers first, no fluff, and to be told when something he asks for is a bad idea.

## Stack
- Android, Kotlin, Jetpack Compose. `applicationId` / package: `com.eric.todo`. Android 10+ (minSdk 29), target 35.
- Storage: `tasks.json` in app storage (`data/TaskStore.kt`).
- Sync: Firebase Auth (email/password) + Firestore (`sync/CloudSync.kt`). Firebase project `eric-todo-f8143`. Merge rules live in `data/SyncMerge.kt` and are unit-tested in `app/src/test`.
- Import: ML Kit OCR on the phone, plus optional Google Gemini (user's own key) for handwriting, sorting and duplicate matching (`ai/Gemini.kt`).
- Alarms: `alarm/`. These are full-screen, ring on silent, and sync across devices. They can optionally become Google Calendar "Task: …" events for Galarm.
- Web version: one file, `web/index.html`, using the same Firebase data.

## Build and release (no local builds; GitHub does it)
- Every push to `main` runs `./gradlew testDebugUnitTest assembleRelease`. The build publishes `ToDoManager.apk` to the `latest` release and copies it to the in-app update channel (see below). **A push to main is a release to Eric's phone**, so don't push broken or half-done work to `main`.
- Version = `2.0.<GitHub run number>`, set automatically in `app/build.gradle.kts`. Don't hand-edit it.
- In-app updates: the build uploads the APK + `version.json` to releases `task-manager` and `todo` (old To-Do installs). Those channel names and `AppUpdater.APP_ID` keep the old names on purpose, because installed apps have them built in. The APK file name comes from `version.json`, so it can change freely. Uploads go to the public repo `eet1125-AI/armsco-updates`, using the `UPDATES_TOKEN` secret. `update/AppUpdater.kt` reads them.
- Changes only under `web/**` run the "Publish web version" workflow instead. It copies the page to `armsco-updates` gh-pages, served at https://eet1125-ai.github.io/armsco-updates/tasks/.
- After pushing, check the Actions run. If it fails, fix it before telling Eric it's done.

## Don't break these
- Never change `applicationId`, `app/todo-release.jks`, or its signing config. If they change, new versions won't install over the old app, and reinstalling wipes his tasks.
- Internal names that still say TaskManager (theme `Theme.TaskManager`, wake-lock tags, the `task-manager` channel) are invisible to Eric. Leave them.
- Drive attachments folder is "To Do Manager Attachments". The app and web page find the old "Task Manager Attachments" folder and rename it once.
- Keep `SyncMerge` behavior covered by tests when you change it. Phone + tablet data loss is the worst possible bug here.

## Adding tasks for Eric (Claude inbox)
To put tasks in Eric's app, add a new file `inbox/<unique-name>.json` on `main`:
```json
{"tasks": [{"text": "Call Eddie about the PM schedule", "list": "Business", "today": false, "urgent": false}]}
```
- `list` is `"Business"` or `"Personal"`. Optional `"notes": "…"` holds extra details (shown with the 📝 button; keep `text` short). `today: true` (or `"list": "Today"`) also puts the task on To Do Today. `urgent: true` marks it urgent.
- One Day: `"list": "One Day"` parks a Business task there. `"list": "Personal", "one_day": true` parks a Personal one. The relay sends a `one_day` flag, and for Business One Day tasks it also sends list "One Day", so app versions older than 2.0.19 still park them.
- The "Claude inbox" workflow (`tools/send_inbox.py`, `INBOX_KEY` secret) sends the tasks to Firestore `inbox/<owner email>/items` and then deletes the delivered files. The app or web page moves them into the lists. `inbox/owner.txt` holds his sync email; don't change it.
- Inbox-only pushes don't trigger an APK build.

## Known issue
- This repo is **public**, but it contains the signing key with its passwords in `app/build.gradle.kts`. The README itself says to keep the repo private. Recommend that Eric make it private (Settings → General → Danger Zone). Workflows and the inbox keep working when it's private.

## Eric's standing rule
- Every app shows its version number in hot pink (#FF1493) at the top right of the main screen. Keep it there when changing headers.
