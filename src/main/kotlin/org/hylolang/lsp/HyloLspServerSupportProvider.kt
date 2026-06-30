package org.hylolang.lsp

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspServerSupportProvider
import com.intellij.platform.lsp.api.ProjectWideLspServerDescriptor
import org.hylolang.HyloFileType
import org.hylolang.MyMessageBundle

/**
 * Starts the Hylo language server for `.hylo` files.
 *
 * This is the only file that touches the IntelliJ LSP API; keeping it isolated means the upcoming
 * 2026.1.4 rename (`LspServer*` → `LspClient*`/`LspIntegrationProvider`) is a one-file change.
 */
internal class HyloLspServerSupportProvider : LspServerSupportProvider {
    override fun fileOpened(
        project: Project,
        file: VirtualFile,
        serverStarter: LspServerSupportProvider.LspServerStarter,
    ) {
        if (file.fileType != HyloFileType) return

        val binary = HyloLspInstaller.getInstance().resolveBinary()
        if (binary == null) {
            // First run (or a missing binary): fetch it, then a restart re-enters this method.
            HyloLspUpdater.getInstance().ensureInstalledAndStart(project)
            return
        }
        serverStarter.ensureServerStarted(HyloLspServerDescriptor(project))
    }
}

private class HyloLspServerDescriptor(project: Project) :
    ProjectWideLspServerDescriptor(project, "Hylo") {

    override fun isSupportedFile(file: VirtualFile): Boolean = file.fileType == HyloFileType

    override fun createCommandLine(): GeneralCommandLine {
        val binary = HyloLspInstaller.getInstance().resolveBinary()
            ?: throw ExecutionException(MyMessageBundle.message("notification.hyloLsp.notConfigured"))
        // The server speaks LSP over stdio with no arguments and reads its bundled standard-library
        // resources relative to the executable, so run it in place from its own directory.
        return GeneralCommandLine(binary.toString())
            .withWorkDirectory(binary.parent?.toString())
    }
}
