package org.hylolang

import com.intellij.openapi.util.IconLoader

object HyloIcons {
    @JvmField
    val FILE = IconLoader.getIcon("/icons/hylo.svg", HyloIcons::class.java)

    @JvmField
    val TOOL_WINDOW = IconLoader.getIcon("/icons/hylo_toolwindow.svg", HyloIcons::class.java)
}
