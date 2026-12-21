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
    private val versionPattern = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$")

    private data class ParsedVersion(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val isPrerelease: Boolean
    )

    fun isNewerVersion(candidate: String, installed: String): Boolean {
        val candidateVersion = parseVersion(candidate) ?: return false
        val installedVersion = parseVersion(installed) ?: return false
        val numericComparison = compareNumeric(candidateVersion, installedVersion)
        if (numericComparison != 0) return numericComparison > 0
        // A stable release outranks a development/pre-release build with the same numbers.
        return installedVersion.isPrerelease && !candidateVersion.isPrerelease
    }

    private fun parseVersion(value: String): ParsedVersion? {
        val match = versionPattern.matchEntire(value.trim()) ?: return null
        return ParsedVersion(
            major = match.groupValues[1].toIntOrNull() ?: return null,
            minor = match.groupValues[2].toIntOrNull() ?: return null,
            patch = match.groupValues[3].toIntOrNull() ?: return null,
            isPrerelease = match.groupValues[4].isNotEmpty()
        )
    }

    private fun compareNumeric(left: ParsedVersion, right: ParsedVersion): Int {
        val major = left.major.compareTo(right.major)
        if (major != 0) return major
        val minor = left.minor.compareTo(right.minor)
        if (minor != 0) return minor
        return left.patch.compareTo(right.patch)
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
        val numeric = compareNumeric(a, b)
        if (numeric != 0) return numeric
        return when {
            a.isPrerelease && !b.isPrerelease -> -1
            !a.isPrerelease && b.isPrerelease -> 1
            else -> 0
        }
    }
}
