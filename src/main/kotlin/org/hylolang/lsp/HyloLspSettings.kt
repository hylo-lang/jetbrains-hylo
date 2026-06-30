package org.hylolang.lsp

import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service

/** Where the Hylo language-server binary comes from. */
enum class HyloLspSourceMode {
    /** Track the latest stable GitHub release; check for updates on startup. */
    LATEST,

    /** Use a specific GitHub release tag, pinned by the user. */
    TAG,

    /** Use a binary in a user-provided folder; the plugin never downloads it. */
    MANUAL,
}

/**
 * Persistent, application-level configuration for the Hylo language server.
 *
 * [State.manualPath] and [State.installedBinaryPath] are machine-specific paths, so this state is
 * kept in its own non-roamed file (`hyloLsp.xml`) rather than shared/roamed storage.
 */
@Service(Service.Level.APP)
@State(name = "HyloLspSettings", storages = [Storage("hyloLsp.xml")])
class HyloLspSettings : SimplePersistentStateComponent<HyloLspSettings.State>(State()) {

    class State : BaseState() {
        /** Which source the binary is resolved from. */
        var mode by enum(HyloLspSourceMode.LATEST)

        /** Release tag to use when [mode] is [HyloLspSourceMode.TAG] (e.g. `v0.0.17`). */
        var pinnedTag by string(null)

        /** Folder containing the executable when [mode] is [HyloLspSourceMode.MANUAL]. */
        var manualPath by string(null)

        /** Tag of the release that was last downloaded and extracted by the plugin. */
        var installedTag by string(null)

        /** Absolute path of the executable inside the last downloaded release. */
        var installedBinaryPath by string(null)
    }

    var mode: HyloLspSourceMode
        get() = state.mode
        set(value) {
            state.mode = value
        }

    var pinnedTag: String?
        get() = state.pinnedTag
        set(value) {
            state.pinnedTag = value
        }

    var manualPath: String?
        get() = state.manualPath
        set(value) {
            state.manualPath = value
        }

    var installedTag: String?
        get() = state.installedTag
        set(value) {
            state.installedTag = value
        }

    var installedBinaryPath: String?
        get() = state.installedBinaryPath
        set(value) {
            state.installedBinaryPath = value
        }

    companion object {
        fun getInstance(): HyloLspSettings = service()
    }
}
