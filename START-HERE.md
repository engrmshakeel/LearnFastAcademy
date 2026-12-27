# Learn Fast Academy — start here

This folder is the complete source code of Learn Fast Academy version 1.9: the PHP server, the website and the Android app.
It contains **no passwords or keys**. Those are in your private backup `LearnFastAcademy-KEYS-PRIVATE.7z`.

## Asking Claude to change something
Upload this zip, or open the folder in Claude Code, and say what you want changed.
Claude reads **CLAUDE.md** first. It explains the whole project, the live server, the release steps and your rules.

## Opening the project
- **VS Code:** File → Open Folder → choose this folder (the one with CLAUDE.md).
  Useful extensions: PHP Intelephense, Kotlin, ESLint.
- **Android Studio:** File → Open → choose the **`android`** folder inside this folder. Let Gradle sync, then use
  Run ▶ for a debug app on your phone or emulator.
  - The app talks to the live server (`https://learnfastacademy.site/api/`), set in `android/gradle.properties`.
  - To build a **signed** release (so phones can update), put the four `LFA_…` lines from the keys backup's
    `READ-ME-FIRST.md` into `C:\Users\<you>\.gradle\gradle.properties`, never into this folder.

## Folders
- `backend/` — PHP API (`src/`), website and web app (`public_html/`), database (`database/schema.sql`), upgrades (`cron/`), tests (`tests/`).
- `android/` — the Android app (Kotlin, Jetpack Compose).
- `docs/` — API list, architecture, testing notes.
- `CHANGELOG.md` — what changed in each version.
