package com.tinta.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class TextFont(
    val label: String,
) {
    MEME("Meme"),
    CLEAN("Clean"),
    SERIF("Serif"),
    CUTE("Cute"),
    MONO("Mono"),
}

@Serializable
enum class TextBoxStyle(
    val label: String,
) {
    OUTLINE("Outline"),
    PILL("Pill"),
    PLAIN("Plain"),
}

/**
 * Non-destructive text/meme overlay composited after image dithering for crisp edges.
 */
@Serializable
data class TextLayer(
    val id: String = newEntityId(),
    val text: String,
    val x: Float = 0.5f,
    val y: Float = 0.2f,
    val sizeSp: Float = 36f,
    val rotationDeg: Float = 0f,
    val font: TextFont = TextFont.MEME,
    val colorHex: String = "#FFFFFF",
    val style: TextBoxStyle = TextBoxStyle.OUTLINE,
    val pillColorHex: String? = null,
    val outlineColorHex: String? = null,
    val zIndex: Int = 0,
)
