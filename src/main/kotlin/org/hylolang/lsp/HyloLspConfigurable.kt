package org.hylolang.lsp

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.ComboBox
import com.intellij.ui.dsl.builder.MutableProperty
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel
import org.hylolang.MyMessageBundle
import javax.swing.DefaultComboBoxModel

/** Settings page (Tools | Hylo LSP) for choosing where the language server binary comes from. */
internal class HyloLspConfigurable : BoundConfigurable(
    MyMessageBundle.message("settings.hyloLsp.displayName"),
) {
    private val settings get() = HyloLspSettings.getInstance()

    private fun modeProperty() = object : MutableProperty<HyloLspSourceMode> {
        override fun get(): HyloLspSourceMode = settings.mode
        override fun set(value: HyloLspSourceMode) {
            settings.mode = value
        }
    }

    override fun createPanel() = panel {
        buttonsGroup(MyMessageBundle.message("settings.hyloLsp.sourceTitle")) {
            row {
                radioButton(
                    MyMessageBundle.message("settings.hyloLsp.useLatest"),
                    HyloLspSourceMode.LATEST,
                )
            }.rowComment(MyMessageBundle.message("settings.hyloLsp.useLatest.comment"))

            row {
                radioButton(
                    MyMessageBundle.message("settings.hyloLsp.useTag"),
                    HyloLspSourceMode.TAG,
                )
            }
            indent {
                row(MyMessageBundle.message("settings.hyloLsp.tagLabel")) {
                    val initial = listOfNotNull(settings.pinnedTag?.takeIf { it.isNotBlank() })
                    comboBox(initial)
                        .applyToComponent {
                            isEditable = true
                            loadTagsInto(this)
                        }
                        .bindItem(
                            { settings.pinnedTag ?: "" },
                            { settings.pinnedTag = it?.takeIf { t -> t.isNotBlank() } },
                        )
                }
            }

            row {
                radioButton(
                    MyMessageBundle.message("settings.hyloLsp.useManual"),
                    HyloLspSourceMode.MANUAL,
                )
            }
            indent {
                row(MyMessageBundle.message("settings.hyloLsp.folderLabel")) {
                    textFieldWithBrowseButton(
                        FileChooserDescriptorFactory.createSingleFolderDescriptor()
                            .withTitle(MyMessageBundle.message("settings.hyloLsp.folderChooserTitle")),
                    ).bindText(
                        { settings.manualPath ?: "" },
                        { settings.manualPath = it.takeIf { p -> p.isNotBlank() } },
                    )
                }.rowComment(MyMessageBundle.message("settings.hyloLsp.folderLabel.comment"))
            }
        }.bind(modeProperty(), HyloLspSourceMode::class.java)

        row {
            button(MyMessageBundle.message("settings.hyloLsp.checkNow")) {
                val project = ProjectManager.getInstance().openProjects.firstOrNull { !it.isDisposed }
                if (project != null) {
                    HyloLspUpdater.getInstance().checkForUpdates(project, silentIfUpToDate = false)
                }
            }
            comment(MyMessageBundle.message("settings.hyloLsp.checkNow.comment"))
        }
    }

    /** Populates the tag combo from GitHub off the EDT, preserving the user's current selection. */
    private fun loadTagsInto(combo: ComboBox<String>) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val tags = runCatching { GitHubReleaseClient.listReleases().map { it.tag } }.getOrNull() ?: return@executeOnPooledThread
            ApplicationManager.getApplication().invokeLater {
                val selected = combo.selectedItem as? String
                val items = (listOfNotNull(selected?.takeIf { it.isNotBlank() }) + tags).distinct()
                combo.model = DefaultComboBoxModel(items.toTypedArray())
                combo.selectedItem = selected
            }
        }
    }

    override fun apply() {
        super.apply()
        // Pick up the new source immediately for any running servers.
        HyloLspUpdater.getInstance().restartServers()
    }
}
