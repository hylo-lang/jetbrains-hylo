package org.hylolang

import com.intellij.lang.Language

object HyloLanguage : Language("Hylo") {
    private fun readResolve(): Any = HyloLanguage
}
