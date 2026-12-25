# Backups (#36)

Backups carry portable Dejavu and Firefox settings and user changes to `about:config`. When adding a setting,
check that a backup restores it or document why it belongs to the device.

## What a backup holds

The ZIP contains `backup.json` (see `BackupJson` in `DejavuBackup.kt`), wallpaper pictures in `wallpapers/`,
user-added search engines in `search-engines/` and extension packages in `extensions/` (see `BackupZip`).

| Part | Where it lives | How it is backed up |
| --- | --- | --- |
| Dejavu's settings | `kaizen_settings` | the whole file, see `BackupStores.DEJAVU` |
| Firefox's settings | `fenix_preferences` | the whole file, see `BackupStores.FENIX` |
| Switches of the settings screens | `<package>_preferences` | the whole file, see `BackupStores.APP` |
| Search engines picked, hidden or off | `mozac_feature_search_metadata` | the whole file, see `BackupStores.SEARCH` |
| Firefox's settings in DataStore files, like the desktop site of new tabs | `files/datastore/` | the files, see `BackupStores.isDataStoreBackedUp` |
| Search engines added | `files/search-engines/*.xml` | the files |
| User extensions, including manual installs | Gecko’s `extensions.json` and `extensions/*.xpi` | id, version, disabled state and package |
| about:config | `prefs.js` of Gecko's profile | the user's prefs, see `GeckoPrefs` |
| Site permissions, tracking protection exceptions | Gecko and the site permissions database | see `SiteSettingsBackup` |
| Custom actions | `dejavu_secrets` (encrypted) | `customActions` |
| Workspaces, pinned tabs, folders, essentials | `kaizen_workspaces` | `workspaces` |
| Open tabs | the browser's session | `tabs`, excluding private tabs, temporary containers and profile-specific extension pages |
| Containers | `kaizen_containers` | `containers` |
| Wallpapers | `dejavu_wallpapers` and their pictures | `wallpapers` |
| How workspaces sync, not the account | `kaizen_sync` | `sync` |

A preferences file is backed up whole, so a key added to it later is in the next backup by itself. Only keys that
belong to this install rather than to the user are left out: counters, dates, ids, migrations, prompts already shown
(`PrefsStore.isDeviceKey`, `BackupStores.isFenixDeviceKey`, `GeckoPrefs.isDeviceKey`).

The restore dialog offers to install missing extensions through Firefox’s file installer. It keeps existing extensions
in place and asks the user to review permissions for new ones. It disables newly installed extensions that were
disabled in the backup. Extension storage, private access and optional permissions stay on the original device.
Packages are numbered in the same order as the `extensions` array. A separate switch restores the launcher icon
if the saved choice is available and differs from the current icon. Both switches start off.

An empty section resets the corresponding settings. An older archive with no such section leaves those settings
alone. Restoring removes newer search engine files and known Firefox settings files missing from a saved section.
Device settings and unrelated files stay in place. Dejavu checks the selected files and saves a safety copy before
replacing settings. It finishes writing the custom actions before restarting.

Keep backups private. They can include open pages and credentials saved in custom actions. The ZIP file itself
is unencrypted.

## Adding a setting or a feature

- A setting kept in one of the files above needs nothing more. If its key looks like state of this install (it holds
  `count`, `last_`, `timestamp`, `_shown`, `migrat`, ...), give it another name or it is left out.
- A setting kept anywhere else, like a new preferences file or a file of its own, has to be added to the backup: as a
  `PrefsStore` in `BackupStores.PREFS`, or as a section of `DejavuBackup` that `DejavuBackups.collect` fills and
  `DejavuBackups.restore` puts back, with a watcher in `AutoBackup` so changing it makes a backup. A preferences file
  that belongs to this phone only goes in `BackupStores.LEFT_OUT`, with the reason.
- `BackupStoresTest` fails for a preferences file of Dejavu that is in none of those lists, and
  `DejavuSettingsBackupTest` checks that every setting of `DejavuSettings` comes back from a backup.

## Automatic backups

`AutoBackup` backs up by itself a few seconds after any of those settings changes, and once a day with the open tabs.
An automatic backup replaces the one made earlier in the same hour, as it holds that one's changes too, so a burst of
changes leaves one backup instead of pushing older ones out (`AutoBackup.prunable`); one made with Back up now, whose
name ends with `-now`, is not replaced that way. It keeps the newest backups (10
unless the user chose otherwise) in a folder inside Dejavu, or in a folder the user
picked, which stays when Dejavu is uninstalled. A backup the user pinned stays besides those and is not counted with
them; the pin is `-pinned` at the end of its file name (`BackupZip.isPinnedName`), so it stays with the file. Nothing
is written when the settings are the same as in the last backup (`BackupJson.fingerprint`). Restoring first saves a
backup of how things are (`BackupKind.BEFORE_RESTORE`), then Dejavu restarts so every setting is read anew; the prefs of
about:config go into `prefs.js` at that start, before Gecko reads it (`GeckoPrefs.applyPending`).

## AI recovery points

The assistant can propose a batch of edits. `AiPreview` works on a detached workspace repository with no
preferences. Its only output is a proposal for review. The single operation that applies the batch is
`AiOrganizer.apply`. It holds the sync and automatic backup locks and calls `AiHistory.run` before publishing.
There is no model command for backup, restore or deletion.

Keep every new editable value in `AiSnapshot` and implement its inverse through the same browser operations.
The settings catalog in `aiOptions` restricts both the proposed values and the ones that can be restored.
AI recovery points use `BackupJson` for the managed sections, with a separate version for the assistant.
They stay in the app’s no-backup directory. The editor verifies a saved copy by reading it back and comparing
it to the reviewed state. A pending entry remains available if applying stops midway. Ten entries are kept
independently of the automatic schedule, folder, deduplication and pinning.

Only the AI backup screen can request this point-in-time restore. It first makes the ordinary safety copy.
Imported ZIP files continue to use the ordinary merge rules, even if a file claims to be an AI backup.
