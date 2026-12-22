package com.example.ui.pdfeditor

import com.example.capture.RedactionStyle
import com.example.capture.SensitiveKind
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

// --- Pure Kotlin Operations (JVM-testable) ---

object PdfPageOps {
    const val MAX_UNDO_DEPTH = 40

    fun pushUndo(stack: List<PdfDraftRecipe>, snapshot: PdfDraftRecipe): List<PdfDraftRecipe> {
        val next = stack + snapshot
        return if (next.size > MAX_UNDO_DEPTH) next.drop(next.size - MAX_UNDO_DEPTH) else next
    }

    fun movePage(pages: List<PdfPageEntry>, fromIndex: Int, toIndex: Int): List<PdfPageEntry> {
        if (fromIndex !in pages.indices || toIndex !in pages.indices || fromIndex == toIndex) return pages
        val mutable = pages.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    fun rotatePage(pages: List<PdfPageEntry>, index: Int, deltaTurns: Int = 1): List<PdfPageEntry> {
        if (index !in pages.indices) return pages
        return pages.mapIndexed { i, entry ->
            if (i == index) {
                val turns = ((entry.rotationQuarterTurns + deltaTurns) % 4 + 4) % 4
                entry.copy(rotationQuarterTurns = turns)
            } else entry
        }
    }

    fun duplicatePage(pages: List<PdfPageEntry>, index: Int): List<PdfPageEntry> {
        if (index !in pages.indices) return pages
        val target = pages[index]
        val copy = target.copy(
            pageUid = UUID.randomUUID().toString(),
            annotations = target.annotations.map { it.copy(id = UUID.randomUUID().toString()) },
            redactions = target.redactions.map { it.copy(id = UUID.randomUUID().toString()) },
        )
        return pages.toMutableList().apply { add(index + 1, copy) }
    }

    fun deletePage(pages: List<PdfPageEntry>, index: Int): List<PdfPageEntry> {
        if (pages.size <= 1 || index !in pages.indices) return pages
        return pages.toMutableList().apply { removeAt(index) }
    }

    fun insertBlankPage(pages: List<PdfPageEntry>, afterIndex: Int): List<PdfPageEntry> {
        val blank = PdfPageEntry(
            sourceId = "blank",
            sourcePageIndex = -1,
            isBlankPage = true,
        )
        val insertAt = (afterIndex + 1).coerceIn(0, pages.size)
        return pages.toMutableList().apply { add(insertAt, blank) }
    }

    /**
     * Maps a normalized point from displayed (rotated) view coordinates [0..1]
     * back to canonical unrotated source page coordinates [0..1].
     */
    fun displayToUnrotated(point: PdfNormPoint, quarterTurnsClockwise: Int): PdfNormPoint {
        val x = point.x.coerceIn(0f, 1f)
        val y = point.y.coerceIn(0f, 1f)
        return when (((quarterTurnsClockwise % 4) + 4) % 4) {
            1 -> PdfNormPoint(y, 1f - x)
            2 -> PdfNormPoint(1f - x, 1f - y)
            3 -> PdfNormPoint(1f - y, x)
            else -> PdfNormPoint(x, y)
        }
    }

    /**
     * Maps a normalized point from canonical unrotated source page coordinates [0..1]
     * forward into displayed (rotated) view coordinates [0..1].
     */
    fun unrotatedToDisplay(point: PdfNormPoint, quarterTurnsClockwise: Int): PdfNormPoint {
        val x = point.x.coerceIn(0f, 1f)
        val y = point.y.coerceIn(0f, 1f)
        return when (((quarterTurnsClockwise % 4) + 4) % 4) {
            1 -> PdfNormPoint(1f - y, x)
            2 -> PdfNormPoint(1f - x, 1f - y)
            3 -> PdfNormPoint(y, 1f - x)
            else -> PdfNormPoint(x, y)
        }
    }

    fun displayRectToUnrotated(rect: PdfNormRect, quarterTurnsClockwise: Int): PdfNormRect {
        val p1 = displayToUnrotated(PdfNormPoint(rect.left, rect.top), quarterTurnsClockwise)
        val p2 = displayToUnrotated(PdfNormPoint(rect.right, rect.bottom), quarterTurnsClockwise)
        return PdfNormRect(p1.x, p1.y, p2.x, p2.y).normalized()
    }

    fun unrotatedRectToDisplay(rect: PdfNormRect, quarterTurnsClockwise: Int): PdfNormRect {
        val p1 = unrotatedToDisplay(PdfNormPoint(rect.left, rect.top), quarterTurnsClockwise)
        val p2 = unrotatedToDisplay(PdfNormPoint(rect.right, rect.bottom), quarterTurnsClockwise)
        return PdfNormRect(p1.x, p1.y, p2.x, p2.y).normalized()
    }
}

object PdfRecipeCodec {
    fun encode(recipe: PdfDraftRecipe): String {
        val root = JSONObject()
        root.put("schemaVersion", recipe.schemaVersion)
        root.put("primarySourceKey", recipe.primarySourceKey)
        root.put("displayName", recipe.displayName)
        root.put("updatedAtEpochMs", recipe.updatedAtEpochMs)

        val sourcesArr = JSONArray()
        recipe.sources.forEach { src ->
            sourcesArr.put(
                JSONObject()
                    .put("sourceId", src.sourceId)
                    .put("origin", src.origin.name)
                    .put("location", src.location)
                    .put("displayName", src.displayName)
                    .put("pageCount", src.pageCount)
                    .put("sizeBytes", src.sizeBytes)
                    .put("hasManifest", src.hasManifest),
            )
        }
        root.put("sources", sourcesArr)

        val pagesArr = JSONArray()
        recipe.pages.forEach { p ->
            val pObj = JSONObject()
                .put("pageUid", p.pageUid)
                .put("sourceId", p.sourceId)
                .put("sourcePageIndex", p.sourcePageIndex)
                .put("isBlankPage", p.isBlankPage)
                .put("insertedImagePath", p.insertedImagePath ?: JSONObject.NULL)
                .put("rotationQuarterTurns", p.rotationQuarterTurns)

            val annArr = JSONArray()
            p.annotations.forEach { ann ->
                val pts = JSONArray()
                ann.points.forEach { pt ->
                    pts.put(JSONObject().put("x", pt.x.toDouble()).put("y", pt.y.toDouble()))
                }
                annArr.put(
                    JSONObject()
                        .put("id", ann.id)
                        .put("tool", ann.tool.name)
                        .put("colorArgb", ann.colorArgb)
                        .put("strokeWidthFraction", ann.strokeWidthFraction.toDouble())
                        .put("text", ann.text)
                        .put("textSizeFraction", ann.textSizeFraction.toDouble())
                        .put("points", pts),
                )
            }
            pObj.put("annotations", annArr)

            val redArr = JSONArray()
            p.redactions.forEach { r ->
                redArr.put(
                    JSONObject()
                        .put("id", r.id)
                        .put("left", r.rect.left.toDouble())
                        .put("top", r.rect.top.toDouble())
                        .put("right", r.rect.right.toDouble())
                        .put("bottom", r.rect.bottom.toDouble())
                        .put("style", r.style.name)
                        .put("origin", r.origin.name)
                        .put("sensitiveKind", r.sensitiveKind?.name ?: JSONObject.NULL)
                        .put("previewLabel", r.previewLabel),
                )
            }
            pObj.put("redactions", redArr)
            pagesArr.put(pObj)
        }
        root.put("pages", pagesArr)
        return root.toString()
    }

