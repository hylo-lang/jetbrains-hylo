package org.hylolang

import com.intellij.openapi.fileTypes.LanguageFileType
import javax.swing.Icon

object HyloFileType : LanguageFileType(HyloLanguage) {

    override fun getName(): String = "Hylo"

    override fun getDescription(): String = "Hylo language file"

    override fun getDefaultExtension(): String = "hylo"

    override fun getIcon(): Icon = HyloIcons.FILE


}
