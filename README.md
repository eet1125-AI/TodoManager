# To Do Manager

One place for all your tasks: two lists (Business and Personal), big clear text, drag to reorder, and a home-screen widget you can stretch to fill the whole screen.

Feed it old lists by **taking a picture**, **choosing photos/screenshots**, **pasting**, or **sharing from Voice Log**. It finds the tasks, files them under Business or Personal, and catches repeats: a repeat gets merged into the task you already have and shows a count (**×2**, **×3**…). It always asks before merging.

No account, no subscription. Tasks stay on the phone, and can sync between your phone and tablet through your own Google Drive. Android 10 or newer.

## Install / update

On your phone open **https://github.com/eet1125-AI/TodoManager/releases/latest** and tap **ToDoManager.apk**. Allow "install unknown apps" the first time. New versions install over the old one and keep your tasks. The version number is at the bottom of Settings.

## Versions

Version numbers look like **2.0.11**: 2.0 is the current generation, the last number goes up with every build. It's shown in Settings (bottom) and on the download page. (Versions 1–10 were called "To-Do", and later 2.0 builds were called "Task Manager". The app was renamed To Do Manager in December 2026; it updates in place and keeps your tasks.)

## To Do Today

Four tabs at the top: **BUSINESS**, **PERSONAL**, **TODAY** (To Do Today) and **ONE DAY**.
- Tap the **☀** on any task (or ⋮ → Send to To Do Today) to put it on today's list. Tap it again to take it off.
- The task **moves off** its Business/Personal list while it's on Today, so both lists stay clean. On the Today tab each task shows whether it's Business or Personal. Tap ☀ again to send it back.
- Drag to set the order for the day. Check it off on either tab. Anything not finished stays on Today until you do it or take it off.
- **Done** on the Today tab shows what you finished today; **Clear done** tidies it (the tasks stay done in their own lists).
- Typing a task on the Today tab adds it to Business + Today.

## Notes and files on a task

Each task row has three small buttons: **☀** (move to Today), **📝** (notes) and **📎** (files). A button is filled in when the task already has notes or files.
- **📝 Notes** opens the notes full-screen in big text. Empty notes open straight into typing; otherwise tap **✏️ Edit notes**. Leaving saves automatically. Add notes whenever you want: nothing asks you when you create a task.
- **📎 Files** adds or opens pictures, PDFs, Word files and so on (kept in your Google Drive).
- Importing: details written under a task (indented, or starting with "Notes:") become that task's notes, and a very long task keeps a short title with the rest moved to notes. With AI on, it does the same split.
- Web version: the 📝 button opens a big notes box.
- To drag a task, press and hold it.

## Text size and version

**Settings → Text size** has one slider (small A to big A). Smaller text fits more of the list on screen. The app's version number is in hot pink at the top right.

## One Day

Fourth tab at the top: **ONE DAY**, for things you want to do some day, with no deadline.
- ⋮ on any task → **Move to One Day**. It leaves the Business/Personal list (so those stay focused) and waits on One Day, tagged Business or Personal.
- ⋮ → **Back to Business/Personal list** returns it. Sending a One Day task to **Today** (☀) also brings it back.
- Typing on the One Day tab adds it as a Business task parked on One Day.
- Web version: the ☁ button on a task does the same. Claude can send tasks there too: say "add … to One Day" (it lands as Business), or "add … to One Day, personal".

## Task alarms

