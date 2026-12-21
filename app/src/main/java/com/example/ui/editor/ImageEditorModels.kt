package com.example.ui.editor

import com.example.data.image.ExportResizePreset
import com.example.data.image.ImageEditRecipe
import com.example.data.image.ImageEditorSource
import com.example.data.image.ImageExportFormat
import com.example.data.image.ImageHistogram
import com.example.data.image.MarkupTool

enum class EditorToolTab(val label: String) {
    ADJUST("Adjust"),
    FILTERS("Filters"),
    CROP("Crop"),
    TRANSFORM("Transform"),
    MARKUP("Markup"),
    EXPORT("Export"),
}

data class ImageEditorUiState(
    val source: ImageEditorSource? = null,
    val originalWidth: Int = 0,
    val originalHeight: Int = 0,
    val outputWidth: Int = 0,
    val outputHeight: Int = 0,
    val recipe: ImageEditRecipe = ImageEditRecipe(),
    val undoStack: List<ImageEditRecipe> = emptyList(),
    val redoStack: List<ImageEditRecipe> = emptyList(),
    val activeTab: EditorToolTab = EditorToolTab.ADJUST,
    val activeMarkupTool: MarkupTool = MarkupTool.PEN,
    val activeMarkupColorArgb: Int = 0xFFEF5350.toInt(),
    val activeStrokeWidthFraction: Float = 0.014f,
    val exportFormat: ImageExportFormat = ImageExportFormat.PNG,
    val exportQuality: Int = 92,
    val exportResize: ExportResizePreset = ExportResizePreset.ORIGINAL,
    val showHistogram: Boolean = false,
    val compareOriginal: Boolean = false,
    val isLoadingSource: Boolean = false,
    val isProcessingPreview: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val histogram: ImageHistogram? = null,
    val cacheBustToken: Long = 0L,
    val hasSavedRecipe: Boolean = false,
    val recipeSavedAtEpochMs: Long? = null,
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val isDirty: Boolean get() = source != null && !recipe.isPristine
}
