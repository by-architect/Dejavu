<p align="center">
  <img src="docs/readme/dejavu-feature-graphic.png" alt="Dejavu Browser" width="640">
</p>

<p align="center">
  <strong>Your tabs, right where you left them.</strong><br>
  An independent Android browser with workspaces, containers and split view.<br>
  <a href="https://dejavubrowser.com"><strong>dejavubrowser.com</strong></a>
</p>

<p align="center">
  <a href="https://keepandroidopen.org/">
    <img src="https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Fkeepandroidopen.org%2F&amp;query=%2F%2Fspan%5B%40class%3D%22countdown-number%22%5D&amp;label=Keep%20Android%20Open&amp;prefix=Days%20left%20%C2%B7%20&amp;style=for-the-badge&amp;logo=android&amp;logoColor=3DDC84&amp;labelColor=152421&amp;color=076341" alt="Keep Android Open — days left on the campaign countdown" width="420">
  </a>
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.byarchitect.dejavu"><img alt="Google Play" src="https://img.shields.io/badge/Google%20Play-Dejavu-F2B84B?logo=googleplay&logoColor=white"></a>
  <a href="mailto:byarchitect@disroot.org?subject=Dejavu%20for%20iOS"><img alt="iOS: help wanted" src="https://img.shields.io/badge/iOS-help%20wanted-5A452A?logo=apple&logoColor=white"></a>
  <a href="LICENSE"><img alt="License: MPL 2.0" src="https://img.shields.io/badge/license-MPL%202.0-5A452A"></a>
  <a href="mailto:byarchitect@disroot.org"><img alt="Email: byarchitect@disroot.org" src="https://img.shields.io/badge/Email-byarchitect%40disroot.org-556B4F"></a>
  <a href="https://github.com/by-architect/Dejavu/stargazers"><img alt="GitHub stars" src="https://img.shields.io/github/stars/by-architect/Dejavu?color=F2B84B"></a>
  <a href="https://buymeacoffee.com/ByArchitect"><img alt="Buy me a coffee" src="https://img.shields.io/badge/Buy%20me%20a%20coffee-F2B84B?logo=buymeacoffee&logoColor=white"></a>
</p>

Dejavu is a browser that adapts to you. Send any tab to your own apps with one tap, edit every button in the menu,
choose where links from other apps open, and keep work, study and personal browsing apart in workspaces and
containers. Your workspaces, containers and pinned tabs sync with Zen Browser on your computer, or follow Firefox on
all your computers and phones. It runs on the Gecko engine, supports add-ons and tracking protection, and it is
private by default.

Open Dejavu and everything is where you left it, on every device. That feeling of having been here before is where
the name comes from.

<p align="center">
  <img src="docs/readme/dejavu-home.jpg" alt="Home with Essentials, pinned folders and travel tabs" width="160">
  <img src="docs/readme/dejavu-split-view.jpg" alt="Lake Braies and South Tyrol open in split view" width="160">
  <img src="docs/readme/dejavu-menu.jpg" alt="The page menu with reading tools, extensions and tab actions" width="160">
  <img src="docs/readme/dejavu-history.jpg" alt="Browsing history and recently closed tabs" width="160">
  <img src="docs/readme/dejavu-sign-in.jpg" alt="Sign in to sync using the camera or email" width="160">
</p>

## An independent browser

Dejavu is an independent project. It started as a fork of Firefox for Android (Fenix), Mozilla's open source mobile
browser, but it is not a Firefox product, and it is not made, endorsed or supported by Mozilla.

**Is Dejavu Zen Browser for Android?** No. Zen Browser has no Android app, and Dejavu is not part of Zen or made by the
Zen team. It is a separate Android browser that can sync with Zen: if you use Zen on your computer, your workspaces,
containers and pinned tabs show up on your phone too. Sync is the only thing the two share.

## Download

- <a href="https://play.google.com/store/apps/details?id=com.byarchitect.dejavu"><img src="docs/readme/badge-google-play.png" alt="Get it on Google Play" height="60" align="middle"></a> Tap **Install**.
- <a href="https://fdroid.link/#https://fdroid.byarchitect.org/fdroid/repo?fingerprint=50941BDAC56B056A520ABFA3FC7DAAB789DEE5B83B295DA54A1961C7BC8A91C9"><img src="docs/readme/badge-fdroid-byarchitect.png" alt="Add the ByArchitect repository to F-Droid" height="60" align="middle"></a> Add the repository to F-Droid and search for **Dejavu**.
- <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/by-architect/Dejavu"><img src="docs/readme/badge-obtainium.png" alt="Add Dejavu to Obtainium" height="60" align="middle"></a> Add Dejavu to track new GitHub releases.
- <a href="https://github.com/by-architect/Dejavu/releases/latest"><img src="docs/readme/badge-github.png" alt="Download the latest release on GitHub" height="60" align="middle"></a> Download the file ending in `arm64-v8a.apk`.
- <a href="https://f-droid.org/packages/com.byarchitect.dejavu/"><img src="docs/readme/badge-fdroid.png" alt="Get it on F-Droid" height="60" align="middle"></a> New versions reach F-Droid’s main repository later.