⋮ on a task → **⏰ Set alarm…** → pick a quick time (In 15 min, In 1 hour, Today 5 PM, Tomorrow 8 AM…) or **Pick date & time**. The task shows a purple **⏰ Today 3:30 PM** tag (red once it's late).

When it's time:
- The screen fills with a pulsing red/orange alarm page showing the task, over the lock screen and over other apps. The alarm sound plays even on silent, at full volume (Settings switch), with vibration.
- **Back does nothing.** Answer it with **HOLD · DONE ✓** (checks the task off), **Snooze** 5 / 10 / 30 / 60 min, or **HOLD · STOP ALARM** (alarm off, task stays). Done and Stop need a 1-second hold so a bump can't dismiss it.
- No answer in 10 minutes → it snoozes itself and rings again 10 minutes later, until you answer.
- The notification can't be swiped away and also has Done / Snooze buttons.
- Alarms sync: set one on the phone and the tablet knows it too. Answering on one device stops the other.

**One-time setup on each device:** Settings → **Task alarms** shows a checklist (Notifications, Full-screen alarms, Display over other apps, No battery limits). Tap **Turn on** for anything with a ✗, then tap **Test alarm**. Don't want the tablet ringing too? Turn off **Ring alarms on this device** there.

**Galarm (optional):** Settings → Task alarms → **Also put alarms on Google Calendar** (turn on for one device only). Each alarm becomes a calendar event called "Task: …". In Galarm → Settings → Google Calendar, choose to be notified only for events starting with "Task:".

## Daily use

| Do this | What happens |
|---|---|
| Tap **BUSINESS** / **PERSONAL** at the top | Switches lists. The number is how many open tasks are on that list. |
| Type in the box at the bottom, tap **+** | Adds the task to the top of the list you're on. |
| Tap the circle | Checks the task off. **UNDO** appears for a few seconds. |
| Drag the **≡** handle (or press and hold a task) | Moves it up or down. Top = most important. |
| Tap a task | Edit the wording, mark urgent, reset the ×count, delete. |
| **⋮** on a task | Move to top/bottom, mark urgent, move to the other list, delete. |
| **Done (n)** at the bottom | Shows finished tasks. Tap a circle to bring one back. **Clear done** removes them. |
| Top **⋮** menu | Find duplicates, Share this list, Urgent to the top, Settings. |

## Adding old lists (Add notes)

1. Tap **Import**. Pick which list tasks go to when the notes don't say Business or Personal.
2. Choose **Take a picture**, **Choose photos**, **Paste what I copied**, or type/paste in the box and tap **Find the tasks**.
3. **Check before adding** screen: each task shows its list (tap to switch), URGENT (tap to toggle), and editable wording.
   - **You already have this task** → **Yes, merge** combines them and raises the count, **Keep both** adds it separately, **Skip** ignores it.
   - **You already finished this** → defaults to Skip; **Reopen** puts it back on your list.
   - **Merge all repeats** / **Keep all as new** set every repeat at once.
4. Tap **Add N to my lists**.

**From Voice Log:** open a project's to-do list → **Send to To Do Manager**. It goes straight to the check screen.

The reader understands checkboxes (☐ ☑ [ ] [x]), bullets, numbering, "– URGENT", and headings like BUSINESS TASKS / PERSONAL TASKS. Checked-off items are marked and skipped by default.

## Sync phone and tablet (Firebase)

1. **First device:** Settings → **Sync phone & tablet** → enter your email and a password → **Create account**.
2. **Every other device:** same email and password → **Sign in**. The first time, both lists are combined (use **Find duplicates** to tidy doubles).
3. That's it. Every change is sent within a second and shows up on the other device by itself. The sync icon (two arrows) forces a sync; Settings shows "Up to date" and the time.

Each device keeps its own copy, so the app works with no signal and catches up when it's back online. Rules: newest change wins, deletions apply everywhere, the most recent drag sets the order.

Setup (done once): Firebase project with Email/Password sign-in and a Firestore database; `app/google-services.json` from that project is in this repo. Without that file the app builds but sync stays off.

## AI helper (optional, Google Gemini)

Settings → paste a free key from https://aistudio.google.com/apikey → **Save & test** (the same key as Voice Log works).

With AI on, it reads **handwriting**, cleans up wording, sorts Business vs Personal using ARMSCO context, and matches repeats even when worded differently. Without it, pasted text and printed/typed photos are read on the phone, and repeats are matched by wording. If the AI fails (no signal, limit reached), the app falls back to reading on the phone and tells you.

## Widget (full screen)

Long-press an empty spot on the home screen → **Widgets** → **To Do Manager** → drop it, then drag its edges to fill the screen. Tap **BUSINESS / PERSONAL / TODAY** in the widget to switch (each widget remembers its own list, so you can put one of each on different screens). Tap a task to check it off; the **↶** button undoes the last one. **+** opens the app. Widget text follows the app's text size.

## Settings

Text size (Small → Giant; also "Smaller text / Bigger text" in the main ⋮ menu), light or dark background, AI key and model, **Sync phone & tablet**, **Save backup / Restore** (without sync, tasks live only on the phone; uninstalling deletes them).

## Project layout

```
app/src/main/java/com/eric/todo/
  MainActivity.kt          screens, share-in from other apps
  AppViewModel.kt          import: read text/photos, AI, build the check list
  data/TaskStore.kt        tasks.json storage, merge, reorder, undo
  data/SyncMerge.kt        how phone + tablet changes are combined (tested in app/src/test)
  sync/CloudSync.kt        live sync through Firebase (sign-in + online database)
  data/Settings.kt         settings
  importer/TextParser.kt   turns pasted/OCR text into tasks
  importer/Dupes.kt        "same task?" matching
  importer/Ocr.kt          on-phone photo text reading (ML Kit)
  ai/Gemini.kt             AI reading and sorting
  ui/                      Main, Add notes, Duplicates, Settings screens
  widget/TaskWidget.kt     home-screen widget
```

`app/todo-release.jks` signs every build with the same key so updates install over the old version. Keep this repo private.

## Web version (computer)

Open **https://eet1125-ai.github.io/armsco-updates/tasks/** and sign in with the same email and password as the phone. It is the same live list: add, check off, edit (click the text), drag ⠿ to reorder, ☀ sends to To Do Today, ⇄ moves between Business and Personal, ! marks urgent, ✕ deletes (with Undo). Press **/** to jump to the add box. The page itself is public, but your tasks only show after you sign in.

The web page lives in `web/index.html`; pushing a change there publishes it (workflow "Publish web version", uses the UPDATES_TOKEN secret).

## Claude inbox

Claude can add tasks for you: it adds a file to `inbox/` in this repo, the "Claude inbox" workflow sends each task to Firebase (`inbox/<your email>/items`), and the phone, tablet or web page, whichever is open first, moves it into Business, Personal or To Do Today. The inbox id becomes the task id, so a task never shows up twice.

One-time setup: your sync email in `inbox/owner.txt`, and the rules in `firestore.rules` published in Firebase → Firestore → Rules.
