package org.hylolang.lsp

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotificationProvider
import org.hylolang.HyloFileType
import org.hylolang.MyMessageBundle
import java.util.function.Function
import javax.swing.JComponent

/**
 * Shows a banner across the top of `.hylo` editors while no usable language-server executable is
 * available, so the absence of code insight is explained instead of looking broken. The banner
 * clears automatically once a binary is installed/configured (the updater refreshes notifications
 * after installs and settings changes via [com.intellij.ui.EditorNotifications.updateAllNotifications]).
 */
internal class HyloLspEditorBanner : EditorNotificationProvider {
    override fun collectNotificationData(
        project: Project,
        file: VirtualFile,
    ): Function<in FileEditor, out JComponent?>? {
        if (file.fileType != HyloFileType) return null
        // A usable binary exists: the server runs, no banner needed.
        if (HyloLspInstaller.getInstance().resolveBinary() != null) return null

        val installing = HyloLspUpdater.getInstance().isInstalling()
        val mode = HyloLspSettings.getInstance().mode
        return Function { _ -> createPanel(project, installing, mode) }
    }

    private fun createPanel(project: Project, installing: Boolean, mode: HyloLspSourceMode): JComponent {
        if (installing) {
            return EditorNotificationPanel(EditorNotificationPanel.Status.Info)
                .text(MyMessageBundle.message("banner.hyloLsp.installing"))
        }

        val panel = EditorNotificationPanel(EditorNotificationPanel.Status.Warning)
        panel.text(
            if (mode == HyloLspSourceMode.MANUAL) {
                MyMessageBundle.message("banner.hyloLsp.manualMissing")
            } else {
                MyMessageBundle.message("banner.hyloLsp.notInstalled")
            },
        )

        if (mode != HyloLspSourceMode.MANUAL) {
            panel.createActionLabel(MyMessageBundle.message("banner.hyloLsp.downloadAction")) {
                HyloLspUpdater.getInstance().ensureInstalledAndStart(project)
            }
        }
        panel.createActionLabel(MyMessageBundle.message("banner.hyloLsp.settingsAction")) {
            ShowSettingsUtil.getInstance().showSettingsDialog(
                project,
                MyMessageBundle.message("settings.hyloLsp.displayName"),
            )
        }
        return panel
    }
}