    fun decode(json: String): PdfDraftRecipe? = runCatching {
        val root = JSONObject(json)
        val sources = mutableListOf<PdfSourceRef>()
        val sourcesArr = root.optJSONArray("sources") ?: JSONArray()
        for (i in 0 until sourcesArr.length()) {
            val o = sourcesArr.getJSONObject(i)
            sources.add(
                PdfSourceRef(
                    sourceId = o.getString("sourceId"),
                    origin = PdfSourceOrigin.entries.firstOrNull { it.name == o.optString("origin") }
                        ?: PdfSourceOrigin.WORKSPACE,
                    location = o.getString("location"),
                    displayName = o.getString("displayName"),
                    pageCount = o.optInt("pageCount", 0),
                    sizeBytes = o.optLong("sizeBytes", 0L),
                    hasManifest = o.optBoolean("hasManifest", false),
                ),
            )
        }

        val pages = mutableListOf<PdfPageEntry>()
        val pagesArr = root.optJSONArray("pages") ?: JSONArray()
        for (i in 0 until pagesArr.length()) {
            val o = pagesArr.getJSONObject(i)
            val anns = mutableListOf<PdfAnnotation>()
            val annArr = o.optJSONArray("annotations") ?: JSONArray()
            for (j in 0 until annArr.length()) {
                val ao = annArr.getJSONObject(j)
                val pts = mutableListOf<PdfNormPoint>()
                val ptsArr = ao.optJSONArray("points") ?: JSONArray()
                for (k in 0 until ptsArr.length()) {
                    val po = ptsArr.getJSONObject(k)
                    pts.add(PdfNormPoint(po.getDouble("x").toFloat(), po.getDouble("y").toFloat()))
                }
                val tool = PdfMarkupTool.entries.firstOrNull { it.name == ao.optString("tool") }
                    ?: PdfMarkupTool.PEN
                anns.add(
                    PdfAnnotation(
                        id = ao.optString("id", UUID.randomUUID().toString()),
                        tool = tool,
                        colorArgb = ao.optInt("colorArgb", 0xFFEF5350.toInt()),
                        strokeWidthFraction = ao.optDouble("strokeWidthFraction", 0.008).toFloat(),
                        points = pts,
                        text = ao.optString("text", ""),
                        textSizeFraction = ao.optDouble("textSizeFraction", 0.032).toFloat(),
                    ),
                )
            }
            val reds = mutableListOf<PdfRedactionBox>()
            val redArr = o.optJSONArray("redactions") ?: JSONArray()
            for (j in 0 until redArr.length()) {
                val ro = redArr.getJSONObject(j)
                val style = RedactionStyle.entries.firstOrNull { it.name == ro.optString("style") }
                    ?: RedactionStyle.SOLID_BAR
                val origin = PdfRedactionOrigin.entries.firstOrNull { it.name == ro.optString("origin") }
                    ?: PdfRedactionOrigin.MANUAL
                val kindRaw = if (ro.isNull("sensitiveKind")) null else ro.optString("sensitiveKind")
                val kind = SensitiveKind.entries.firstOrNull { it.name == kindRaw }
                reds.add(
                    PdfRedactionBox(
                        id = ro.optString("id", UUID.randomUUID().toString()),
                        rect = PdfNormRect(
                            left = ro.getDouble("left").toFloat(),
                            top = ro.getDouble("top").toFloat(),
                            right = ro.getDouble("right").toFloat(),
                            bottom = ro.getDouble("bottom").toFloat(),
                        ).normalized(),
                        style = style,
                        origin = origin,
                        sensitiveKind = kind,
                        previewLabel = ro.optString("previewLabel", ""),
                    ),
                )
            }
            val insertedPath = if (o.isNull("insertedImagePath")) null else o.optString("insertedImagePath")
            pages.add(
                PdfPageEntry(
                    pageUid = o.optString("pageUid", UUID.randomUUID().toString()),
                    sourceId = o.getString("sourceId"),
                    sourcePageIndex = o.optInt("sourcePageIndex", 0),
                    isBlankPage = o.optBoolean("isBlankPage", false),
                    insertedImagePath = insertedPath,
                    rotationQuarterTurns = o.optInt("rotationQuarterTurns", 0),
                    annotations = anns,
                    redactions = reds,
                ),
            )
        }

        PdfDraftRecipe(
            schemaVersion = root.optInt("schemaVersion", 1),
            primarySourceKey = root.getString("primarySourceKey"),
            displayName = root.getString("displayName"),
            sources = sources,
            pages = pages,
            updatedAtEpochMs = root.optLong("updatedAtEpochMs", System.currentTimeMillis()),
        )
    }.getOrNull()
}
