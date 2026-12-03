# App manager

An FTTools tool that lists every app on the phone, shows its details, storage and permissions, and opens the system pages where you change them.

## Using it

1. Open **App manager** from the FTTools home screen. The list loads in the background and shows each app's icon, name, version and size (when known).
2. Small chips mark special apps:
   - **Debug**: a debuggable build, such as one installed from Android Studio.
   - **System**: came with the phone.
   - **Updated system app**: came with the phone and has been updated since.
   - **Disabled**: turned off in Settings.
3. Use the search box to find an app by name or package name.
4. **Show** picks which apps are listed: **User apps** (default), **System apps**, **All** or **Debug builds only**.
5. **Sort by** orders the list by **Name**, **Recently installed**, **Recently updated** or **Size**. Size appears only once usage access is allowed. The number of apps shown is above the list.
6. Tap an app to see its details. Back returns to the list; back again leaves the tool.

### App details

- **About**: package name, version name and code, target and min SDK, when it was first installed and last updated (for example "16 Nov 2026, 1:15 pm"), where it was installed from (Play Store, another store or app, or "Installed from a computer or file (sideloaded)"), whether it's debuggable, and the APK path and size.
- **Storage**: app size, data, cache and total. Needs usage access; without it the card shows **Allow usage access**, which opens the Settings page.
  - **Clear** next to the cache size opens the app's system page; tap **Storage**, then **Clear cache**. Android doesn't let one app clear another app's cache directly.
- **Permissions**: every permission the app asks for, with its name and whether it's **Granted** or **Not granted**. Runtime permissions (the ones Android asks you about, such as camera or location) come first. Long lists show the first 20 with a **Show all** button.
- **Actions**:
  - **Open app** starts the app (greyed out for apps with no launcher screen).
  - **App info** opens the app's system settings page.
  - **Notifications** opens its notification settings.
  - **Open by default** opens its link settings (Android 12 and newer).
  - **Disable** (or **Enable** for a disabled app) opens the app's system page, where the phone shows **Disable** for apps it allows to be disabled, mostly preinstalled ones.
  - Below the buttons, **Copy command** copies an adb command that disables (or enables) any app from a computer: `adb shell pm disable-user --user 0 <package>`. Android doesn't let one app disable another itself.
  - **Uninstall** asks Android to remove the app. For updated system apps it's **Uninstall updates**; system apps that can't be removed don't show it.

The list and details refresh when you come back to FTTools, so an app you just uninstalled disappears and changed settings show up.

## Limits

- Android doesn't let one app change another app's permissions or settings, or clear its cache. The buttons open the system page where you make the change yourself.
- Storage sizes need usage access. Without it, sorting by size is hidden.
- Some phone makers hide or rename settings pages. If a page can't be opened, the tool opens the app's App info page instead.
- Apps in a work profile or another user aren't listed.

## Permissions

| Permission | Why |
|---|---|
| `QUERY_ALL_PACKAGES` | See every installed app, not just a few |
| `PACKAGE_USAGE_STATS` (usage access) | Read app storage sizes; allowed by you in Settings, optional |
| `REQUEST_DELETE_PACKAGES` | Ask Android to uninstall an app; Android always asks you to confirm |

## How it works

The list comes from `PackageManager.getInstalledPackages`, loaded off the main thread; icons are drawn on demand and kept in a small in-memory cache. Chips come from the `ApplicationInfo` flags `FLAG_DEBUGGABLE`, `FLAG_SYSTEM` and `FLAG_UPDATED_SYSTEM_APP` and `ApplicationInfo.enabled`. Install source comes from `PackageManager.getInstallSourceInfo` (installing package, else initiating package). Storage comes from `StorageStatsManager.queryStatsForPackage` on the default volume for the current user; data is shown without cache, and total is app plus data. Permissions come from `PackageInfo.requestedPermissions` and `requestedPermissionsFlags`, labelled with `PermissionInfo.loadLabel`, and marked runtime when their protection level is dangerous. Actions are ordinary Settings and `ACTION_DELETE` intents.

## Code

| File | Purpose |
|---|---|
| `apps/AppManager.kt` | Loading apps, filtering and sorting, details, install source, storage, permissions, icons, intents, date and size formatting |
| `apps/AppManagerScreen.kt` | Tool screen: search, filter and sort dropdowns, app list, detail view with storage, permissions and actions |
