package org.hylolang.lsp

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/**
 * On project open, checks GitHub for a newer language-server release when tracking the latest
 * release. The check runs at most once per IDE session (see [HyloLspUpdater.runStartupCheck]) and
 * only notifies — it never downloads without confirmation.
 */
internal class HyloLspStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        HyloLspUpdater.getInstance().runStartupCheck(project)
    }
}
