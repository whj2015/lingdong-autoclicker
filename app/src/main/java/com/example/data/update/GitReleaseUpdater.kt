package com.example.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

enum class GitProvider(val label: String) {
    GITHUB("GitHub"),
    GITEE("Gitee")
}

data class GitRepoSpec(
    val provider: GitProvider,
    val owner: String,
    val repo: String
) {
    val normalizedInput: String
        get() = when (provider) {
            GitProvider.GITHUB -> "$owner/$repo"
            GitProvider.GITEE -> "https://gitee.com/$owner/$repo"
        }

    val apiLatestReleaseUrl: String
        get() = when (provider) {
            GitProvider.GITHUB -> "https://api.github.com/repos/$owner/$repo/releases/latest"
            GitProvider.GITEE -> "https://gitee.com/api/v5/repos/$owner/$repo/releases/latest"
        }

    val releasesPageUrl: String
        get() = when (provider) {
            GitProvider.GITHUB -> "https://github.com/$owner/$repo/releases"
            GitProvider.GITEE -> "https://gitee.com/$owner/$repo/releases"
        }
}

data class GitReleaseInfo(
    val provider: GitProvider,
    val tagName: String,
    val releaseName: String,
    val body: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long,
    val publishedAt: String
)

sealed interface UpdateCheckResult {
    data object Idle : UpdateCheckResult
    data object Checking : UpdateCheckResult
    data class UpdateAvailable(
        val release: GitReleaseInfo,
        val currentVersion: String
    ) : UpdateCheckResult

    data class UpToDate(
        val release: GitReleaseInfo?,
        val currentVersion: String
    ) : UpdateCheckResult

    data class Failure(
        val code: String,
        val message: String,
        val suggestion: String
    ) : UpdateCheckResult
}

object GitReleaseUpdater {
    const val DEFAULT_REPO_SLUG = "whj2015/lingdong-autoclicker"
    private val VALID_SEGMENT = Regex("^[A-Za-z0-9._-]+$")

    fun parseRepoInput(raw: String): GitRepoSpec? {
        val trimmed = raw.trim().removeSuffix("/")
        if (trimmed.isEmpty()) return null

        val lower = trimmed.lowercase(Locale.US)
        val provider = when {
            lower.contains("gitee.com") -> GitProvider.GITEE
            else -> GitProvider.GITHUB
        }

        val cleanedPath = trimmed
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("github.com/")
            .removePrefix("www.github.com/")
            .removePrefix("gitee.com/")
            .removePrefix("www.gitee.com/")
            .trim('/')

        val segments = cleanedPath.split('/').filter { it.isNotBlank() }
        if (segments.size < 2) return null

        val owner = segments[0].trim()
        val repo = segments[1].removeSuffix(".git").trim()
        if (!VALID_SEGMENT.matches(owner) || !VALID_SEGMENT.matches(repo)) {
            return null
        }
        return GitRepoSpec(provider = provider, owner = owner, repo = repo)
    }

