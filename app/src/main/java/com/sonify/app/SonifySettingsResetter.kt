package com.sonify.app

import android.content.Context
import java.io.File

/**
 * Truly resets ALL application settings across AppSettings AND every auxiliary settings store
 * back to factory defaults, while strictly preserving user data:
 * - Playlists, Liked Songs, Offline Downloads, History, Stats, Notes, Bookmarks, Custom Categories,
 *   and the user's AI API Key / Display Name are 100% preserved.
 */
object SonifySettingsResetter {

    // SharedPreferences file names (without .xml) that contain USER DATA and must NEVER be wiped on reset
    private val PROTECTED_PREF_TOKENS = listOf(
        "sonify_prefs",
        "song_notes",
        "notes_rating",
        "bookmark",
        "custom_categor",
        "offline",
        "playback_disk",
        "session_restore",
        "artist_photo",
        "whats_new",
        "streak",
        "receipt",
        "listening_stats",
        "cover_studio",
        "pro_cover",
        "pinned_tracks",
        "daily_listening"
    )

    // Known external settings store singletons to refresh in-memory after clearing their XML prefs
    private val EXTERNAL_STORE_CLASSES = listOf(
        "com.sonify.app.SonifyPowerPrefsStore",
        "com.sonify.app.NowPlayingVisibilityStore",
        "com.sonify.app.SonifyStabilityStore",
        "com.sonify.app.LowEndDeviceTurboBooster",
        "com.sonify.app.PersonalTasteAiEngine",
        "com.sonify.app.AiSoundLabStore",
        "com.sonify.app.SampleSpeedStore",
        "com.sonify.app.LyricsProviderPrefsStore",
        "com.sonify.app.AiQuotaSaverStore",
        "com.sonify.app.OfficialClipApiStore",
        "com.sonify.app.InnerTubeStreamPrefsStore",
        "com.sonify.app.DeviceInterfaceAdaptationStore",
        "com.sonify.app.WorkoutCommutePrefsStore",
        "com.sonify.app.SmartChargingBatteryGate",
        "com.sonify.app.SonifyAndroidAutoStore",
        "com.sonify.app.SpotifyPremiumExtrasStore",
        "com.sonify.app.SonifyPlusExperiencesStore",
        "com.sonify.app.SonifyUsabilityStore",
        "com.sonify.app.LiquidGlassDesignStore",
        "com.sonify.app.SonifyDailyToolsStore",
        "com.sonify.app.SonifySmartExtrasStore"
    )

    fun resetAllSettingsToDefaults(context: Context, vm: AppViewModel) {
        val appCtx = context.applicationContext
        val cur = vm.uiState.value.settings

        // 1. Reset core AppSettings (preserving API key & Jam display name, as stated in dialog)
        val freshSettings = AppSettings(
            language = cur.language,
            aiProvider = cur.aiProvider,
            aiModelId = cur.aiProvider.defaultModel,
            aiImageModelId = "",
            aiCustomEndpoint = cur.aiCustomEndpoint,
            geminiApiKey = cur.geminiApiKey,
            jamUserDisplayName = cur.jamUserDisplayName
        )

        // 2. Reset AI Music Enhancement fields & last applied download quality inside sonify_prefs
        vm.prefs.edit()
            .putBoolean("ai_music_enhance_enabled", false)
            .putString("ai_music_enhance_mode", AiSoundEnhanceMode.AUTO_GENRE.name)
            .putFloat("ai_music_enhance_strength", 0.65f)
            .putString("last_applied_download_quality", freshSettings.downloadQuality.name)
            .apply()

        vm._uiState.value = vm._uiState.value.copy(
            aiMusicEnhanceEnabled = false,
            aiMusicEnhanceMode = AiSoundEnhanceMode.AUTO_GENRE,
            aiMusicEnhanceStrength = 0.65f,
            activeAiSoundProfile = null,
            lastAppliedDownloadQuality = freshSettings.downloadQuality,
            lyricsFontScale = 1.0f
        )

        // 3. Reset all directly-controlled stores via their exact typed APIs
        runCatching {
            SonifyAudioLabStore.update(appCtx) { SonifyAudioLabPrefs() }
        }
        runCatching {
            AppAutoUpdaterEngine.updatePrefs(appCtx) { AppAutoUpdaterPrefs() }
        }
        runCatching {
            SonifyNotificationsEngine.updatePrefs(appCtx) { SonifyNotificationPrefs() }
        }
        runCatching {
            SampleSpeedStore.resetDefaults(appCtx)
        }
        runCatching {
            AmbientSoundscapeEngine.resetPrefsToDefaults(appCtx)
        }
        runCatching {
            HomeFeedCacheManager.resetPrefsToDefaults(appCtx)
        }
        runCatching {
            SonifyUsabilityStore.resetToDefaults(appCtx)
            LiquidGlassDesignStore.resetToDefaults(appCtx)
        }
        runCatching {
            DeviceAcousticScannerStore.updatePrefs(appCtx) { DeviceAcousticScannerPrefs() }
            DeviceAcousticScannerStore.setScanning(false)
        }
        runCatching {
            DeviceAudioTuningStore.listSavedNamedDeviceProfiles(appCtx).forEach { (key, _) ->
                DeviceAudioTuningStore.deleteSavedProfile(appCtx, key)
            }
        }

        // 4. Clear all auxiliary settings-only SharedPreferences XML files on disk (strictly keeping user data)
        clearAuxiliarySettingsPrefsOnDisk(appCtx)

        // 5. Force in-memory reload on SonifySmartPrefsStore & all external settings singletons
        runCatching { SonifySmartPrefsStore.reloadFromDisk(appCtx) }
        reloadExternalSettingsStores(appCtx)

        // 6. Apply fresh AppSettings + audio engine + pitch + adaptive sound immediately
        vm.updateSettings(freshSettings)
        runCatching { vm.audioEngine.applyAudioLabNow() }
        vm.applyEffectiveAudioSettings()
    }

