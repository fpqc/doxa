package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.detectFontVariant
import io.github.fpqc.doxa.shared.familyFilenameSignature
import io.github.fpqc.doxa.shared.supportsVariableWeightAxis

const val ReaderFontDiagnosticsTag = "ReaderFontDiag"

fun readerFontDiagnosticSummary(nameWithoutExtension: String): String {
    val variant = nameWithoutExtension.detectFontVariant()
    return "name='$nameWithoutExtension' " +
        "signature='${nameWithoutExtension.familyFilenameSignature()}' " +
        "variant=$variant " +
        "variableWght=${nameWithoutExtension.supportsVariableWeightAxis()}"
}
