package io.github.fpqc.doxa.epubreader

import android.content.Context
import android.content.SharedPreferences
import io.github.fpqc.doxa.EPUB_READER_FILE_TYPES
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.transferredTypeface
import io.github.fpqc.doxa.loadEpubTextureTransparency
import io.github.fpqc.doxa.loadReaderThemeId
import io.github.fpqc.doxa.saveReaderThemeId
import io.github.fpqc.doxa.saveEpubTextureTransparency

internal enum class StyleField(val tab: FormatTab, val prefix: String, val label: Int) {
    Typeface(FormatTab.Character, LOCAL_FONT_FAMILY_PREFIX, R.string.content_desc_select_font_family),
    Size(FormatTab.Character, LOCAL_FONT_SIZE_PREFIX, R.string.label_font_size),
    Weight(FormatTab.Character, LOCAL_FONT_WEIGHT_PREFIX, R.string.label_font_weight),
    Tracking(FormatTab.Character, LOCAL_LETTER_SPACING_PREFIX, R.string.label_letter_spacing),
    Leading(FormatTab.Paragraph, LOCAL_LINE_HEIGHT_PREFIX, R.string.label_line_height),
    Gap(FormatTab.Paragraph, LOCAL_PARAGRAPH_GAP_PREFIX, R.string.label_paragraph_gap),
    Images(FormatTab.Paragraph, LOCAL_IMAGE_SIZE_PREFIX, R.string.label_image_size),
    Horizontal(FormatTab.Paragraph, LOCAL_HORIZONTAL_MARGIN_PREFIX, R.string.label_horizontal_margin),
    Vertical(FormatTab.Paragraph, LOCAL_VERTICAL_MARGIN_PREFIX, R.string.label_vertical_margin),
    Gutter(FormatTab.Paragraph, LOCAL_SPREAD_GAP_PREFIX, R.string.label_spread_gap),
    Alignment(FormatTab.Paragraph, LOCAL_TEXT_ALIGN_PREFIX, R.string.content_desc_text_alignment),
    Theme(FormatTab.Themes, LOCAL_THEME_ID_PREFIX, R.string.reading_themes),
    Transparency(FormatTab.Themes, LOCAL_THEME_TRANSPARENCY_PREFIX, R.string.theme_texture_transparency);

    val overrideKey get() = "style_override_$prefix"
}

internal data class BookStyle(val text: FormatSettings, val themeId: String, val transparency: Float) {
    fun value(field: StyleField): Any = when (field) {
        StyleField.Typeface -> text.customPath?.let { "custom|$it" } ?: text.font.id
        StyleField.Size -> text.fontSize
        StyleField.Weight -> text.fontWeight
        StyleField.Tracking -> text.letterSpacing
        StyleField.Leading -> text.lineHeight
        StyleField.Gap -> text.paragraphGap
        StyleField.Images -> text.imageSize
        StyleField.Horizontal -> text.horizontalMargin
        StyleField.Vertical -> text.verticalMargin
        StyleField.Gutter -> text.spreadGapDp
        StyleField.Alignment -> text.textAlign.id
        StyleField.Theme -> themeId
        StyleField.Transparency -> transparency
    }

    fun overlay(fields: Map<StyleField, Any>): BookStyle {
        if (fields.isEmpty()) return this
        val font = fields[StyleField.Typeface] as? String
        return BookStyle(
            text.copy(
                font = if (font == null) text.font else ReaderFont.entries.find { it.id == font } ?: ReaderFont.ORIGINAL,
                customPath = if (font == null) text.customPath else font.removePrefix("custom|").takeIf { font.startsWith("custom|") },
                fontSize = fields[StyleField.Size] as? Float ?: text.fontSize,
                fontWeight = fields[StyleField.Weight] as? Int ?: text.fontWeight,
                letterSpacing = fields[StyleField.Tracking] as? Float ?: text.letterSpacing,
                lineHeight = fields[StyleField.Leading] as? Float ?: text.lineHeight,
                paragraphGap = fields[StyleField.Gap] as? Float ?: text.paragraphGap,
                imageSize = fields[StyleField.Images] as? Float ?: text.imageSize,
                horizontalMargin = fields[StyleField.Horizontal] as? Float ?: text.horizontalMargin,
                verticalMargin = fields[StyleField.Vertical] as? Float ?: text.verticalMargin,
                spreadGapDp = fields[StyleField.Gutter] as? Float ?: text.spreadGapDp,
                textAlign = ReaderTextAlign.entries.find { it.id == fields[StyleField.Alignment] } ?: text.textAlign,
            ),
            themeId,
            transparency,
        )
    }
}

