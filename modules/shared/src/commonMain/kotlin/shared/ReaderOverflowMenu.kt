package io.github.fpqc.doxa.shared

enum class PdfOverflowMenuSection {
    CUSTOMIZE_TOOLBAR,
    HIDDEN_TOOLS,
    VISUAL_OPTIONS,
    READING_MODE,
    TAP_TO_TURN,
    PAGE_TURN_ANIM,
    KEEP_SCREEN_ON,
    AUTO_SCROLL,
    TTS_SETTINGS,
    BOOKMARK,
    PAGE_MANAGEMENT,
    REFLOW,
    FILE_ACTIONS,
    FILE_INFO
}

fun pdfOverflowMenuSections(
    hiddenTools: Set<String>,
    hasHiddenToolbarTools: Boolean,
    effectiveFileType: FileType,
    hasFileInfo: Boolean = true,
    canPrintDocument: Boolean = true,
): List<PdfOverflowMenuSection> = buildList {
    add(PdfOverflowMenuSection.CUSTOMIZE_TOOLBAR)
    if (hasHiddenToolbarTools) add(PdfOverflowMenuSection.HIDDEN_TOOLS)
    if (PdfReaderTool.VISUAL_OPTIONS.name !in hiddenTools) add(PdfOverflowMenuSection.VISUAL_OPTIONS)
    if (PdfReaderTool.READING_MODE.name !in hiddenTools) add(PdfOverflowMenuSection.READING_MODE)
    if (PdfReaderTool.TAP_TO_TURN.name !in hiddenTools) add(PdfOverflowMenuSection.TAP_TO_TURN)
    if (PdfReaderTool.PAGE_TURN_ANIM.name !in hiddenTools) add(PdfOverflowMenuSection.PAGE_TURN_ANIM)
    if (PdfReaderTool.KEEP_SCREEN_ON.name !in hiddenTools) add(PdfOverflowMenuSection.KEEP_SCREEN_ON)
    if (PdfReaderTool.AUTO_SCROLL.name !in hiddenTools) add(PdfOverflowMenuSection.AUTO_SCROLL)
    if (PdfReaderTool.TTS_SETTINGS.name !in hiddenTools || PdfReaderTool.TTS_REPLACEMENTS.name !in hiddenTools) {
        add(PdfOverflowMenuSection.TTS_SETTINGS)
    }
    if (PdfReaderTool.BOOKMARK.name !in hiddenTools) add(PdfOverflowMenuSection.BOOKMARK)
    if (PdfReaderTool.PAGE_MANAGEMENT.name !in hiddenTools) add(PdfOverflowMenuSection.PAGE_MANAGEMENT)
    if (PdfReaderTool.REFLOW.name !in hiddenTools) add(PdfOverflowMenuSection.REFLOW)
    if (
        PdfReaderTool.SHARE.name !in hiddenTools ||
        (effectiveFileType == FileType.PDF && PdfReaderTool.SAVE_COPY.name !in hiddenTools) ||
        (effectiveFileType == FileType.PDF && canPrintDocument && PdfReaderTool.PRINT.name !in hiddenTools)
    ) {
        add(PdfOverflowMenuSection.FILE_ACTIONS)
    }
    if (hasFileInfo && PdfReaderTool.FILE_INFO.name !in hiddenTools) add(PdfOverflowMenuSection.FILE_INFO)
}
