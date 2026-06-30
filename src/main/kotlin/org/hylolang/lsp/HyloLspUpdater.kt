package org.hylolang.lsp

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.platform.lsp.api.LspServerManager
import com.intellij.ui.EditorNotifications
import org.hylolang.MyMessageBundle
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates resolving, downloading, and updating the Hylo language server. Shared by the startup
 * activity, the "Check for updates" action, and the settings page so they follow one code path.
 *
 * Every network/IO step runs inside a [Task.Backgroundable]; the resolved binary is read lazily by
 * [HyloLspServerDescriptor.createCommandLine], so a server restart always picks up the new path.
 */
@Service(Service.Level.APP)
class HyloLspUpdater {
    private val LOG = logger<HyloLspUpdater>()

    /** Guards the startup update check so N open projects trigger at most one check per session. */
    private val startupCheckDone = AtomicBoolean(false)

    /** Serializes installs so repeated triggers (e.g. opening several files) don't pile up. */
    private val installInProgress = AtomicBoolean(false)

    private val settings get() = HyloLspSettings.getInstance()
    private val installer get() = HyloLspInstaller.getInstance()

    /** Called from the startup activity; checks for an update once per session in LATEST mode. */
    fun runStartupCheck(project: Project) {
        if (settings.mode != HyloLspSourceMode.LATEST) return
        // First install happens lazily when a .hylo file opens; nothing to update yet.
        if (settings.installedTag.isNullOrBlank()) return
        if (!startupCheckDone.compareAndSet(false, true)) return
        checkForUpdates(project, silentIfUpToDate = true)
    }

    /**
     * Ensures a usable binary exists for the current mode and (re)starts the server. Used for
     * first-run onboarding when a `.hylo` file is opened and nothing is installed yet.
     */
    fun ensureInstalledAndStart(project: Project) {
        when (settings.mode) {
            HyloLspSourceMode.MANUAL -> notifyError(
                project,
                MyMessageBundle.message("notification.hyloLsp.manualMissing", settings.manualPath ?: ""),
            )
            HyloLspSourceMode.TAG -> {
                val tag = settings.pinnedTag
                if (tag.isNullOrBlank()) {
                    notifyError(project, MyMessageBundle.message("notification.hyloLsp.noTagSelected"))
                } else {
                    runInstall(project, title = MyMessageBundle.message("task.hyloLsp.downloading")) {
                        installer.install(GitHubReleaseClient.releaseByTag(tag), it)
                    }
                }
            }
            HyloLspSourceMode.LATEST -> {
                runInstall(
                    project,
                    title = MyMessageBundle.message("task.hyloLsp.downloading"),
                ) {
                    installer.install(GitHubReleaseClient.latestStable(), it)
                }
            }
        }
    }

    /**
     * Checks GitHub for a newer stable release. If one exists, shows a notification offering to
     * download and restart. When [silentIfUpToDate] is false, also reports the up-to-date state.
     */
    fun checkForUpdates(project: Project, silentIfUpToDate: Boolean) {
        queue(project, MyMessageBundle.message("task.hyloLsp.checking")) { indicator ->
            val release = try {
                GitHubReleaseClient.latestStable()
            } catch (e: Exception) {
                LOG.warn("Hylo LSP update check failed", e)
                if (!silentIfUpToDate) {
                    notifyError(project, MyMessageBundle.message("notification.hyloLsp.checkFailed", e.message ?: ""))
                }
                return@queue
            }

            val current = settings.installedTag
            val upToDate = current == release.tag && installer.resolveBinary() != null
            if (upToDate) {
                if (!silentIfUpToDate) {
                    notifyInfo(project, MyMessageBundle.message("notification.hyloLsp.upToDate", release.tag))
                }
                return@queue
            }

            notifyUpdateAvailable(project, release)
        }
    }

    private fun notifyUpdateAvailable(project: Project, release: HyloRelease) {
        group().createNotification(
            MyMessageBundle.message("notification.hyloLsp.updateTitle"),
            MyMessageBundle.message("notification.hyloLsp.updateContent", release.tag),
            NotificationType.INFORMATION,
        ).addAction(
            NotificationAction.createSimpleExpiring(
                MyMessageBundle.message("notification.hyloLsp.downloadAndRestart"),
            ) {
                runInstall(project, MyMessageBundle.message("task.hyloLsp.downloading")) {
                    installer.install(release, it)
                }
            },
        ).notify(project)
    }

    /** Installs via [block] under a progress task, then restarts the server and notifies on success. */
    private fun runInstall(project: Project, title: String, block: (ProgressIndicator) -> Unit) {
        if (!installInProgress.compareAndSet(false, true)) return // An install is already running.
        refreshEditorBanners() // Switch the banner to the "downloading…" state.
        queue(project, title) { indicator ->
            try {
                block(indicator)
            } catch (e: HyloLspException) {
                LOG.warn("Hylo LSP install failed", e)
                notifyError(project, e.message ?: "Installation failed.")
                return@queue
            } catch (e: Exception) {
                LOG.warn("Hylo LSP install failed", e)
                notifyError(project, MyMessageBundle.message("notification.hyloLsp.installFailed", e.message ?: ""))
                return@queue
            } finally {
                installInProgress.set(false)
                refreshEditorBanners() // Reflect success (binary now valid) or failure.
            }
            restartServers()
            notifyInfo(
                project,
                MyMessageBundle.message("notification.hyloLsp.installed", settings.installedTag ?: ""),
            )
        }
    }

    /** (Re)starts the Hylo LSP for every open project so the new binary takes effect immediately. */
    fun restartServers() {
        val providerClass = HyloLspServerSupportProvider::class.java
        for (open in ProjectManager.getInstance().openProjects) {
            if (open.isDisposed) continue
            runCatching {
                val manager = LspServerManager.getInstance(open)
                // Restart an already-running server to pick up a new binary path, and cold-start one
                // for the first-run case where no server has been started yet.
                manager.stopAndRestartIfNeeded(providerClass)
                manager.startServersIfNeeded(providerClass)
            }.onFailure { LOG.warn("Failed to restart Hylo LSP for $open", it) }
        }
        refreshEditorBanners() // A settings change may have made the binary (in)valid.
    }

    /** Whether a download/extract is currently running (used by the editor banner). */
    fun isInstalling(): Boolean = installInProgress.get()

    /** Refreshes the `.hylo` editor banners in every open project to reflect the current state. */
    private fun refreshEditorBanners() {
        for (open in ProjectManager.getInstance().openProjects) {
            if (open.isDisposed) continue
            runCatching { EditorNotifications.getInstance(open).updateAllNotifications() }
        }
    }

    private fun queue(project: Project, title: String, body: (ProgressIndicator) -> Unit) {
        ProgressManager.getInstance().run(object : Task.Backgroundable(project, title, true) {
            override fun run(indicator: ProgressIndicator) = body(indicator)
        })
    }

    private fun group() =
        NotificationGroupManager.getInstance().getNotificationGroup("Hylo LSP")

    private fun notifyInfo(project: Project, content: String) =
        group().createNotification(content, NotificationType.INFORMATION).notify(project)

    private fun notifyError(project: Project, content: String) =
        group().createNotification(content, NotificationType.ERROR).notify(project)

    companion object {
        fun getInstance(): HyloLspUpdater = service()
    }
}
