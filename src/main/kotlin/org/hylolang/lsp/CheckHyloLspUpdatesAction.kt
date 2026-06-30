package org.hylolang.lsp

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent

/** Manually checks GitHub for a newer Hylo language-server release (Tools menu). */
internal class CheckHyloLspUpdatesAction : AnAction() {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        // A check restarts servers per open project; require a project context.
        e.presentation.isEnabled = e.project != null &&
            HyloLspSettings.getInstance().mode != HyloLspSourceMode.MANUAL
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        HyloLspUpdater.getInstance().checkForUpdates(project, silentIfUpToDate = false)
    }
}
