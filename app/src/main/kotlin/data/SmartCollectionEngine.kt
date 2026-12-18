package io.github.fpqc.doxa.data

import io.github.fpqc.doxa.toSharedBookItem
import io.github.fpqc.doxa.shared.SmartCollectionEngine as SharedSmartCollectionEngine

typealias SmartField = io.github.fpqc.doxa.shared.SmartField
typealias SmartOperator = io.github.fpqc.doxa.shared.SmartOperator
typealias SmartRule = io.github.fpqc.doxa.shared.SmartRule
typealias SmartCollectionDefinition = io.github.fpqc.doxa.shared.SmartCollectionDefinition

object SmartCollectionEngine {
    fun toJson(definition: SmartCollectionDefinition): String =
        SharedSmartCollectionEngine.toJson(definition)

    fun fromJson(json: String?): SmartCollectionDefinition? =
        SharedSmartCollectionEngine.fromJson(json)

    fun evaluate(book: RecentFileItem, definition: SmartCollectionDefinition): Boolean =
        SharedSmartCollectionEngine.evaluate(book.toSharedBookItem(), definition)
}