internal fun RecentFileItem.canUseStyles() =
    bookId.isNotBlank() && !isDeleted && (type in EPUB_READER_FILE_TYPES || isReflowPreferred)

internal fun List<RecentFileItem>.styleTargets(sourceId: String) = asSequence()
    .filter { it.bookId != sourceId && it.canUseStyles() }.distinctBy { it.bookId }.toList()

internal fun SharedPreferences.writeStyle(changes: Map<String, Any?>, persistBeforeMigration: Boolean = false) {
    if (changes.isEmpty()) return
    val editor = edit()
    changes.forEach { (key, value) ->
        when (value) {
            null -> editor.remove(key)
            is String -> editor.putString(key, value)
            is Float -> editor.putFloat(key, value)
            is Int -> editor.putInt(key, value)
            is Boolean -> editor.putBoolean(key, value)
            else -> error("Unsupported style value for $key")
        }
    }
    if (persistBeforeMigration) {
        check(editor.commit()) { "Could not save the book’s reading styles. Retry the folder scan." }
    } else {
        editor.apply()
    }
}

internal class BookStyles(private val context: Context) {
    private val prefs = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)

    init {
        // Retain the previous library choices as defaults without masking local fields.
        val theme = StyleField.Theme.overrideKey
        val texture = StyleField.Transparency.overrideKey
        if (prefs.contains(theme) || prefs.contains(texture)) {
            prefs.getString(theme, null)?.let { saveReaderThemeId(context, it) }
            if (prefs.contains(texture)) saveEpubTextureTransparency(context, prefs.getFloat(texture, 0f))
            prefs.edit().remove(theme).remove(texture).apply()
        }
    }

    fun localThemeFields(id: String?): Set<StyleField> {
        if (id == null || !loadThemeIsLocal(context, id)) return emptySet()
        return StyleField.entries.filterTo(mutableSetOf()) {
            it.tab == FormatTab.Themes && prefs.contains(it.prefix + id)
        }
    }

    fun inheritTheme(id: String) {
        prefs.edit().remove(LOCAL_THEME_ID_PREFIX + id).remove(LOCAL_THEME_TRANSPARENCY_PREFIX + id)
            .remove(THEME_IS_LOCAL_PREFIX + id).apply()
    }

    fun saveThemeDefaults(value: BookStyle, fields: Collection<StyleField>) {
        if (StyleField.Theme in fields) saveReaderThemeId(context, value.themeId)
        if (StyleField.Transparency in fields) saveEpubTextureTransparency(context, value.transparency)
    }

    fun base(id: String?): BookStyle {
        val localTheme = id?.takeIf { loadThemeIsLocal(context, it) }
        return BookStyle(
            loadFormatSettings(context, id.orEmpty(), id != null && loadFormatIsLocal(context, id)),
            localTheme?.let { loadLocalThemeId(context, it) } ?: loadReaderThemeId(context),
            localTheme?.let { loadLocalThemeTransparency(context, it) } ?: loadEpubTextureTransparency(context),
        )
    }

    fun saveLocal(id: String, value: BookStyle, fields: List<StyleField>) {
        val changes = fields.associateTo(mutableMapOf<String, Any?>()) { it.prefix + id to value.value(it) }
        // Old Global profiles may contain dormant values. Preserve their visible defaults on first edit.
        for (theme in listOf(false, true)) {
            val scope = if (theme) THEME_IS_LOCAL_PREFIX else FORMAT_IS_LOCAL_PREFIX
            if (fields.any { (it.tab == FormatTab.Themes) == theme } && !prefs.getBoolean(scope + id, true)) {
                changes[scope + id] = true
                StyleField.entries.filter { (it.tab == FormatTab.Themes) == theme }.forEach {
                    changes[it.prefix + id] = if (theme && it !in fields) null else value.value(it)
                }
            }
        }
        prefs.writeStyle(changes)
    }

    fun overrides(): Map<StyleField, Any> {
        val values = prefs.all
        return StyleField.entries.filterNot { it.tab == FormatTab.Themes }.mapNotNull { field ->
            val value = values[field.overrideKey] ?: return@mapNotNull null
            field to if (field == StyleField.Typeface && value is String) context.filesDir.transferredTypeface(value) else value
        }.toMap()
    }

    fun setOverrides(values: Map<StyleField, Any?>) =
        prefs.writeStyle(values.filterKeys { it.tab != FormatTab.Themes }.mapKeys { it.key.overrideKey })

    fun effective(id: String?) = base(id).overlay(overrides())

    // A missing local field is significant: the next open still uses the library fallback.
    fun preview(sourceId: String, source: BookStyle, books: List<RecentFileItem>, tabs: Set<FormatTab>): StylePlan {
        val before = prefs.all
        val fields = StyleField.entries.filter { it.tab in tabs }
        val changes = mutableListOf<StyleChange>()
        val targets = books.styleTargets(sourceId)
        for (target in targets) {
            val id = target.bookId
            val next = fields.associate { it.prefix + id to source.value(it) }.toMutableMap()
            if (fields.any { it.tab != FormatTab.Themes }) {
                if (before[FORMAT_IS_LOCAL_PREFIX + id] == false) {
                    // A partial copy must not reactivate an unrelated dormant local setting.
                    val defaults = base(null)
                    StyleField.entries.filter { it.tab != FormatTab.Themes && it.tab !in tabs }.forEach {
                        val key = it.prefix + id
                        if (key in before) next[key] = defaults.value(it)
                    }
                    next[FORMAT_IS_LOCAL_PREFIX + id] = true
                }
            }
            if (FormatTab.Themes in tabs && before[THEME_IS_LOCAL_PREFIX + id] == false) {
                next[THEME_IS_LOCAL_PREFIX + id] = true
            }
            val delta = next.filter { (key, value) -> before[key] != value }
            if (delta.isNotEmpty()) {
                changes += StyleChange(id, delta.keys.associateWith { before[it] }, delta,
                    StyleField.entries.any { it.prefix + id in before })
            }
        }
        return StylePlan(prefs, targets.size, changes)
    }
}

