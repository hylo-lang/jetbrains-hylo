package org.hylolang.lsp

import com.github.luben.zstd.ZstdInputStream
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.util.io.NioFiles
import com.intellij.util.io.Decompressor
import com.intellij.util.io.HttpRequests
import java.io.BufferedInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest

/** Raised when the language server cannot be downloaded, verified, or located. */
class HyloLspException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Resolves and installs the Hylo language-server binary.
 *
 * This is the single source of truth for "which executable should the LSP run". Downloads are
 * extracted whole (the executable depends on a sibling `Hylo_StandardLibrary.resources/` directory
 * shipped in the same archive) under the IDE system path, one folder per release tag.
 */
@Service(Service.Level.APP)
class HyloLspInstaller {
    private val LOG = logger<HyloLspInstaller>()

    /** Root for downloaded releases: `<system>/hylo-language-server/<tag>/`. */
    private fun installDir(tag: String): Path =
        Path.of(PathManager.getSystemPath(), "hylo-language-server", sanitizeTag(tag))

    /**
     * The executable to launch given the current settings, or `null` if nothing usable is present
     * yet (e.g. first run, or a manual folder that doesn't contain the binary).
     */
    fun resolveBinary(): Path? {
        val settings = HyloLspSettings.getInstance()
        return when (settings.mode) {
            HyloLspSourceMode.MANUAL -> {
                val folder = settings.manualPath?.takeIf { it.isNotBlank() } ?: return null
                findExecutableIn(Path.of(folder))
            }
            else -> {
                val path = settings.installedBinaryPath?.takeIf { it.isNotBlank() } ?: return null
                Path.of(path).takeIf { Files.isRegularFile(it) }
            }
        }
    }

    /** Whether the given release is already downloaded and its executable is present on disk. */
    fun isInstalled(tag: String): Boolean = findExecutableIn(installDir(tag)) != null

    /**
     * Downloads, verifies, and extracts [release] for the current host, records it in settings, and
     * returns the path to the runnable executable. Blocking; call from a background thread.
     */
    fun install(release: HyloRelease, indicator: ProgressIndicator?): Path {
        val asset = release.assetForHost()
            ?: throw HyloLspException(
                "No Hylo language server build is available for this platform " +
                    "(expected asset '${GitHubReleaseClient.hostAssetName()}' in release ${release.tag}).",
            )

        indicator?.text = "Downloading ${asset.name}…"
        val tmp = Files.createTempFile("hylo-lsp-", ".tar.zst")
        try {
            HttpRequests.request(asset.downloadUrl)
                .productNameAsUserAgent()
                .saveToFile(tmp, indicator)

            verifyChecksum(tmp, asset)

            indicator?.text = "Extracting ${asset.name}…"
            val dest = installDir(release.tag)
            if (Files.exists(dest)) NioFiles.deleteRecursively(dest)
            Files.createDirectories(dest)
            extractTarZst(tmp, dest)

            val executable = findExecutableIn(dest)
                ?: throw HyloLspException(
                    "Downloaded archive for ${release.tag} did not contain " +
                        "'${GitHubReleaseClient.executableName()}'.",
                )
            makeExecutable(executable)

            with(HyloLspSettings.getInstance()) {
                installedTag = release.tag
                installedBinaryPath = executable.toString()
            }
            LOG.info("Installed Hylo language server ${release.tag} at $executable")
            return executable
        } finally {
            runCatching { Files.deleteIfExists(tmp) }
        }
    }

    private fun extractTarZst(archive: Path, dest: Path) {
        BufferedInputStream(Files.newInputStream(archive)).use { raw ->
            ZstdInputStream(raw).use { zstd ->
                Decompressor.Tar(zstd).overwrite(true).extract(dest)
            }
        }
    }

    private fun verifyChecksum(file: Path, asset: HyloAsset) {
        val expected = asset.sha256 ?: return // GitHub did not publish a digest; nothing to check.
        val actual = sha256Hex(file)
        if (!actual.equals(expected, ignoreCase = true)) {
            throw HyloLspException(
                "Checksum mismatch for ${asset.name}: expected $expected but got $actual. " +
                    "The download may be corrupted; please try again.",
            )
        }
    }

    private fun sha256Hex(file: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Finds the server executable directly in [dir], or anywhere beneath it as a fallback. */
    private fun findExecutableIn(dir: Path): Path? {
        if (!Files.isDirectory(dir)) return null
        val names = if (SystemInfo.isWindows) {
            listOf("hylo-language-server.exe", "hylo-language-server")
        } else {
            listOf("hylo-language-server")
        }
        for (name in names) {
            val candidate = dir.resolve(name)
            if (Files.isRegularFile(candidate)) return candidate
        }
        Files.walk(dir).use { stream ->
            return stream.filter { Files.isRegularFile(it) && it.fileName.toString() in names }
                .findFirst()
                .orElse(null)
        }
    }

    private fun makeExecutable(binary: Path) {
        if (SystemInfo.isWindows) return
        runCatching {
            val perms = Files.getPosixFilePermissions(binary).toMutableSet()
            perms += PosixFilePermission.OWNER_EXECUTE
            perms += PosixFilePermission.GROUP_EXECUTE
            perms += PosixFilePermission.OTHERS_EXECUTE
            Files.setPosixFilePermissions(binary, perms)
        }.onFailure { LOG.warn("Could not set executable permission on $binary", it) }
    }

    private fun sanitizeTag(tag: String): String = tag.replace(Regex("[^A-Za-z0-9._-]"), "_")

    companion object {
        fun getInstance(): HyloLspInstaller = service()
    }
}
