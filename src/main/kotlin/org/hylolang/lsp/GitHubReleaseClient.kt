package org.hylolang.lsp

import com.google.gson.JsonParser
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.util.SystemInfo
import com.intellij.util.io.HttpRequests
import com.intellij.util.system.CpuArch

/** A single downloadable file attached to a [HyloRelease]. */
data class HyloAsset(
    val name: String,
    val downloadUrl: String,
    /** Lowercase hex SHA-256 from the GitHub `digest` field, or `null` if absent. */
    val sha256: String?,
)

/** A GitHub release of the Hylo language server. */
data class HyloRelease(
    val tag: String,
    val prerelease: Boolean,
    val assets: List<HyloAsset>,
) {
    /** The asset matching the current OS/architecture, or `null` if none is published for this host. */
    fun assetForHost(): HyloAsset? {
        val expected = GitHubReleaseClient.hostAssetName() ?: return null
        return assets.firstOrNull { it.name.equals(expected, ignoreCase = true) }
    }
}

/**
 * Thin client over the GitHub Releases REST API for `hylo-lang/hylo-language-server`.
 *
 * All calls are blocking network I/O and must be invoked from a background thread (e.g. inside a
 * [com.intellij.openapi.progress.Task.Backgroundable]).
 */
object GitHubReleaseClient {
    private val LOG = logger<GitHubReleaseClient>()

    const val OWNER = "hylo-lang"
    const val REPO = "hylo-language-server"

    private const val API_BASE = "https://api.github.com/repos/$OWNER/$REPO"
    private const val ACCEPT = "application/vnd.github+json"

    /** The release-asset file name expected for the current host, or `null` if unsupported. */
    fun hostAssetName(): String? {
        val os = when {
            SystemInfo.isWindows -> "windows"
            SystemInfo.isMac -> "macos"
            SystemInfo.isLinux -> "linux"
            else -> return null
        }
        val arch = when (CpuArch.CURRENT) {
            CpuArch.ARM64 -> "arm64"
            CpuArch.X86_64 -> "x64"
            else -> return null
        }
        return "hylo-language-server-$os-$arch.tar.zst"
    }

    /** Name of the server executable inside the extracted archive for the current host. */
    fun executableName(): String =
        if (SystemInfo.isWindows) "hylo-language-server.exe" else "hylo-language-server"

    /** The latest stable (non-prerelease, non-draft) release. */
    fun latestStable(): HyloRelease = parseRelease(get("$API_BASE/releases/latest"))

    /** A specific release by tag (e.g. `v0.0.17`). */
    fun releaseByTag(tag: String): HyloRelease = parseRelease(get("$API_BASE/releases/tags/$tag"))

    /** Recent releases, newest first, capped at [limit]. Drafts are skipped. */
    fun listReleases(limit: Int = 30): List<HyloRelease> {
        val json = get("$API_BASE/releases?per_page=$limit")
        return JsonParser.parseString(json).asJsonArray
            .map { it.asJsonObject }
            .filter { !(it.get("draft")?.asBoolean ?: false) }
            .map { parseReleaseObject(it) }
    }

    private fun get(url: String): String =
        HttpRequests.request(url)
            .accept(ACCEPT)
            .productNameAsUserAgent()
            .connectTimeout(15_000)
            .tuner { it.setRequestProperty("X-GitHub-Api-Version", "2022-11-28") }
            .readString()

    private fun parseRelease(json: String): HyloRelease =
        parseReleaseObject(JsonParser.parseString(json).asJsonObject)

    private fun parseReleaseObject(obj: com.google.gson.JsonObject): HyloRelease {
        val assets = obj.getAsJsonArray("assets")?.map { it.asJsonObject }?.map { a ->
            HyloAsset(
                name = a.get("name").asString,
                downloadUrl = a.get("browser_download_url").asString,
                sha256 = a.get("digest")?.takeUnless { it.isJsonNull }?.asString
                    ?.removePrefix("sha256:")?.lowercase(),
            )
        }.orEmpty()
        return HyloRelease(
            tag = obj.get("tag_name").asString,
            prerelease = obj.get("prerelease")?.asBoolean ?: false,
            assets = assets,
        )
    }
}
