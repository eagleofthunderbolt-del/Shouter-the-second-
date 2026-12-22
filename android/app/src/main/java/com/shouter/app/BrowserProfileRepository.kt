package com.shouter.app

import android.content.Context
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.util.UUID

internal data class BrowserProfile(
    val id: String,
    val label: String,
    val lastUrl: String
)

/**
 * Stores Shouter's profile metadata. Website data itself belongs to the
 * corresponding AndroidX WebKit Profile, never to the default WebView profile.
 */
internal object BrowserProfileRepository {
    private const val PREFS = "shouter_browser_profiles"
    private const val IDS_KEY = "profile_ids"
    private const val LABEL_PREFIX = "label_"
    private const val URL_PREFIX = "url_"

    fun supportsIsolatedProfiles(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    fun profiles(context: Context): List<BrowserProfile> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return readIds(prefs).mapNotNull { id ->
            val label = prefs.getString(LABEL_PREFIX + id, null) ?: return@mapNotNull null
            BrowserProfile(id, label, prefs.getString(URL_PREFIX + id, "").orEmpty())
        }
    }

    fun find(context: Context, id: String): BrowserProfile? =
        profiles(context).firstOrNull { it.id == id }

    fun create(context: Context): BrowserProfile {
        check(supportsIsolatedProfiles()) {
            "This Android System WebView does not support isolated browser profiles. Update Android System WebView and try again."
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = readIds(prefs).toMutableList()
        val id = UUID.randomUUID().toString()
        val profile = BrowserProfile(id, "Browser ${ids.size + 1}", "")
        ids.add(id)
        prefs.edit()
            .putString(IDS_KEY, ids.joinToString(","))
            .putString(LABEL_PREFIX + id, profile.label)
            .putString(URL_PREFIX + id, "")
            .apply()
        return profile
    }

    fun rename(context: Context, id: String, label: String) {
        val cleaned = label.trim().take(40)
        require(cleaned.isNotEmpty()) { "Browser name cannot be empty." }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(LABEL_PREFIX + id, cleaned).apply()
    }

    fun saveLastUrl(context: Context, id: String, url: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(URL_PREFIX + id, url.take(4096)).apply()
    }

    /**
     * Deletes WebKit's isolated data only after the WebView has been destroyed.
     * If WebKit still considers the profile live, the caller keeps the metadata.
     */
    fun delete(context: Context, id: String) {
        check(supportsIsolatedProfiles()) { "Isolated WebView profiles are unavailable." }
        ProfileStore.getInstance().deleteProfile(profileName(id))
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = readIds(prefs).filterNot { it == id }
        prefs.edit()
            .putString(IDS_KEY, ids.joinToString(","))
            .remove(LABEL_PREFIX + id)
            .remove(URL_PREFIX + id)
            .apply()
    }

    fun profileName(id: String): String = "shouter-$id"

    private fun readIds(prefs: android.content.SharedPreferences): List<String> =
        prefs.getString(IDS_KEY, "").orEmpty()
            .split(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
}
