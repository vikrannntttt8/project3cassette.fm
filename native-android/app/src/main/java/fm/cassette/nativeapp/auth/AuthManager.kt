package fm.cassette.nativeapp.auth

import android.content.Context
import android.webkit.CookieManager
import fm.cassette.nativeapp.data.UserProfile
import java.security.MessageDigest

class AuthManager(context: Context) {
    private val prefs = context.getSharedPreferences("cassette_yt_auth", Context.MODE_PRIVATE)

    var cookie: String?
        get() = prefs.getString("cookie", null)
        set(value) {
            if (value.isNullOrBlank()) prefs.edit().remove("cookie").apply()
            else prefs.edit().putString("cookie", value).apply()
        }

    var userProfile: UserProfile?
        get() {
            val name = prefs.getString("user_name", null) ?: return null
            return UserProfile(
                name = name,
                handle = prefs.getString("user_handle", "@youtubemusic") ?: "@youtubemusic",
                avatarUrl = prefs.getString("user_avatar", null),
                isLoggedIn = !cookie.isNullOrBlank()
            )
        }
        set(value) {
            if (value == null) {
                prefs.edit().remove("user_name").remove("user_handle").remove("user_avatar").apply()
            } else {
                prefs.edit()
                    .putString("user_name", value.name)
                    .putString("user_handle", value.handle)
                    .putString("user_avatar", value.avatarUrl)
                    .apply()
            }
        }

    fun isLoggedIn(): Boolean {
        val c = cookie ?: return false
        return c.contains("SAPISID") || c.contains("__Secure-3PAPISID") || c.contains("SID=")
    }

    fun extractSapisid(): String? {
        val c = cookie ?: return null
        val parts = c.split(";")
        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.startsWith("SAPISID=")) return trimmed.removePrefix("SAPISID=")
            if (trimmed.startsWith("__Secure-3PAPISID=")) return trimmed.removePrefix("__Secure-3PAPISID=")
        }
        return null
    }

    fun buildSapisidHash(origin: String = "https://music.youtube.com"): String? {
        val sapisid = extractSapisid() ?: return null
        val ts = System.currentTimeMillis() / 1000L
        val input = "$ts $sapisid $origin"
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${ts}_$hex"
    }

    fun logout() {
        cookie = null
        userProfile = null
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
    }
}
