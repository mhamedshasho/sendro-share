package com.sendro.share

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val tag: String,
    val version: String,
    val releaseName: String,
    val releaseUrl: String
)

object AppUpdateChecker {
    private const val RELEASES_API = "https://api.github.com/repos/mhamedshasho/sendro-share/releases?per_page=30"
    private val versionPattern = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:[-+].*)?$")

    fun isNewerVersion(candidate: String, installed: String): Boolean {
        val candidateParts = parseVersion(candidate) ?: return false
        val installedParts = parseVersion(installed) ?: return false
        for (index in 0..2) {
            if (candidateParts[index] != installedParts[index]) {
                return candidateParts[index] > installedParts[index]
            }
        }
        return false
    }

    private fun parseVersion(value: String): List<Int>? {
        val match = versionPattern.matchEntire(value.trim()) ?: return null
        return (1..3).map { match.groupValues[it].toIntOrNull() ?: return null }
    }

    fun fetchLatestRelease(): AppUpdateInfo? {
        val connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SENDRO-Android-Update-Checker")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val releases = JSONArray(body)
            val candidates = mutableListOf<AppUpdateInfo>()
            for (index in 0 until releases.length()) {
                val release = releases.optJSONObject(index) ?: continue
                if (release.optBoolean("draft", true) || release.optBoolean("prerelease", false)) continue
                val tag = release.optString("tag_name")
                val version = tag.removePrefix("v")
                if (parseVersion(version) == null) continue
                val url = release.optString("html_url")
                if (!url.startsWith("https://github.com/mhamedshasho/sendro-share/releases/")) continue
                candidates += AppUpdateInfo(
                    tag = tag,
                    version = version,
                    releaseName = release.optString("name").takeIf { it.isNotBlank() } ?: "SENDRO $version",
                    releaseUrl = url
                )
            }
            return candidates.maxWithOrNull { left, right ->
                compareVersions(left.version, right.version)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun compareVersions(left: String, right: String): Int {
        val a = parseVersion(left) ?: return -1
        val b = parseVersion(right) ?: return 1
        for (index in 0..2) {
            val comparison = a[index].compareTo(b[index])
            if (comparison != 0) return comparison
        }
        return 0
    }
}