Check the SHA-256 signing fingerprint of GitHub and ByArchitect APKs with [AppVerifier](https://github.com/soupslurpr/AppVerifier).

```
AD:2C:4C:E3:BD:3A:A1:30:A4:3C:6E:6F:81:4A:14:7C:91:80:EE:3F:C1:80:A1:89:54:87:06:64:F1:47:F1:4A
```

## Features

[**ROADMAP**](https://github.com/users/by-architect/projects/1)

<!-- features:start -->
<details>
<summary><h3>v5.0 · Preview</h3></summary>

<h3>Home and workspaces</h3>

<details>
<summary><strong>Wallpaper colors</strong> · <span>Match the controls on Home to your wallpaper.</span></summary>
<p>Open the workspace menu and choose Edit workspace. Pick a wallpaper and save it. The search bar, Essentials and tab panels take their colors from the picture, so you can tell workspaces apart at a glance.</p>
<img src="docs/readme/features/v5.0/gifs/home-and-workspaces/dejavu-workspace-shades.gif" alt="Switching from a gold wallpaper to a blue one changes the colors of the panels on Home" width="260" loading="lazy">
</details>

<details>
<summary><strong>Collapsible pinned tabs</strong> · <span>Fold your pinned tabs and see how many are awake.</span></summary>
<p>Tap Pinned tabs to make room for the rest of the workspace. The number beside the folded list counts only awake tabs. Put the last one to sleep and the number disappears. Tap the heading again to see every pin.</p>
<img src="docs/readme/features/v5.0/gifs/home-and-workspaces/dejavu-pinned-tabs.gif" alt="Folding the pinned list, putting a tab to sleep and checking the count" width="260" loading="lazy">
</details>

<details>
<summary><strong>Tab order</strong> · <span>Keep the tabs you used most recently at the top.</span></summary>
<p>Open the sort menu in the tab row and choose Last used. You can also sort by when you opened each tab or keep a manual order. Each workspace remembers its own choice.</p>
<img src="docs/readme/features/v5.0/gifs/home-and-workspaces/dejavu-sort-tabs.gif" alt="Choosing Last used in the workspace’s sort menu" width="260" loading="lazy">
</details>

<details>
<summary><strong>Workspace and folder buttons</strong> · <span>Start a workspace or group its pinned tabs from Home.</span></summary>
<p>Tap the plus beside the workspace menu to name a new space and choose its icon and theme. To organize the current space, tap the folder beside Pinned tabs, give the folder a name and drag tabs into it.</p>
<img src="docs/readme/features/v5.0/gifs/home-and-workspaces/dejavu-workspace-tools.gif" alt="Opening the New workspace and New folder dialogs from their buttons on Home" width="260" loading="lazy">
</details>

<details>
<summary><strong>Names on Essentials</strong> · <span>Show each site’s name below its icon.</span></summary>
<p>If two shortcuts look alike, open Settings, choose Customize and turn on Show names in Essentials tiles. Return to Home to see a label under each of your favorite sites.</p>
<img src="docs/readme/features/v5.0/gifs/home-and-workspaces/dejavu-essential-names.gif" alt="Turning on tile names and returning to labeled shortcuts on Home" width="260" loading="lazy">
</details>

<details>
<summary><strong>Media controls</strong> · <span>Control audio from Home while the page stays open.</span></summary>
<p>When a tab is playing audio, return to Home to find the player above the bottom bar. Drag along the track to jump to another point, pause playback, skip to the next track or mute it. You can dismiss the player and keep the tab.</p>
<img src="docs/readme/features/v5.0/gifs/home-and-workspaces/dejavu-media-player.gif" alt="Pausing, seeking, skipping tracks and muting audio from the Home player" width="260" loading="lazy">
</details>

<details>
<summary><strong>Guided tips</strong> · <span>Walk through shortcuts one at a time.</span></summary>
<p>Each tip points to a control and explains what it does. Tap Next to move straight to the next highlight, or choose Hide tips when you are ready to explore on your own.</p>
<img src="docs/readme/features/v5.0/gifs/home-and-workspaces/dejavu-tips.gif" alt="Stepping through highlighted buttons for folders and new tabs with Next" width="260" loading="lazy">
</details>

<h3>Tabs and search</h3>

<details>
<summary><strong>Pull down to search</strong> · <span>Start a search with a swipe on Home.</span></summary>
<p>Scroll to the top of your workspace and pull down. A search box opens over the blurred tab list, with your containers and search engines above it. Type a query or paste an address to continue.</p>
<img src="docs/readme/features/v5.0/gifs/tabs-and-search/dejavu-pull-search.gif" alt="Pulling down on Home and typing Lisbon in the floating search box" width="260" loading="lazy">
</details>

<details>
<summary><strong>New tab button</strong> · <span>Open a site from the row above your tabs.</span></summary>
<p>Tap the plus at the start of the tab row. Type a web address in the search box and press Go. The site opens in a new tab and the pages you already had stay in the workspace.</p>
<img src="docs/readme/features/v5.0/gifs/tabs-and-search/dejavu-new-tab.gif" alt="Using the plus button and entering the Dejavu website address" width="260" loading="lazy">
</details>

<details>
<summary><strong>Private tab button</strong> · <span>Start a search in a private tab from Home.</span></summary>
<p>Tap the glasses next to the new tab button. The search box opens with Private already selected, so you can check the mode before you enter an address or search for something.</p>
<img src="docs/readme/features/v5.0/gifs/tabs-and-search/dejavu-private-tab.gif" alt="Tapping the glasses to open the search box with Private selected" width="260" loading="lazy">
</details>

<details>
<summary><strong>Reopen a closed tab</strong> · <span>Bring back the tab you just closed.</span></summary>
<p>If you close the wrong page on Home, use the reopen button next to the glasses in the tab row. The closed tab returns to the list in that workspace.</p>
<img src="docs/readme/features/v5.0/gifs/tabs-and-search/dejavu-reopen-tab.gif" alt="Closing a page and restoring its row with the reopen button" width="260" loading="lazy">
</details>

<details>
<summary><strong>Clear and undo</strong> · <span>Clear unpinned tabs in one go and undo it if needed.</span></summary>
<p>Tap Clear above the open tabs to tidy the current workspace. Pinned tabs and their folders stay in place. If there was a page you still needed, tap Undo in the message at the bottom to bring the group back.</p>
<img src="docs/readme/features/v5.0/gifs/tabs-and-search/dejavu-clear-tabs.gif" alt="Clearing five tabs and restoring them while the Tools folder stays pinned" width="260" loading="lazy">
</details>

<details>
<summary><strong>Keyboard navigation</strong> · <span>Move through address suggestions with the arrow keys.</span></summary>
<p>With a keyboard connected, start typing in the address bar. Press Down or Up to move the highlight between suggestions, then press Enter to choose the highlighted result.</p>
<img src="docs/readme/features/v5.0/gifs/tabs-and-search/dejavu-keyboard-search.gif" alt="Moving the highlight between search suggestions and an open Lisbon tab" width="260" loading="lazy">
</details>

<details>
<summary><strong>Startpage</strong> · <span>Pick Startpage as your search engine during setup.</span></summary>
<p>On the Choose your search engine screen, select Startpage and tap Next. You can decide separately whether to show suggestions as you type in the address bar.</p>
<img src="docs/readme/features/v5.0/gifs/tabs-and-search/dejavu-startpage.gif" alt="Choosing Startpage from the search engines offered during setup" width="260" loading="lazy">
</details>

<h3>Browsing and sharing</h3>

<details>
<summary><strong>Desktop sites across tabs</strong> · <span>Use the desktop layout on more than one page.</span></summary>
<p>Open the More menu and turn on Desktop site for all tabs. Switch to another tab to see it load the desktop layout too. This is useful when you need the full controls on several sites.</p>
<img src="docs/readme/features/v5.0/gifs/browsing-and-sharing/dejavu-desktop-tabs.gif" alt="Enabling Desktop site and switching to the desktop layout of a Wikipedia article" width="260" loading="lazy">
</details>

<details>
<summary><strong>Switch containers</strong> · <span>Change which account a tab uses from the address bar.</span></summary>
<p>Hold the page count and choose a container such as Work. Each container keeps its own cookies and site data, so you can sign in to the same site with different accounts. The colored ring around the count tells you which container is active.</p>
<img src="docs/readme/features/v5.0/gifs/browsing-and-sharing/dejavu-containers.gif" alt="Choosing Work from the page count menu and seeing an orange ring around the count" width="260" loading="lazy">
</details>

<details>
<summary><strong>Links from other apps</strong> · <span>Choose where to open a link each time you tap one.</span></summary>
<p>In Links from other apps, turn on Ask every time. When you follow a link, choose both the workspace that will hold the tab and the container whose sign-in you want to use. You can also open the link privately.</p>
<img src="docs/readme/features/v5.0/gifs/browsing-and-sharing/dejavu-ask-links.gif" alt="Opening an incoming link in the Travel workspace with the Personal container" width="260" loading="lazy">
</details>

<details>
<summary><strong>Website shortcuts</strong> · <span>Put a site on your phone’s home screen.</span></summary>
<p>In the More menu, tap Edit and drag Add to Home screen onto the actions bar. Visit the page, tap your new button and check the shortcut name before you add it to your phone.</p>
<img src="docs/readme/features/v5.0/gifs/browsing-and-sharing/dejavu-home-shortcut.gif" alt="Adding the shortcut button to the bar and naming a shortcut for Porto" width="260" loading="lazy">
</details>

<details>
<summary><strong>Share to an app</strong> · <span>Give your favorite sharing app its own button.</span></summary>
<p>Create a custom action, choose Share to an app and pick an app from the list. Dejavu uses its icon so you can find it on the menu or bar where you put the action. Leave the recipient blank to choose one each time.</p>
<img src="docs/readme/features/v5.0/gifs/browsing-and-sharing/dejavu-share-action.gif" alt="Picking Gmail in the custom action editor and seeing its icon" width="260" loading="lazy">
</details>

<details>
<summary><strong>Saved recipients</strong> · <span>Keep a frequent recipient with a share action.</span></summary>
<p>For an app that supports it, fill in Send straight to and save the action. When you share a tab with that action, the recipient is already chosen. The example saves an email address without sending a message.</p>
<img src="docs/readme/features/v5.0/gifs/browsing-and-sharing/dejavu-direct-share.gif" alt="Saving a sample recipient for a Gmail share action" width="260" loading="lazy">
</details>

<h3>Site protections</h3>

<details>
<summary><strong>Connection details</strong> · <span>Check the certificate behind a secure connection.</span></summary>
<p>Tap the shield in the address bar and expand Technical details. You can see who issued the site’s certificate, which domain it covers and when it expires. Open the certificate to follow the chain of trust.</p>
<img src="docs/readme/features/v5.0/gifs/site-protections/dejavu-site-shield.gif" alt="Expanding the connection details and scrolling through the certificate for dejavubrowser.com" width="260" loading="lazy">
</details>

<details>
<summary><strong>Trackers and uBlock Origin</strong> · <span>Review what blocked content on the current site.</span></summary>
<p>Open the shield to check the tracker count. If part of the site fails to load, you can test it with tracking protection off for that site and switch it back on from the same panel. Tap uBlock Origin to see the extension’s own controls.</p>
<img src="docs/readme/features/v5.0/gifs/site-protections/dejavu-tracking-protection.gif" alt="Switching tracking protection off and on for one site and opening uBlock Origin" width="260" loading="lazy">
</details>

<details>
<summary><strong>Secure DNS providers</strong> · <span>Choose who looks up site addresses for you.</span></summary>
<p>Open the shield to see how Dejavu looked up the current site. Tap DNS over HTTPS to choose a provider for encrypted lookups or enter your own. With the setting off, Dejavu uses your network’s address lookup service.</p>
<img src="docs/readme/features/v5.0/gifs/site-protections/dejavu-secure-dns.gif" alt="Opening DNS over HTTPS and comparing Quad9, Mullvad, Cloudflare and the custom option" width="260" loading="lazy">
</details>

<details>
<summary><strong>Secure DNS exceptions</strong> · <span>Use your network’s address lookup for just one site.</span></summary>
<p>If a site only works on your local network, open its shield and turn off Secure DNS for that site. Other sites keep your usual setting. Turn the switch back on to remove the exception.</p>
<img src="docs/readme/features/v5.0/gifs/site-protections/dejavu-dns-exceptions.gif" alt="Turning secure lookups off for one domain and then restoring them" width="260" loading="lazy">
</details>

<details>
<summary><strong>Cookies and site data</strong> · <span>Clear one website’s data without disturbing other sites.</span></summary>
<p>Tap the shield and choose Clear cookies and site data. Check the domain in the confirmation before continuing. Clearing the data can sign you out of that site or empty a shopping cart, so you can still cancel here.</p>
<img src="docs/readme/features/v5.0/gifs/site-protections/dejavu-site-data.gif" alt="Reviewing the warning before clearing cookies and site data for the current domain" width="260" loading="lazy">
</details>

<h3>Import and backup</h3>

<details>
<summary><strong>Import from another browser</strong> · <span>Find transfer instructions for browsers on your phone.</span></summary>
<p>Open Import and export tabs in Settings and select an installed browser. For Chrome, open the tab switcher, select the tabs you want and share them with Import tabs to Dejavu.</p>
<img src="docs/readme/features/v5.0/gifs/import-and-backup/dejavu-browser-import.gif" alt="Opening the instructions for sharing selected tabs from Chrome" width="260" loading="lazy">
</details>

<details>
<summary><strong>Import pinned tabs</strong> · <span>Choose which shared links to pin in a workspace.</span></summary>
<p>Share a group of links with Dejavu and review the list before importing. Uncheck any links you want to skip, choose Pinned tabs in the destination workspace and tap Import. The selected pages appear together under Pinned tabs.</p>
<img src="docs/readme/features/v5.0/gifs/import-and-backup/dejavu-import-tabs.gif" alt="Leaving one link out and pinning the other two in the Home workspace" width="260" loading="lazy">
</details>

<details>
<summary><strong>Import Essentials</strong> · <span>Turn shared links into shortcuts at the top of Home.</span></summary>
<p>Choose Essentials in the import dialog and check the sites you want to keep handy. Tap Import to put them above the workspace list, where you can reach them without opening a folder.</p>
<img src="docs/readme/features/v5.0/gifs/import-and-backup/dejavu-import-essentials.gif" alt="Importing three selected sites into the Essentials row" width="260" loading="lazy">
</details>

<details>
<summary><strong>Pinned backups</strong> · <span>Keep a copy of your setup before making changes.</span></summary>
<p>In Back up and restore, tap Back up now. Pin the saved copy to keep it when older automatic backups are cleared. Tap a backup to review what it contains before deciding whether to restore it.</p>
<img src="docs/readme/features/v5.0/gifs/import-and-backup/dejavu-backups.gif" alt="Creating a backup, pinning it and opening the restore preview" width="260" loading="lazy">
</details>

<details>
<summary><strong>Automatic backups and files</strong> · <span>Decide how many backups to keep and where they go.</span></summary>
<p>Pick a backup folder and set Backups to keep. Pinned copies are kept separately from that limit. You can also export a file to move your setup to another phone. Keep it private because it can include keys used by your custom actions.</p>
<img src="docs/readme/features/v5.0/gifs/import-and-backup/dejavu-automatic-backups.gif" alt="Choosing a backup limit and reviewing the file export options" width="260" loading="lazy">
</details>

<details>
<summary><strong>Restore from Zen</strong> · <span>Bring a Zen workspace and its open tabs to your phone.</span></summary>
<p>Select the folder containing your Zen backups and choose Restore from Zen. Check the workspace and pinned tab counts, then decide whether to include unpinned tabs. Choose Add to keep your current workspaces alongside the imported ones.</p>
<img src="docs/readme/features/v5.0/gifs/import-and-backup/dejavu-zen-restore.gif" alt="Adding a sample Travel workspace from Zen with unpinned tabs included" width="260" loading="lazy">
</details>

<h3>Translation</h3>

<details>
<summary><strong>Page translation</strong> · <span>Read an article in your preferred language.</span></summary>
<p>Tap the translation icon in the address bar. Check the detected language, choose the language you want to read and tap Translate. Dejavu translates the page on your device and keeps you in the same tab.</p>
<img src="docs/readme/features/v5.0/gifs/translation/dejavu-translate.gif" alt="Translating a French article about Porto Moniz into English" width="260" loading="lazy">
</details>

<details>
<summary><strong>Translation preferences</strong> · <span>Set different rules for a language and a website.</span></summary>
<p>Open the language list in the translation dialog to pick another language. In Translation options, you can ask Dejavu to always translate French, stop offering to translate it or leave just the current site in its original language.</p>
<img src="docs/readme/features/v5.0/gifs/translation/dejavu-translation-options.gif" alt="Browsing the language list and opening the translation rules for French and the current site" width="260" loading="lazy">
</details>

<details>
<summary><strong>Offline languages</strong> · <span>Download languages before you lose your connection.</span></summary>
<p>Open Download languages in translation settings. Check how much space each language takes and download the ones you need offline. Remove one to free up space and it returns to the list of available downloads.</p>
<img src="docs/readme/features/v5.0/gifs/translation/dejavu-offline-languages.gif" alt="Removing the Arabic language download and finding it in the list again" width="260" loading="lazy">
</details>

<h3>Appearance and settings</h3>

<details>
<summary><strong>App icons</strong> · <span>Choose the icon you see on your phone.</span></summary>
<p>Open Customize in Settings to compare the black, yellow and blue icons. Tap the one you want and review the change before confirming. If Dejavu closes, open it again from its new icon.</p>
<img src="docs/readme/features/v5.0/gifs/appearance-and-settings/dejavu-app-icons.gif" alt="Choosing an app icon and opening the change confirmation" width="260" loading="lazy">
</details>

<details>
<summary><strong>High refresh rate</strong> · <span>Let pages scroll at your screen’s highest supported rate.</span></summary>
<p>Turn on High refresh rate in Customize to use the faster setting on a compatible phone. It can use more battery. The recording shows where to find the switch because a GIF cannot show the difference at full speed.</p>
<img src="docs/readme/features/v5.0/gifs/appearance-and-settings/dejavu-refresh-rate.gif" alt="Toggling High refresh rate in Customize" width="260" loading="lazy">
</details>

<details>
<summary><strong>Monthly coffee goal</strong> · <span>See how close the community is to its monthly goal.</span></summary>
<p>Open Settings and look for Buy me a coffee. The bar shows how much support has come in this month and how far it goes toward the goal. The figures in this recording are from a test build.</p>
<img src="docs/readme/features/v5.0/gifs/appearance-and-settings/dejavu-coffee-goal.gif" alt="Opening Settings and watching the monthly support bar fill" width="260" loading="lazy">
</details>

<details>
<summary><strong>Notification prompt</strong> · <span>Read the notification choices at your preferred text size.</span></summary>
<p>The prompt explains how notifications help you follow downloads and control media. It uses your light or dark theme. With larger type, the buttons stack so you can still read both choices.</p>
<img src="docs/readme/features/v5.0/gifs/appearance-and-settings/dejavu-notification-layouts.gif" alt="Comparing the notification prompt in dark mode, light mode and with larger text" width="260" loading="lazy">
</details>

</details>

<details>
<summary><h3>v4.2 · Phone tour</h3></summary>

<h3>Everyday browsing</h3>

<details>
<summary><strong>Workspaces</strong> · <span>Swipe between separate sets of tabs.</span></summary>
<p>Keep work, study and personal browsing in different workspaces. Each has an icon, a background and its own tabs. Swipe across Home to pick up the set you need without closing the others.</p>
<img src="docs/readme/features/v4.2/gifs/dejavu-workspaces.gif" alt="Swiping between workspaces with different colors and tabs on a phone" width="260" loading="lazy">
</details>

<details>
<summary><strong>Folders for a trip</strong> · <span>Keep related pages together in one named folder.</span></summary>
<p>Hold a tab to start a selection, then tap the other pages that belong with it. Choose New folder and give it a name. In this example, three articles about Lisbon become a single group.</p>
<img src="docs/readme/features/v4.2/gifs/dejavu-folders.gif" alt="Selecting three travel pages and naming a new folder Lisbon" width="260" loading="lazy">
</details>

<details>
<summary><strong>Two pages at once</strong> · <span>Follow a link without losing your place.</span></summary>
<p>Hold a link and choose to open it in split view. On a phone, the linked page opens below the original so you can compare the two. Try it with a travel guide and a map or a pair of articles.</p>
<img src="docs/readme/features/v4.2/gifs/dejavu-split-view.gif" alt="Opening a link below an article about trams in Lisbon" width="260" loading="lazy">
</details>

<details>
<summary><strong>Custom actions</strong> · <span>Make a button that sends a page to your own app.</span></summary>
<p>Start with a ready-made example such as Karakeep in the action editor. Fill in your server’s address and use the page title and address variables to save whatever page is open when you tap the button.</p>
<img src="docs/readme/features/v4.2/gifs/dejavu-actions.gif" alt="Filling in the custom action editor from the Karakeep example" width="260" loading="lazy">
</details>

<details>
<summary><strong>The More menu</strong> · <span>Pull your browsing tools into reach.</span></summary>
<p>Swipe up from the actions bar to open the menu over the page. Tap Edit to move your most-used actions to the bar, arrange the remaining buttons in rows or add a custom action.</p>
<img src="docs/readme/features/v4.2/gifs/dejavu-menu.gif" alt="Swiping up to reveal the More menu over a Wikipedia article" width="260" loading="lazy">
</details>

<details>
<summary><strong>Sign in to sync</strong> · <span>Link your phone to your Mozilla account.</span></summary>
<p>Tap the account button at the top of Home to start signing in. You can pair the phone with Firefox on a computer using the camera or sign in with email. Then choose what to sync in your account settings.</p>
<img src="docs/readme/features/v4.2/gifs/dejavu-sync.gif" alt="Opening the account screen and finding the camera and email sign-in options" width="260" loading="lazy">
</details>

</details>

<details>
<summary><h3>v4.1 · Tablets and search</h3></summary>

<h3>Larger screens and shortcuts</h3>

<details>
<summary><strong>Tablet sidebar</strong> · <span>Keep your tabs in sight beside the page.</span></summary>
<p>On a large screen, open Settings, then Customize and Bars. Choose the sidebar layout to keep workspaces, tabs and page controls along the edge. Switch tabs there while the page stays in view.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-tab-sidebar.gif" alt="Opening the tab sidebar next to a web page on a tablet" width="260" loading="lazy">
</details>

<details>
<summary><strong>Floating search</strong> · <span>Search in the middle of a tablet screen.</span></summary>
<p>Tap the address bar on a tablet. The search field and suggestions open together over the page, close to the on-screen keyboard. You can still see the page around them while you type.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-floating-search.gif" alt="Opening the floating tablet search field and its suggestions" width="260" loading="lazy">
</details>

<details>
<summary><strong>Two-pane settings</strong> · <span>Keep the settings list open as you explore.</span></summary>
<p>On a wide screen, choose a category on the left to open its controls on the right. Switch between categories without backing out to the full list after each change.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-settings-panes.gif" alt="Moving between settings categories while the category list stays visible" width="260" loading="lazy">
</details>

<details>
<summary><strong>Search shortcuts</strong> · <span>Pick a search engine with @ or type its keyword.</span></summary>
<p>Type @ in the address bar to see your search engines and choose one for this search. For a site you visit often, assign a keyword to its engine or bookmark and type that shortcut in the address bar.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-search-keywords.gif" alt="Using a search shortcut to look up Ankara on a map" width="260" loading="lazy">
</details>

</details>

<details>
<summary><h3>v4.0 · Tab tools</h3></summary>

<h3>Also available in v3.2</h3>

<details>
<summary><strong>Page history</strong> · <span>Jump back several pages in one tab.</span></summary>
<p>Tap the page count in the address bar to see the pages this tab has visited. Select an earlier page to go straight back to it, even if you have followed several links since then.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-page-history.gif" alt="Opening the tab’s page list and returning to an earlier article" width="260" loading="lazy">
</details>

<details>
<summary><strong>Reopen from the menu</strong> · <span>Recover the last closed tab while reading another page.</span></summary>
<p>Open More and choose Reopen closed tab. The page returns without a trip to History. If you use this often, put the same action on the bar below the page.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-restore-tab.gif" alt="Restoring an article with Reopen closed tab in the More menu" width="260" loading="lazy">
</details>

<details>
<summary><strong>Sidebery import and export</strong> · <span>Move tabs between Dejavu and Sidebery on Firefox.</span></summary>
<p>In Settings, open Tabs, workspaces and containers, then Import and export tabs. Choose Import from Sidebery to bring a saved set of tabs into Dejavu, or use Export to Sidebery to move tabs back to your computer.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-sidebery.gif" alt="Opening the Sidebery import options in Settings" width="260" loading="lazy">
</details>

</details>

<details>
<summary><h3>v3.0 · Layout and offline reading</h3></summary>

<h3>Pages and workspaces</h3>

<details>
<summary><strong>Tab animations</strong> · <span>See where a page belongs when you go Home.</span></summary>
<p>Open a tab and watch the page grow out of its row. When you return to Home it shrinks back into the same spot, so you can find the tab you were just reading.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-tab-zoom.gif" alt="A page growing out of a tab and returning to its row on Home" width="260" loading="lazy">
</details>

<details>
<summary><strong>Address bar position</strong> · <span>Put the address bar at the top or bottom.</span></summary>
<p>Open Customize in Settings and choose Bars. Switch the address bar position to suit how you hold your phone, then return to a page to try the new layout.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-bar-layouts.gif" alt="Changing the position of the address bar and returning to a page" width="260" loading="lazy">
</details>

<details>
<summary><strong>Workspace wallpapers</strong> · <span>Give each workspace its own backdrop.</span></summary>
<p>Choose Edit workspace from the workspace menu, then select Wallpaper. Try a picture and adjust its shade before saving. You can give a different picture to each workspace to recognize it as you swipe.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-wallpaper.gif" alt="Picking a wallpaper and adjusting its shade in Edit workspace" width="260" loading="lazy">
</details>

<details>
<summary><strong>Save a page offline</strong> · <span>Keep a local copy to read on the go.</span></summary>
<p>Add Save page to the More menu in Customize. Use it while you are online and wait for the download to finish. Open the saved copy from Downloads when you no longer have a connection.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-save-page.gif" alt="Saving a Wikipedia article and seeing the download complete" width="260" loading="lazy">
</details>

</details>

<details>
<summary><h3>v2.0 · Firefox sync</h3></summary>

<h3>Connected devices</h3>

<details>
<summary><strong>Firefox workspaces</strong> · <span>Give each of your Firefox devices its own workspace.</span></summary>
<p>Sign in with the same Mozilla account on both devices and turn on Open tabs in Firefox. Choose Firefox under Sync with in Dejavu. Your pinned tabs stay pinned and tab groups become folders in each device’s workspace.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-firefox-sync.gif" alt="A laptop’s Firefox tabs appearing together in a workspace on the phone" width="260" loading="lazy">
</details>

</details>

<details>
<summary><h3>v1.6 · Sleeping tabs</h3></summary>

<h3>Memory use</h3>

<details>
<summary><strong>Put a folder to sleep</strong> · <span>Free memory without losing the group.</span></summary>
<p>Use the sleep button on a folder to put its tabs to sleep together. The folder and tab names stay on Home. Tap a sleeping tab to load it again when you need it.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-sleep.gif" alt="Putting the tabs in a travel folder to sleep together" width="260" loading="lazy">
</details>

</details>

<details>
<summary><h3>v1.0 · The original tour</h3></summary>

<h3>Workspace basics</h3>

<details>
<summary><strong>Workspace colors</strong> · <span>Give each workspace a color of its own.</span></summary>
<p>Open the workspace menu, choose Edit workspace and pick a color. Use different colors for work and personal browsing so you can tell which set of tabs is open before you follow a link.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-themes.gif" alt="Changing the workspace theme from gold to blue" width="260" loading="lazy">
</details>

<details>
<summary><strong>Swipe for the menu</strong> · <span>Reach page actions with a single gesture.</span></summary>
<p>Start on the bar below a page and swipe up. The menu opens over the page so you can choose an action and get back to reading without leaving the tab.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-swipe-menu.gif" alt="Swiping up from the bottom bar to reveal page actions" width="260" loading="lazy">
</details>

<details>
<summary><strong>Send a tab to your apps</strong> · <span>Reuse a request each time you save a link.</span></summary>
<p>In Customize, open Tab actions and create a custom action for a service you use. Set up the request once with placeholders for the current page. The same action can then send different articles to your reading list.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-actions.gif" alt="Running a custom action on a tab and seeing the saved message" width="260" loading="lazy">
</details>

<details>
<summary><strong>Zen workspaces</strong> · <span>Bring the sidebar from your computer to your phone.</span></summary>
<p>Turn on sidebar sync in Zen and sign in to the same Mozilla account in Dejavu. Choose Zen under Sync with and enable workspace sync. Your workspaces, pinned tabs, Essentials and folders follow you between devices.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-zen-sync.gif" alt="Matching tabs and workspaces on a computer running Zen and a phone running Dejavu" width="260" loading="lazy">
</details>

<details>
<summary><strong>Tab folders</strong> · <span>Group several tabs under one name.</span></summary>
<p>Hold a tab, select the other pages you want to keep with it and choose New folder. Give the group a name. Fold the folder when you want more room for the rest of the workspace.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-folders.gif" alt="Grouping travel pages in a new folder named Paris trip" width="260" loading="lazy">
</details>

<details>
<summary><strong>Drag and drop</strong> · <span>Move a page into a folder or Essentials.</span></summary>
<p>Hold a tab and drag it to the folder where it belongs. For a page you open every day, drag it to the Essentials row instead so you can reach it from the top of Home.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-drag.gif" alt="Dragging a tab into a folder and another into the Essentials row" width="260" loading="lazy">
</details>

<details>
<summary><strong>Reorder workspaces</strong> · <span>Put frequently used workspaces next to each other.</span></summary>
<p>Hold a workspace icon and drag it along the row. Release it in its new spot to change the order you move through when you swipe between workspaces.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-workspace-order.gif" alt="Dragging a workspace icon to a new position in the row" width="260" loading="lazy">
</details>

<details>
<summary><strong>Split view</strong> · <span>Keep a reference open while you read.</span></summary>
<p>Hold a link and open it in split view to see the linked page alongside the original. You can look up a museum on a map, for example, while keeping the article about it on screen.</p>
<img src="docs/readme/features/tour/gifs/dejavu-feature-split-view.gif" alt="Viewing a map of the Louvre together with the article about it" width="260" loading="lazy">
</details>

</details>

<!-- features:end -->

## Early test versions

- Copy the [Dejavu Test repository link](https://fdroid.byarchitect.org/test-2025bfpt6hunqbzikztu/repo?fingerprint=62EFF007F5EEFEABB74853B87AC55E2BD2D69A46968357883EE120383004F7CC) and paste it in F-Droid under **Settings → Repositories → +**.
- On your phone, [open the repository in F-Droid](https://fdroid.link/#https://fdroid.byarchitect.org/test-2025bfpt6hunqbzikztu/repo?fingerprint=62EFF007F5EEFEABB74853B87AC55E2BD2D69A46968357883EE120383004F7CC) and tap **Add repository**.
- To scan the code, tap **+** under **Repositories** in F-Droid.

<a href="https://fdroid.link/#https://fdroid.byarchitect.org/test-2025bfpt6hunqbzikztu/repo?fingerprint=62EFF007F5EEFEABB74853B87AC55E2BD2D69A46968357883EE120383004F7CC"><img src="docs/readme/fdroid-test-qr.svg" alt="Scan to add the Dejavu Test repository to F-Droid" width="171"></a>

Search for **Dejavu Test** in F-Droid and tap **Install**.

## Report a bug or request a feature

| Channel | Link |
| --- | --- |
| GitHub | [Open issue](https://github.com/by-architect/Dejavu/issues/new/choose) |
| Email | [byarchitect@disroot.org](mailto:byarchitect@disroot.org) |
| Matrix | [#dejavu-browser:matrix.org](https://matrix.to/#/#dejavu-browser:matrix.org) |

## Sponsors

<!-- supporters:start -->
<p><img src="https://cdn.buymeacoffee.com/uploads/profile_pictures/default/v2/C2D9E1/QB.png" alt="Sponsor avatar" width="48" height="48" align="middle">&nbsp; <strong>Quinn Brown</strong></p>
<p><img src="https://cdn.buymeacoffee.com/uploads/profile_pictures/default/v2/FAC799/LR.png" alt="Sponsor avatar" width="48" height="48" align="middle">&nbsp; <strong>L R</strong></p>
<p><img src="https://cdn.buymeacoffee.com/uploads/profile_pictures/default/v2/B6CDBD/WO.png" alt="Sponsor avatar" width="48" height="48" align="middle">&nbsp; <strong>Wolfe</strong></p>
<p><img src="https://cdn.buymeacoffee.com/uploads/profile_pictures/default/v2/B6CDBD/NI.png" alt="Sponsor avatar" width="48" height="48" align="middle">&nbsp; <strong>Nick</strong></p>
<p><img src="https://cdn.buymeacoffee.com/uploads/profile_pictures/default/v2/FAC799/CH.png" alt="Sponsor avatar" width="48" height="48" align="middle">&nbsp; <strong>Chad</strong></p>
<!-- supporters:end -->

<a href="https://buymeacoffee.com/ByArchitect"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy me a coffee" width="160"></a>

## Privacy

Dejavu does not collect your data. The [privacy policy](PRIVACY.md) explains what stays on your device and what the
optional features, like sync, share with Mozilla and your search engine.

## License

Dejavu is licensed under the [Mozilla Public License 2.0](LICENSE), like Firefox. Some third-party parts of the code
have their own licenses, listed in [toolkit/content/license.html](toolkit/content/license.html). The Rounded icons are
Google's [Material Symbols](https://github.com/google/material-design-icons), under the
[Apache License 2.0](toolkit/content/licenses/apache.txt).

Dejavu is an independent project, not made or endorsed by Mozilla or the Zen Browser team. Firefox is a trademark of
the Mozilla Foundation, and this repository grants no rights to Mozilla's trademarks.