    suspend fun fetchLatestRelease(
        rawRepo: String,
        currentVersionName: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val spec = parseRepoInput(rawRepo)
            ?: return@withContext UpdateCheckResult.Failure(
                code = "ERR_INVALID_GIT_REPO",
                message = "Git 仓库地址格式无效",
                suggestion = "请输入 owner/repo 或完整的 GitHub / Gitee 仓库链接（例如：user/lingdong-clicker）。"
            )

        var conn: HttpURLConnection? = null
        try {
            val url = URL(spec.apiLatestReleaseUrl)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty(
                    "Accept",
                    if (spec.provider == GitProvider.GITHUB) "application/vnd.github+json" else "application/json"
                )
                setRequestProperty("User-Agent", "LingdongAutoClicker/$currentVersionName")
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val payload = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            when {
                code == HttpURLConnection.HTTP_NOT_FOUND -> {
                    return@withContext UpdateCheckResult.Failure(
                        code = "ERR_RELEASE_NOT_FOUND",
                        message = "未找到仓库或尚未发布正式 Release",
                        suggestion = "请确认 ${spec.provider.label} 仓库「${spec.owner}/${spec.repo}」为公开仓库且已在 Releases 中发布版本。"
                    )
                }
                code == HttpURLConnection.HTTP_FORBIDDEN || code == 429 -> {
                    return@withContext UpdateCheckResult.Failure(
                        code = "ERR_GIT_RATE_LIMIT",
                        message = "${spec.provider.label} API 请求次数暂时受限 ($code)",
                        suggestion = "请稍后再试，或点击链接直接前往浏览器查看 Releases 页面。"
                    )
                }
                code !in 200..299 -> {
                    return@withContext UpdateCheckResult.Failure(
                        code = "ERR_GIT_HTTP_$code",
                        message = "拉取 Git Release 失败 (HTTP $code)",
                        suggestion = "请检查网络连接或仓库地址是否正确。"
                    )
                }
            }

            val json = JSONObject(payload)
            val tagName = json.optString("tag_name").trim()
            if (tagName.isEmpty()) {
                return@withContext UpdateCheckResult.Failure(
                    code = "ERR_EMPTY_RELEASE_TAG",
                    message = "云端 Release 缺少版本号标签 (tag_name)",
                    suggestion = "请在 Git Releases 中使用如 v3.1.0 的版本标签发布新版本。"
                )
            }

            val releaseName = json.optString("name").trim().ifEmpty { tagName }
            val body = json.optString("body").trim().ifEmpty { "暂无更新说明" }
            val htmlUrl = json.optString("html_url").trim().ifEmpty {
                when (spec.provider) {
                    GitProvider.GITHUB -> "https://github.com/${spec.owner}/${spec.repo}/releases/tag/$tagName"
                    GitProvider.GITEE -> "https://gitee.com/${spec.owner}/${spec.repo}/releases/tag/$tagName"
                }
            }
            val publishedAt = json.optString("published_at").ifEmpty { json.optString("created_at") }

            val (apkUrl, apkName, apkSize) = extractApkAsset(json.optJSONArray("assets"))

            val release = GitReleaseInfo(
                provider = spec.provider,
                tagName = tagName,
                releaseName = releaseName,
                body = body,
                htmlUrl = htmlUrl,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
                apkSizeBytes = apkSize,
                publishedAt = publishedAt
            )

            if (isRemoteNewer(remoteTag = tagName, currentVersion = currentVersionName)) {
                UpdateCheckResult.UpdateAvailable(release = release, currentVersion = currentVersionName)
            } else {
                UpdateCheckResult.UpToDate(release = release, currentVersion = currentVersionName)
            }
        } catch (e: Exception) {
            UpdateCheckResult.Failure(
                code = "ERR_UPDATE_NETWORK",
                message = "检查更新失败：${e.localizedMessage ?: "无法连接云端仓库"}",
                suggestion = "请检查设备网络状态；如使用 GitHub 访问较慢，可改填 Gitee 镜像仓库地址。"
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun extractApkAsset(assets: JSONArray?): Triple<String?, String?, Long> {
        if (assets == null || assets.length() == 0) return Triple(null, null, 0L)
        var fallbackUrl: String? = null
        var fallbackName: String? = null
        var fallbackSize = 0L

        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            val url = item.optString("browser_download_url").trim()
            val size = item.optLong("size", 0L)
            if (url.isNotEmpty() && name.lowercase(Locale.US).endsWith(".apk")) {
                return Triple(url, name, size)
            }
            if (fallbackUrl == null && url.isNotEmpty()) {
                fallbackUrl = url
                fallbackName = name.ifEmpty { null }
                fallbackSize = size
            }
        }
        return Triple(fallbackUrl, fallbackName, fallbackSize)
    }

    fun isRemoteNewer(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = extractNumericParts(remoteTag)
        val currentParts = extractNumericParts(currentVersion)
        if (remoteParts.isEmpty() || currentParts.isEmpty()) {
            val cleanRemote = remoteTag.trim().removePrefix("v").removePrefix("V")
            val cleanLocal = currentVersion.trim().removePrefix("v").removePrefix("V")
            return cleanRemote.isNotEmpty() && cleanRemote != cleanLocal
        }
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = currentParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun extractNumericParts(version: String): List<Int> {
        val cleaned = version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        return cleaned.split('.')
            .mapNotNull { part -> part.filter { it.isDigit() }.toIntOrNull() }
    }
}
