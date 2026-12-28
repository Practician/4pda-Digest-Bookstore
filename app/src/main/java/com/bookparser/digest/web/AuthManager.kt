package com.bookparser.digest.web

import android.webkit.CookieManager

class AuthManager {

    private val cookieManager: CookieManager = CookieManager.getInstance()

    fun getCookies(): String {
        return cookieManager.getCookie("https://4pda.to")
            ?: cookieManager.getCookie("https://4pda.to/forum/")
            ?: ""
    }

    /** ID текущего пользователя из кук сессии; null, если сессии нет. */
    fun memberId(cookies: String = getCookies()): String? {
        val value = cookies.split(";").map { it.trim() }
            .find { it.startsWith("member_id=") }
            ?.removePrefix("member_id=")
            ?.trim()
        return value?.takeIf { it.isNotEmpty() && it != "0" && it.all(Char::isDigit) }
    }

    fun hasValidSession(cookies: String): Boolean {
        val passHash = cookies.split(";").map { it.trim() }
            .find { it.startsWith("pass_hash=") }
        return memberId(cookies) != null &&
            passHash != null &&
            passHash != "pass_hash=0" &&
            passHash != "pass_hash="
    }

    fun isLoggedIn(): Boolean = hasValidSession(getCookies())
}