internal data class StyleChange(val bookId: String, val before: Map<String, Any?>, val after: Map<String, Any>, val customized: Boolean)

internal class StylePlan(
    private val prefs: SharedPreferences,
    val eligible: Int,
    private val changes: List<StyleChange>,
) {
    val changedIds = changes.mapTo(mutableSetOf()) { it.bookId }
    val customized = changes.count { it.customized }
    fun count(skip: Boolean) = changes.size - if (skip) customized else 0

    fun applyToBooks(skip: Boolean): StyleUndo? {
        val selected = changes.filterNot { skip && it.customized }
        val current = prefs.all
        if (selected.isEmpty() || selected.any { change -> change.before.any { current[it.key] != it.value } }) return null
        prefs.writeStyle(selected.flatMap { it.after.entries }.associate { it.key to it.value })
        return StyleUndo(prefs, selected)
    }
}

internal class StyleUndo(private val prefs: SharedPreferences, private val changes: List<StyleChange>) {
    val count get() = changes.size

    // Do not overwrite subsequent edits, even when only one field of a book changed.
    fun restore(): Int {
        val current = prefs.all
        val unchanged = changes.filter { change -> change.after.all { current[it.key] == it.value } }
        prefs.writeStyle(unchanged.flatMap { it.before.entries }.associate { it.key to it.value })
        return unchanged.size
    }
}