    private fun clearAuxiliarySettingsPrefsOnDisk(appCtx: Context) {
        runCatching {
            val prefsDir = File(appCtx.applicationInfo.dataDir, "shared_prefs")
            if (!prefsDir.exists() || !prefsDir.isDirectory) return
            val files = prefsDir.listFiles() ?: return
            for (file in files) {
                if (!file.isFile || !file.name.endsWith(".xml", ignoreCase = true)) continue
                val prefName = file.name.removeSuffix(".xml")
                val low = prefName.lowercase()
                val isProtected = PROTECTED_PREF_TOKENS.any { token -> low.contains(token) }
                if (isProtected) continue
                // Skip AndroidX / WebView / Firebase / system internal prefs
                val isSonifySettingPref = low.startsWith("sonify_") ||
                    low.contains("prefs") ||
                    low.contains("settings") ||
                    low.contains("lyrics_prov") ||
                    low.contains("tuning") ||
                    low.contains("sample_speed") ||
                    low.contains("audio_lab") ||
                    low.contains("stability") ||
                    low.contains("turbo") ||
                    low.contains("scanner") ||
                    low.contains("visibility") ||
                    low.contains("quota") ||
                    low.contains("innertube") ||
                    low.contains("taste_ai") ||
                    low.contains("workout")
                if (isSonifySettingPref) {
                    runCatching {
                        appCtx.getSharedPreferences(prefName, Context.MODE_PRIVATE).edit().clear().commit()
                    }
                }
            }
        }
    }

    private fun reloadExternalSettingsStores(appCtx: Context) {
        for (className in EXTERNAL_STORE_CLASSES) {
            runCatching {
                val clazz = Class.forName(className)
                val instance = clazz.getDeclaredField("INSTANCE").get(null) ?: return@runCatching

                // Try explicit reset(Context) or reloadFromDisk(Context) first if present
                val resetMethod = clazz.methods.firstOrNull {
                    (it.name == "reset" || it.name == "resetToDefaults" || it.name == "reloadFromDisk") &&
                        it.parameterTypes.size == 1 &&
                        Context::class.java.isAssignableFrom(it.parameterTypes[0])
                }
                if (resetMethod != null) {
                    resetMethod.invoke(instance, appCtx)
                    return@runCatching
                }

                // Otherwise reset any cached `loaded` flag and call ensureLoaded(Context)
                for (field in clazz.declaredFields) {
                    if (field.type == Boolean::class.javaPrimitiveType &&
                        (field.name.equals("loaded", ignoreCase = true) || field.name.equals("isLoaded", ignoreCase = true))
                    ) {
                        field.isAccessible = true
                        field.setBoolean(instance, false)
                    }
                }
                val ensureMethod = clazz.methods.firstOrNull {
                    it.name == "ensureLoaded" &&
                        it.parameterTypes.size == 1 &&
                        Context::class.java.isAssignableFrom(it.parameterTypes[0])
                }
                ensureMethod?.invoke(instance, appCtx)
            }
        }
    }
}
