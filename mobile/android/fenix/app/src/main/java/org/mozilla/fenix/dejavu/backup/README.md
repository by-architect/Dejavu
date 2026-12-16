# Backups (#36)

Every setting of Dejavu, of Firefox and of about:config is in Dejavu's backups, and a new one has to be too.

## What a backup holds

A backup is a zip: `backup.json` (see `BackupJson` in `DejavuBackup.kt`), the wallpaper pictures in `wallpapers/` and
the search engines the user added in `search-engines/` (see `BackupZip`).

| Part | Where it lives | How it is backed up |
| --- | --- | --- |
| Dejavu's settings | `kaizen_settings` | the whole file, see `BackupStores.DEJAVU` |
| Firefox's settings | `fenix_preferences` | the whole file, see `BackupStores.FENIX` |
| Switches of the settings screens | `<package>_preferences` | the whole file, see `BackupStores.APP` |
| Search engines picked, hidden or off | `mozac_feature_search_metadata` | the whole file, see `BackupStores.SEARCH` |
| Firefox's settings in DataStore files, like the desktop site of new tabs | `files/datastore/` | the files, see `BackupStores.isDataStoreBackedUp` |
| Search engines added | `files/search-engines/*.xml` | the files |
| about:config | `prefs.js` of Gecko's profile | the user's prefs, see `GeckoPrefs` |
| Site permissions, tracking protection exceptions | Gecko and the site permissions database | see `SiteSettingsBackup` |
| Custom actions | `dejavu_secrets` (encrypted) | `customActions` |
| Workspaces, pinned tabs, folders, essentials | `kaizen_workspaces` | `workspaces` |
| Open tabs | the browser's session | `tabs` |
| Containers | `kaizen_containers` | `containers` |
| Wallpapers | `dejavu_wallpapers` and their pictures | `wallpapers` |
| How workspaces sync, not the account | `kaizen_sync` | `sync` |

A preferences file is backed up whole, so a key added to it later is in the next backup by itself. Only keys that
belong to this install rather than to the user are left out: counters, dates, ids, migrations, prompts already shown
(`PrefsStore.isDeviceKey`, `BackupStores.isFenixDeviceKey`, `GeckoPrefs.isDeviceKey`).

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
It keeps the newest backups (10 unless the user chose otherwise) in a folder inside Dejavu, or in a folder the user
picked, which stays when Dejavu is uninstalled. A backup the user pinned stays besides those and is not counted with
them; the pin is `-pinned` at the end of its file name (`BackupZip.isPinnedName`), so it stays with the file. Nothing
is written when the settings are the same as in the last backup (`BackupJson.fingerprint`). Restoring first saves a
backup of how things are (`BackupKind.BEFORE_RESTORE`), then Dejavu restarts so every setting is read anew; the prefs of
about:config go into `prefs.js` at that start, before Gecko reads it (`GeckoPrefs.applyPending`).
