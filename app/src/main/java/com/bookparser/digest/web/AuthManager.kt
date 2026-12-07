package com.bookparser.digest.web

import android.webkit.CookieManager

class AuthManager {

    private val cookieManager: CookieManager = CookieManager.getInstance()

    fun getCookies(): String {
        return cookieManager.getCookie("https://4pda.to")
            ?: cookieManager.getCookie("https://4pda.to/forum/")
            ?: ""
    }

    fun hasValidSession(cookies: String): Boolean {
        val parts = cookies.split(";").map { it.trim() }
        val memberCookie = parts.find { it.startsWith("member_id=") }
        val passHash = parts.find { it.startsWith("pass_hash=") }
        return memberCookie != null &&
            memberCookie != "member_id=0" &&
            memberCookie != "member_id=" &&
            passHash != null &&
            passHash != "pass_hash=0" &&
            passHash != "pass_hash="
    }

    fun isLoggedIn(): Boolean = hasValidSession(getCookies())
}
