# SiN File Explorer

Native Android Kotlin + Jetpack Compose file explorer starter. Offline-first, with no cloud account required.

## Build
Open the repository root in Android Studio, allow Gradle sync, then run the app or build the debug APK with `assembleDebug`.

## Implemented starter features
- Android Storage Access Framework folder picker with persisted permissions.
- Browse the selected folder tree and display provider-visible hidden entries.
- Recursive filename search, capped at 50,000 visited entries.
- Open files with installed Android handlers.
- Rename, copy, move, explicit-confirmation delete, and ZIP extraction with path traversal rejection.

## Important limitations
This is source code, not a verified APK. It has not yet been built or tested on a physical Android device. SAF only exposes folders the user grants; Android protected areas and other apps' private sandboxes cannot be bypassed. Deleted-file recovery/raw disk carving is not implemented and is often impossible on encrypted/TRIM-enabled flash storage without a backup.

Not yet implemented: archive-content search, duplicate hashing, orphan analysis, backup/restore, previews, size/date filters, and dedicated removable-SD validation. Copy/move must be tested with the target storage provider before relying on it. Keep independent backups.
