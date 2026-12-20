#!/usr/bin/env python3
"""Static contract checks for Android integration paths unavailable to JVM tests."""
from pathlib import Path

source = Path("apps/android/app/src/main/java/com/trend2/app/MainActivity.kt").read_text(encoding="utf-8")
updater = Path("apps/android/app/src/main/java/com/trend2/app/AppUpdater.kt").read_text(encoding="utf-8")
manifest = Path("apps/android/app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
build = Path("apps/android/app/build.gradle.kts").read_text(encoding="utf-8")
wrangler = Path("apps/worker/wrangler.toml").read_text(encoding="utf-8")
checks = {
    "remote_settings_are_parsed_without_local_override": "profileFromJson(array.getJSONObject(i), null)" in source,
    "local_settings_only_win_when_explicitly_pending": 'getBoolean("${serverProfile.id}.pendingSync", false)' in source,
    "pending_local_values_are_the_only_values_uploaded": 'serverProfile.copy(settingsJson = localJson)' in source,
    "api_redirects_are_disabled": "instanceFollowRedirects = false" in source and "API_REDIRECT_BLOCKED" in source,
    "api_origin_must_be_https_root_without_query": "uri.scheme == \"https\"" in source and "uri.query == null" in source,
    "native_back_returns_to_previous_web_page": "BackHandler(enabled = webView?.canGoBack() == true)" in source,
    "renderer_death_recreates_the_webview": "onRenderProcessGone" in source and "webViewGeneration += 1" in source and "key(webViewGeneration)" in source,
    "safe_browsing_enabled": "settings.safeBrowsingEnabled = true" in source,
    "no_javascript_native_bridge": "addJavascriptInterface" not in source,
    "offline_edits_keep_original_base_version": '"${store.id}.pendingBaseVersion"' in source and 'if (!prefs.contains("${store.id}.pendingBaseVersion"))' in source,
    "stale_or_unknown_base_version_becomes_conflict": "!baseVersionKnown || baseVersion != serverProfile.settingsVersion" in source,
    "conflict_does_not_auto_overwrite_server": "conflicts += serverProfile.id" in source and "updateRemoteStoreSettings(base, token, localProfile)" in source,
    "explicit_use_server_resolution_exists": "onUseServer" in source and "saveStoreProfile(context, latest, pendingSync = false)" in source,
    "explicit_force_local_resolution_fetches_latest_version": "onForceLocal" in source and "latest.copy(settingsJson = localCopy.settingsJson)" in source,
    "conflict_state_is_visible_to_user": "تعارض في إصدار الإعدادات" in source and "لم نكتب فوق أي نسخة" in source,
    "app_update_checks_server_manifest": '"/app-updates/android/stable"' in updater and "AppUpdater.check" in source,
    "app_update_requires_same_package": 'manifest.packageName == installedPackage' in updater,
    "app_update_requires_monotonic_version": 'manifest.versionCode > installedVersionCode' in updater,
    "app_update_requires_sha256": 'UPDATE_SHA256_INVALID' in updater and 'UPDATE_SHA256_MISMATCH' in updater,
    "app_update_verifies_apk_package_and_version_before_install": 'getPackageArchiveInfo' in updater and 'UPDATE_APK_PACKAGE_MISMATCH' in updater and 'UPDATE_APK_VERSION_MISMATCH' in updater,
    "app_update_download_is_https_only": 'uri.scheme == "https"' in updater and 'UPDATE_URL_MUST_BE_HTTPS' in updater,
    "app_update_redirects_are_bounded": 'redirects++ < 4' in updater and 'instanceFollowRedirects = false' in updater,
    "app_update_uses_android_package_installer": 'Intent.ACTION_VIEW' in updater and 'application/vnd.android.package-archive' in updater,
    "app_update_uses_file_provider": 'FileProvider.getUriForFile' in updater and 'androidx.core.content.FileProvider' in manifest,
    "app_update_install_permission_is_declared": 'REQUEST_INSTALL_PACKAGES' in manifest,
    "app_update_preserves_application_id": 'applicationId = "com.trend2.app"' in build,
    "app_update_increments_version_code_by_release_input": 'APP_VERSION_CODE' in build and 'APP_VERSION_NAME' in build,
    "app_update_route_runs_before_static_asset_fallback": '"/app-updates/*"' in wrangler and 'run_worker_first' in wrangler,
}
failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(f"{'PASS' if ok else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"ANDROID_STATIC_CONTRACT_FAIL: {', '.join(failed)}")
print(f"ANDROID_STATIC_CONTRACT_PASS: {len(checks)}/{len(checks)}")
