package com.example.data.image

import org.json.JSONArray
import org.json.JSONObject

/**
 * Dependency-free JSON codec (using Android's built-in `org.json`) for persisting
 * non-destructive [ImageEditRecipe] state in Room.
 */
object ImageEditRecipeCodec {

    fun encode(recipe: ImageEditRecipe): String {
        val root = JSONObject()
        val adj = recipe.adjustments
        root.put(
            "adjustments",
            JSONObject().apply {
                put("exposure", adj.exposure.toDouble())
                put("brightness", adj.brightness.toDouble())
                put("contrast", adj.contrast.toDouble())
                put("saturation", adj.saturation.toDouble())
                put("vibrance", adj.vibrance.toDouble())
                put("warmth", adj.warmth.toDouble())
                put("tint", adj.tint.toDouble())
                put("highlights", adj.highlights.toDouble())
                put("shadows", adj.shadows.toDouble())
                put("sharpen", adj.sharpen.toDouble())
                put("blur", adj.blur.toDouble())
                put("vignette", adj.vignette.toDouble())
                put("fade", adj.fade.toDouble())
                put("grain", adj.grain.toDouble())
            },
        )
        root.put("filterPreset", recipe.filterPreset.name)
        root.put("filterIntensity", recipe.filterIntensity.toDouble())

        val tr = recipe.transform
        root.put(
            "transform",
            JSONObject().apply {
                put("rotationQuarterTurns", tr.rotationQuarterTurns)
                put("straightenDegrees", tr.straightenDegrees.toDouble())
                put("flipHorizontal", tr.flipHorizontal)
                put("flipVertical", tr.flipVertical)
            },
        )

        val crop = recipe.cropRect
        root.put(
            "cropRect",
            JSONObject().apply {
                put("left", crop.left.toDouble())
                put("top", crop.top.toDouble())
                put("right", crop.right.toDouble())
                put("bottom", crop.bottom.toDouble())
            },
        )
        root.put("cropAspectRatio", recipe.cropAspectRatio.name)

        val strokesArr = JSONArray()
        for (stroke in recipe.strokes) {
            val ptsArr = JSONArray()
            for (pt in stroke.points) {
                ptsArr.put(JSONObject().put("x", pt.x.toDouble()).put("y", pt.y.toDouble()))
            }
            strokesArr.put(
                JSONObject().apply {
                    put("id", stroke.id)
                    put("tool", stroke.tool.name)
                    put("colorArgb", stroke.colorArgb)
                    put("strokeWidthFraction", stroke.strokeWidthFraction.toDouble())
                    put("points", ptsArr)
                },
            )
        }
        root.put("strokes", strokesArr)

        val textArr = JSONArray()
        for (item in recipe.textOverlays) {
            textArr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("text", item.text)
                    put("x", item.x.toDouble())
                    put("y", item.y.toDouble())
                    put("colorArgb", item.colorArgb)
                    put("sizeFraction", item.sizeFraction.toDouble())
                    put("withBackground", item.withBackground)
                },
            )
        }
        root.put("textOverlays", textArr)

        val layersArr = JSONArray()
        for (layer in recipe.layers) {
            layersArr.put(
                JSONObject().apply {
                    put("id", layer.id)
                    put("name", layer.name)
                    put("type", layer.type.name)
                    put("visible", layer.visible)
                    put("locked", layer.locked)
                    put("opacity", layer.opacity.toDouble())
                    put("blendMode", layer.blendMode.name)
                    put("offsetX", layer.offsetX.toDouble())
                    put("offsetY", layer.offsetY.toDouble())
                    put("scale", layer.scale.toDouble())
                    put("rotationDegrees", layer.rotationDegrees.toDouble())
                    put("flipHorizontal", layer.flipHorizontal)
                    if (!layer.maskRelativePath.isNullOrBlank()) put("maskRelativePath", layer.maskRelativePath)
                    put("maskInverted", layer.maskInverted)
                    put("maskEnabled", layer.maskEnabled)
                    put("isBaseImage", layer.isBaseImage)
                    if (!layer.sourceRelativePath.isNullOrBlank()) put("sourceRelativePath", layer.sourceRelativePath)
                    put("solidColorArgb", layer.solidColorArgb)
                    put("gradientEndColorArgb", layer.gradientEndColorArgb)
                    put("gradientAngleDeg", layer.gradientAngleDeg.toDouble())
                    put("textContent", layer.textContent)
                    put("textColorArgb", layer.textColorArgb)
                    put("textSizeFraction", layer.textSizeFraction.toDouble())
                    put("textWithBackground", layer.textWithBackground)
                },
            )
        }
        root.put("layers", layersArr)
        if (!recipe.activeLayerId.isNullOrBlank()) {
            root.put("activeLayerId", recipe.activeLayerId)
        }

        return root.toString()
    }

    fun decode(json: String): ImageEditRecipe {
        if (json.isBlank()) return ImageEditRecipe()
        return runCatching {
            val root = JSONObject(json)
            val adjObj = root.optJSONObject("adjustments")
            val adjustments = if (adjObj != null) {
                ImageAdjustments(
                    exposure = adjObj.optDouble("exposure", 0.0).toFloat(),
                    brightness = adjObj.optDouble("brightness", 0.0).toFloat(),
                    contrast = adjObj.optDouble("contrast", 0.0).toFloat(),
                    saturation = adjObj.optDouble("saturation", 0.0).toFloat(),
                    vibrance = adjObj.optDouble("vibrance", 0.0).toFloat(),
                    warmth = adjObj.optDouble("warmth", 0.0).toFloat(),
                    tint = adjObj.optDouble("tint", 0.0).toFloat(),
                    highlights = adjObj.optDouble("highlights", 0.0).toFloat(),
                    shadows = adjObj.optDouble("shadows", 0.0).toFloat(),
                    sharpen = adjObj.optDouble("sharpen", 0.0).toFloat(),
                    blur = adjObj.optDouble("blur", 0.0).toFloat(),
                    vignette = adjObj.optDouble("vignette", 0.0).toFloat(),
                    fade = adjObj.optDouble("fade", 0.0).toFloat(),
                    grain = adjObj.optDouble("grain", 0.0).toFloat(),
                )
            } else {
                ImageAdjustments()
            }

            val filterPreset = enumOrDefault(root.optString("filterPreset"), ImageFilterPreset.ORIGINAL)
            val filterIntensity = root.optDouble("filterIntensity", 1.0).toFloat().coerceIn(0f, 1f)

            val trObj = root.optJSONObject("transform")
            val transform = if (trObj != null) {
                ImageTransformState(
                    rotationQuarterTurns = trObj.optInt("rotationQuarterTurns", 0),
                    straightenDegrees = trObj.optDouble("straightenDegrees", 0.0).toFloat(),
                    flipHorizontal = trObj.optBoolean("flipHorizontal", false),
                    flipVertical = trObj.optBoolean("flipVertical", false),
                )
            } else {
                ImageTransformState()
            }

            val cropObj = root.optJSONObject("cropRect")
            val cropRect = if (cropObj != null) {
                NormalizedCropRect(
                    left = cropObj.optDouble("left", 0.0).toFloat(),
                    top = cropObj.optDouble("top", 0.0).toFloat(),
                    right = cropObj.optDouble("right", 1.0).toFloat(),
                    bottom = cropObj.optDouble("bottom", 1.0).toFloat(),
                ).clamped()
            } else {
                NormalizedCropRect()
            }

            val cropAspectRatio = enumOrDefault(root.optString("cropAspectRatio"), CropAspectRatio.FREE)

            val strokes = buildList {
                val arr = root.optJSONArray("strokes") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val ptsArr = obj.optJSONArray("points") ?: continue
                    val pts = buildList {
                        for (j in 0 until ptsArr.length()) {
                            val pt = ptsArr.optJSONObject(j) ?: continue
                            add(
                                NormalizedPoint(
                                    x = pt.optDouble("x", 0.0).toFloat(),
                                    y = pt.optDouble("y", 0.0).toFloat(),
                                ),
                            )
                        }
                    }
                    if (pts.isEmpty()) continue
                    add(
                        MarkupStroke(
                            id = obj.optLong("id", i.toLong()),
                            tool = enumOrDefault(obj.optString("tool"), MarkupTool.PEN),
                            colorArgb = obj.optInt("colorArgb", 0xFFEF5350.toInt()),
                            strokeWidthFraction = obj.optDouble("strokeWidthFraction", 0.014).toFloat(),
                            points = pts,
                        ),
                    )
                }
            }

            val textOverlays = buildList {
                val arr = root.optJSONArray("textOverlays") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val text = obj.optString("text", "")
                    if (text.isBlank()) continue
                    add(
                        TextOverlayItem(
                            id = obj.optLong("id", i.toLong()),
                            text = text,
                            x = obj.optDouble("x", 0.5).toFloat(),
                            y = obj.optDouble("y", 0.5).toFloat(),
                            colorArgb = obj.optInt("colorArgb", 0xFFFFFFFF.toInt()),
                            sizeFraction = obj.optDouble("sizeFraction", 0.068).toFloat(),
                            withBackground = obj.optBoolean("withBackground", true),
                        ),
                    )
                }
            }

            val layers = buildList {
                val arr = root.optJSONArray("layers") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").ifBlank { "layer_$i" }
                    val name = obj.optString("name", "Layer ${i + 1}")
                    add(
                        EditorLayer(
                            id = id,
                            name = name,
                            type = enumOrDefault(obj.optString("type"), EditorLayerType.IMAGE),
                            visible = obj.optBoolean("visible", true),
                            locked = obj.optBoolean("locked", false),
                            opacity = obj.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f),
                            blendMode = enumOrDefault(obj.optString("blendMode"), LayerBlendMode.NORMAL),
                            offsetX = obj.optDouble("offsetX", 0.0).toFloat().coerceIn(-1.5f, 1.5f),
                            offsetY = obj.optDouble("offsetY", 0.0).toFloat().coerceIn(-1.5f, 1.5f),
                            scale = obj.optDouble("scale", 1.0).toFloat().coerceIn(0.1f, 4f),
                            rotationDegrees = obj.optDouble("rotationDegrees", 0.0).toFloat().coerceIn(-180f, 180f),
                            flipHorizontal = obj.optBoolean("flipHorizontal", false),
                            maskRelativePath = obj.optString("maskRelativePath", "").takeIf { it.isNotBlank() },
                            maskInverted = obj.optBoolean("maskInverted", false),
                            maskEnabled = obj.optBoolean("maskEnabled", true),
                            isBaseImage = obj.optBoolean("isBaseImage", false),
                            sourceRelativePath = obj.optString("sourceRelativePath", "").takeIf { it.isNotBlank() },
                            solidColorArgb = obj.optInt("solidColorArgb", 0xFFFFFFFF.toInt()),
                            gradientEndColorArgb = obj.optInt("gradientEndColorArgb", 0xFF0E141B.toInt()),
                            gradientAngleDeg = obj.optDouble("gradientAngleDeg", 135.0).toFloat(),
                            textContent = obj.optString("textContent", ""),
                            textColorArgb = obj.optInt("textColorArgb", 0xFFFFFFFF.toInt()),
                            textSizeFraction = obj.optDouble("textSizeFraction", 0.068).toFloat().coerceIn(0.02f, 0.25f),
                            textWithBackground = obj.optBoolean("textWithBackground", true),
                        ),
                    )
                }
            }
            val activeLayerId = root.optString("activeLayerId", "").takeIf { it.isNotBlank() }

            ImageEditRecipe(
                adjustments = adjustments,
                filterPreset = filterPreset,
                filterIntensity = filterIntensity,
                transform = transform,
                cropRect = cropRect,
                cropAspectRatio = cropAspectRatio,
                strokes = strokes,
                textOverlays = textOverlays,
                layers = layers,
                activeLayerId = activeLayerId,
            )
        }.getOrDefault(ImageEditRecipe())
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String, default: T): T {
        return enumValues<T>().firstOrNull { it.name == name } ?: default
    }
}
