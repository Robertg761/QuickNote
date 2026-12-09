package com.quicknote.app.update

import com.quicknote.app.BuildConfig
import org.json.JSONObject

/**
 * One QuickNote release on GitHub. Releases are tagged `v<versionName>` (for example `v1.3`) and carry
 * one APK asset named `QuickNote-<versionName>.apk`. GitHub supplies its size and SHA-256 digest.
 */
data class ReleaseInfo(val version: String, val url: String, val size: Long, val sha256: String, val notes: String) {
    fun json(): String = JSONObject().put("version", version).put("url", url).put("size", size)
        .put("sha256", sha256).put("notes", notes).toString()

    companion object {
        /** The public repo whose GitHub Releases hold QuickNote APKs. Set in app/build.gradle.kts. */
        val REPO: String get() = BuildConfig.UPDATE_REPO
        val API: String get() = "https://api.github.com/repos/$REPO/releases/latest"

        /** "1.2", "v1.2" or "1.2.3" become [1, 2, 0] / [1, 2, 3]. Anything else is not a release version. */
        fun versionParts(value: String): List<Int>? {
            if (!Regex("v?[0-9]+\\.[0-9]+(\\.[0-9]+)?").matches(value)) return null
            val parts = value.removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }
            return if (parts.size == 2) parts + 0 else parts
        }

        fun newer(candidate: String, current: String): Boolean {
            val a = versionParts(candidate) ?: return false
            val b = versionParts(current) ?: return false
            for (i in 0..2) if (a[i] != b[i]) return a[i] > b[i]
            return false
        }

        fun expectedUrl(version: String) = "https://github.com/$REPO/releases/download/v$version/QuickNote-$version.apk"

        fun stored(text: String): ReleaseInfo {
            val o = JSONObject(text)
            return ReleaseInfo(o.getString("version"), o.getString("url"), o.getLong("size"), o.getString("sha256"), o.optString("notes"))
                .also { validate(it) }
        }

        fun validate(info: ReleaseInfo) {
            require(versionParts(info.version) != null) { "Invalid release version" }
            require(info.url == expectedUrl(info.version)) { "Invalid release URL" }
            require(info.size in 1..100_000_000) { "Invalid APK size" }
            require(Regex("[a-f0-9]{64}").matches(info.sha256)) { "Release has no valid checksum" }
        }

        /** Reads GitHub's "latest release" JSON. Returns null when it is not newer than [current]. */
        fun parse(text: String, current: String): ReleaseInfo? {
            val o = JSONObject(text)
            if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
            val tag = o.getString("tag_name")
            if (!newer(tag, current)) return null
            val version = tag.removePrefix("v")
            require(tag == "v$version") { "Invalid release tag" }
            val assets = o.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .singleOrNull { it.optString("name") == "QuickNote-$version.apk" } ?: error("Release APK unavailable")
            val digest = apk.optString("digest")
            require(digest.startsWith("sha256:")) { "Release checksum unavailable" }
            return ReleaseInfo(version, apk.getString("browser_download_url"), apk.getLong("size"),
                digest.removePrefix("sha256:"), o.optString("body").take(12000)).also { validate(it) }
        }
    }
}
