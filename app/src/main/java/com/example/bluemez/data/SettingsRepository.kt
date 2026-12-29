package com.example.bluemez.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.blueMezDataStore: DataStore<Preferences> by preferencesDataStore(name = "bluemez_settings")

enum class LanguagePreference(val label: String) {
    SYSTEM("System Default"),
    ENGLISH("English"),
    MALAYALAM("മലയാളം (Malayalam)")
}

data class ChatWallpaperConfig(
    val presetId: String = "obsidian",
    val customImagePath: String? = null,
    val dimAlpha: Float = 0.45f
)

data class BlueMezSettings(
    val displayName: String = Build.MODEL.ifBlank { "BlueMez Node" },
    val themePreference: ThemePreference = ThemePreference.DARK,
    val languagePreference: LanguagePreference = LanguagePreference.SYSTEM,
    val relayEnabled: Boolean = true,
    val maxHopCount: Int = 5,
    val maxConnections: Int = 4,
    val relayStorageLimitMb: Int = 100,
    val maxImageSizeMb: Int = 25,
    val maxVideoSizeMb: Int = 100,
    val maxDocumentSizeMb: Int = 50,
    val autoReconnect: Boolean = true,
    val readReceiptsEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val requirePeerApproval: Boolean = true,
    val selfAvatarPath: String? = null,
    val selfAvatarUpdatedAt: Long = 0L,
    val peerAvatarPaths: Map<String, String> = emptyMap(),
    val chatWallpapers: Map<String, ChatWallpaperConfig> = emptyMap()
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val THEME = stringPreferencesKey("theme_preference")
        val LANGUAGE = stringPreferencesKey("language_preference")
        val RELAY_ENABLED = booleanPreferencesKey("relay_enabled")
        val MAX_HOPS = intPreferencesKey("max_hop_count")
        val MAX_CONNECTIONS = intPreferencesKey("max_connections")
        val RELAY_STORAGE_MB = intPreferencesKey("relay_storage_limit_mb")
        val MAX_IMAGE_MB = intPreferencesKey("max_image_mb")
        val MAX_VIDEO_MB = intPreferencesKey("max_video_mb")
        val MAX_DOC_MB = intPreferencesKey("max_doc_mb")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val READ_RECEIPTS = booleanPreferencesKey("read_receipts")
        val NOTIFICATIONS = booleanPreferencesKey("notifications")
        val REQUIRE_APPROVAL = booleanPreferencesKey("require_peer_approval")
        val SELF_AVATAR_PATH = stringPreferencesKey("self_avatar_path")
        val SELF_AVATAR_UPDATED_AT = stringPreferencesKey("self_avatar_updated_at")
        val PEER_AVATARS_JSON = stringPreferencesKey("peer_avatars_json")
        val CHAT_WALLPAPERS_JSON = stringPreferencesKey("chat_wallpapers_json")
    }

    val settingsFlow: Flow<BlueMezSettings> = context.blueMezDataStore.data.map { prefs ->
        BlueMezSettings(
            displayName = prefs[Keys.DISPLAY_NAME] ?: Build.MODEL.ifBlank { "BlueMez Node" },
            themePreference = prefs[Keys.THEME]?.let { runCatching { ThemePreference.valueOf(it) }.getOrNull() }
                ?: ThemePreference.DARK,
            languagePreference = prefs[Keys.LANGUAGE]?.let { runCatching { LanguagePreference.valueOf(it) }.getOrNull() }
                ?: LanguagePreference.SYSTEM,
            relayEnabled = prefs[Keys.RELAY_ENABLED] ?: true,
            maxHopCount = (prefs[Keys.MAX_HOPS] ?: 5).coerceIn(1, 8),
            maxConnections = (prefs[Keys.MAX_CONNECTIONS] ?: 4).coerceIn(1, 7),
            relayStorageLimitMb = (prefs[Keys.RELAY_STORAGE_MB] ?: 100).coerceIn(10, 1024),
            maxImageSizeMb = (prefs[Keys.MAX_IMAGE_MB] ?: 25).coerceIn(1, 100),
            maxVideoSizeMb = (prefs[Keys.MAX_VIDEO_MB] ?: 100).coerceIn(5, 500),
            maxDocumentSizeMb = (prefs[Keys.MAX_DOC_MB] ?: 50).coerceIn(1, 250),
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
            readReceiptsEnabled = prefs[Keys.READ_RECEIPTS] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true,
            requirePeerApproval = prefs[Keys.REQUIRE_APPROVAL] ?: true,
            selfAvatarPath = prefs[Keys.SELF_AVATAR_PATH]?.takeIf { it.isNotBlank() },
            selfAvatarUpdatedAt = prefs[Keys.SELF_AVATAR_UPDATED_AT]?.toLongOrNull() ?: 0L,
            peerAvatarPaths = decodeStringMap(prefs[Keys.PEER_AVATARS_JSON]),
            chatWallpapers = decodeWallpapers(prefs[Keys.CHAT_WALLPAPERS_JSON])
        )
    }

    suspend fun getCurrent(): BlueMezSettings = settingsFlow.first()

    suspend fun updateDisplayName(name: String) {
        context.blueMezDataStore.edit { it[Keys.DISPLAY_NAME] = name.trim().take(40).ifEmpty { "BlueMez Node" } }
    }

    suspend fun updateTheme(theme: ThemePreference) {
        context.blueMezDataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun updateLanguage(language: LanguagePreference) {
        context.blueMezDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun updateRelayEnabled(enabled: Boolean) {
        context.blueMezDataStore.edit { it[Keys.RELAY_ENABLED] = enabled }
    }

    suspend fun updateMaxHopCount(hops: Int) {
        context.blueMezDataStore.edit { it[Keys.MAX_HOPS] = hops.coerceIn(1, 8) }
    }

    suspend fun updateMaxConnections(count: Int) {
        context.blueMezDataStore.edit { it[Keys.MAX_CONNECTIONS] = count.coerceIn(1, 7) }
    }

    suspend fun updateRelayStorageLimitMb(mb: Int) {
        context.blueMezDataStore.edit { it[Keys.RELAY_STORAGE_MB] = mb.coerceIn(10, 1024) }
    }

    suspend fun updateFileLimits(imageMb: Int, videoMb: Int, docMb: Int) {
        context.blueMezDataStore.edit {
            it[Keys.MAX_IMAGE_MB] = imageMb.coerceIn(1, 100)
            it[Keys.MAX_VIDEO_MB] = videoMb.coerceIn(5, 500)
            it[Keys.MAX_DOC_MB] = docMb.coerceIn(1, 250)
        }
    }

    suspend fun updateAutoReconnect(enabled: Boolean) {
        context.blueMezDataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun updateReadReceipts(enabled: Boolean) {
        context.blueMezDataStore.edit { it[Keys.READ_RECEIPTS] = enabled }
    }

    suspend fun updateNotifications(enabled: Boolean) {
        context.blueMezDataStore.edit { it[Keys.NOTIFICATIONS] = enabled }
    }

    suspend fun updateRequireApproval(enabled: Boolean) {
        context.blueMezDataStore.edit { it[Keys.REQUIRE_APPROVAL] = enabled }
    }

    suspend fun updateSelfAvatar(path: String?, updatedAt: Long = System.currentTimeMillis()) {
        context.blueMezDataStore.edit {
            if (path.isNullOrBlank()) {
                it.remove(Keys.SELF_AVATAR_PATH)
            } else {
                it[Keys.SELF_AVATAR_PATH] = path
            }
            it[Keys.SELF_AVATAR_UPDATED_AT] = updatedAt.toString()
        }
    }

    suspend fun updatePeerAvatar(peerId: String, path: String?) {
        context.blueMezDataStore.edit { prefs ->
            val current = decodeStringMap(prefs[Keys.PEER_AVATARS_JSON]).toMutableMap()
            if (path.isNullOrBlank()) current.remove(peerId) else current[peerId] = path
            prefs[Keys.PEER_AVATARS_JSON] = encodeStringMap(current)
        }
    }

    suspend fun updateChatWallpaper(peerId: String, config: ChatWallpaperConfig?) {
        context.blueMezDataStore.edit { prefs ->
            val current = decodeWallpapers(prefs[Keys.CHAT_WALLPAPERS_JSON]).toMutableMap()
            if (config == null || (config.presetId == "obsidian" && config.customImagePath.isNullOrBlank())) {
                current.remove(peerId)
            } else {
                current[peerId] = config
            }
            prefs[Keys.CHAT_WALLPAPERS_JSON] = encodeWallpapers(current)
        }
    }

    suspend fun resetAll() {
        context.blueMezDataStore.edit { it.clear() }
    }

    private fun encodeStringMap(map: Map<String, String>): String {
        val json = org.json.JSONObject()
        map.forEach { (k, v) -> json.put(k, v) }
        return json.toString()
    }

    private fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val json = org.json.JSONObject(raw)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = json.optString(k)
                    if (v.isNotBlank()) put(k, v)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeWallpapers(map: Map<String, ChatWallpaperConfig>): String {
        val json = org.json.JSONObject()
        map.forEach { (peerId, cfg) ->
            val obj = org.json.JSONObject().apply {
                put("presetId", cfg.presetId)
                put("customImagePath", cfg.customImagePath.orEmpty())
                put("dimAlpha", cfg.dimAlpha.toDouble())
            }
            json.put(peerId, obj)
        }
        return json.toString()
    }

    private fun decodeWallpapers(raw: String?): Map<String, ChatWallpaperConfig> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val json = org.json.JSONObject(raw)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val obj = json.optJSONObject(k) ?: continue
                    put(
                        k,
                        ChatWallpaperConfig(
                            presetId = obj.optString("presetId", "obsidian"),
                            customImagePath = obj.optString("customImagePath").ifBlank { null },
                            dimAlpha = obj.optDouble("dimAlpha", 0.45).toFloat().coerceIn(0.15f, 0.85f)
                        )
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }
}
