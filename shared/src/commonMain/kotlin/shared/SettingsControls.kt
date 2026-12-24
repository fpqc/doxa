package io.github.fpqc.doxa.shared

import io.github.fpqc.doxa.shared.SharedSettingsDestination.*

/** Leaf labels use the same resource keys as the controls. Only reachable parents contribute hits. */
internal val settingsControls = mapOf(
    CHARACTER to listOf(
        SharedText("select_font", "Select Font"),
        SharedText("label_font_size", "Font Size"),
        SharedText("label_font_weight", "Font weight"),
        SharedText("label_letter_spacing", "Letter spacing"),
    ),
    PARAGRAPH to listOf(
        SharedText("content_desc_text_alignment", "Text alignment"),
        SharedText("label_line_height", "Line Height"),
        SharedText("label_paragraph_gap", "Paragraph Gap"),
        SharedText("label_horizontal_margin", "Horizontal Margin"),
        SharedText("label_vertical_margin", "Vertical Margin"),
        SharedText("label_spread_gap", "Spread gap"),
        SharedText("label_image_size", "Image Size"),
    ),
    READING_THEMES to listOf(
        SharedText("theme_texture", "Texture"),
        SharedText("theme_texture_transparency", "Texture Transparency"),
        SharedText("theme_text_color", "Text Color"),
    ),
    READER_MODE to listOf(
        SharedText("menu_reading_mode_vertical", "Vertical"),
        SharedText("menu_reading_mode_paginated", "Paginated (left-to-right)"),
        SharedText("menu_right_to_left_pagination", "Paginated (right-to-left)"),
    ),
    READER_SCREEN to listOf(
        SharedText("reader_brightness_system", "Use system brightness"),
        SharedText("reader_brightness_custom", "Custom brightness"),
        SharedText("menu_keep_screen_on", "Keep Screen On"),
    ),
    GESTURES to listOf(
        SharedText("menu_tap_to_turn_pages", "Tap to Turn Pages"),
        SharedText("menu_volume_button_page_turn", "Volume Button Page Turn"),
        SharedText("menu_volume_button_scrolling", "Volume Button Scrolling"),
        SharedText("epub_double_tap_zoom", "Double tap to zoom"),
        SharedText("epub_overview_timeout", "Overview timeout"),
    ),
    PERCEPTION_LINES to listOf(
        SharedText("perception_lines_show", "Show lines"),
        SharedText("perception_lines_color", "Color"),
        SharedText("perception_lines_custom_color", "Custom color"),
        SharedText("perception_lines_opacity", "Opacity"),
        SharedText("perception_lines_width", "Line width"),
        SharedText("perception_lines_position", "Line position"),
    ),
    VISUAL_OPTIONS to listOf(
        SharedText("visual_options_screen_orientation", "Screen Orientation"),
        SharedText("visual_options_epub_page_spread", "Page Spread"),
        SharedText("page_turn_style", "Page turn style"),
        SharedText("menu_realistic_page_turns", "Realistic Page Turns"),
        SharedText("visual_options_system_ui", "System UI (Status & Navigation Bars)"),
        SharedText("visual_options_progress_bar", "Status bar"),
        SharedText("visual_options_progress_bar_position", "Position"),
        SharedText("visual_options_hide_images", "Hide Images"),
        SharedText("tool_navigation_slider", "Navigation Slider"),
    ),
    DICTIONARY_APPS to listOf(
        SharedText("dict_dictionary_app", "Dictionary App"),
        SharedText("dict_translate", "Translate"),
        SharedText("dict_search_app", "Search App"),
    ),
    READER_TOOLBAR_DEFAULTS to listOf(
        SharedText("qs_shade", "Quick settings"),
        SharedText("qs_compact_labels", "Show labels in shade"),
    ),
    TEXT_REPLACEMENTS to listOf(
        SharedText("replacement_global", "Global rules"),
        SharedText("tts_replacements_chip_regex", "Regex"),
        SharedText("tts_replacements_chip_whole_word", "Whole word"),
        SharedText("tts_replacements_chip_match_case", "Match case"),
    ),
    GLOBAL_TTS_REPLACEMENTS to listOf(
        SharedText("replacement_global", "Global rules"),
        SharedText("tts_replacements_chip_regex", "Regex"),
        SharedText("tts_replacements_chip_whole_word", "Whole word"),
        SharedText("tts_replacements_chip_match_case", "Match case"),
    ),
    PDF_APPEARANCE_DEFAULTS to listOf(
        SharedText("menu_right_to_left_pagination", "Paginated (right-to-left)"),
        SharedText("visual_options_remove_page_gap", "Remove gap between pages"),
        SharedText("visual_options_hide_page_number_overlay", "Hide page number overlay"),
        SharedText("theme_texture", "Texture"),
        SharedText("theme_texture_transparency", "Texture Transparency"),
    ),
    APP_COLORS to listOf(
        SharedText("app_theme_appearance", "Appearance"),
        SharedText("app_theme_contrast", "Contrast"),
        SharedText("app_theme_text_brightness", "Text Brightness"),
        SharedText("app_theme_color_scheme", "Color Scheme"),
        SharedText("app_theme_dynamic", "Dynamic"),
        SharedText("app_theme_create_title", "Create App Theme"),
    ),
    VOICE_SPEECH to listOf(
        SharedText("tts_highlight_word", "Highlight current word"),
        SharedText("tts_speech_rate", "Speech rate"),
        SharedText("tts_pitch", "Pitch"),
        SharedText("tts_sync_pages", "Sync"),
        SharedText("tts_controller_size", "Read Aloud controller size"),
        SharedText("tts_read_by_paragraph", "Read and highlight by paragraph"),
        SharedText("tts_system_default_voice", "System Default Voice"),
        SharedText("tts_preview_text_label", "Voice preview text"),
        SharedText("tts_language_filter", "Language Filter"),
        SharedText("tts_add_favorite", "Add to favorites"),
        SharedText("tts_tab_device_voices", "Device Voices"),
    ),
)
