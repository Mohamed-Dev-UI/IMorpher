package com.mohamed.dev.ui.imorpher.showcase

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import org.json.JSONObject
import kotlin.enums.EnumEntries

/**
 * Saves and restores [ShowcaseState] via SharedPreferences so playground experiments survive
 * app restarts. Values are stored as one JSON blob; unknown or corrupt values fall back to the
 * state's defaults, and a "Reset playgrounds" action clears the stored blob.
 */
object ShowcaseStatePersistence {

    private const val PREFS = "showcase_state"
    private const val KEY = "playground"

    /** Test hooks: serialize/apply without touching SharedPreferences. */
    internal fun toJsonForTest(state: ShowcaseState): String = toJson(state)

    internal fun applyJsonForTest(raw: String, state: ShowcaseState): Boolean = runCatching {
        fromJson(JSONObject(raw), state)
        true
    }.getOrElse { false }

    fun save(context: Context, state: ShowcaseState) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, toJson(state))
            .apply()
    }

    /** Restores into [state] when a previous session was saved; false when nothing was stored. */
    fun load(context: Context, state: ShowcaseState): Boolean {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return false
        return runCatching {
            fromJson(JSONObject(raw), state)
            true
        }.getOrElse { false }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    // ------------------------------------------------------------------ serialize

    private fun toJson(state: ShowcaseState): String = JSONObject().apply {
        put("fromIconName", state.fromIconName)
        put("toIconName", state.toIconName)
        put("primary", colorJson(state.primary))
        put("secondary", colorJson(state.secondary))
        put("accent", colorJson(state.accent))
        put("tintMode", state.tintMode.name)
        put("durationMillis", state.durationMillis.toDouble())
        put("motionPreference", state.motionPreference.name)
        put("pathMatching", state.pathMatching.name)
        put("missingPath", state.missingPath.name)
        put("fallback", state.fallback.name)
        put("timing", state.timing.name)
        put("colorSpace", state.colorSpace.name)
        put("strokeTravelChoice", state.strokeTravelChoice.name)
        put("strokeAnchor", strokeAnchorKey(state.strokeAnchor))
        put("fillReveal", state.fillReveal.label())
        put("staggerDelay", state.staggerDelay.toDouble())
        put("staggerOrder", paintOrderKey(state.staggerOrder))
        put("startScale", state.startScale.toDouble())
        put("endScale", state.endScale.toDouble())
        put("startRotation", state.startRotation.toDouble())
        put("endRotation", state.endRotation.toDouble())
        put("strokeWidth", state.strokeWidth.toDouble())
        put("revealEnabled", state.revealEnabled)
        put("colorEnabled", state.colorEnabled)
        put("startPoint", state.startPoint.name)
        put("pathDirection", state.pathDirection.name)
        put("drawOrder", paintOrderKey(state.drawOrder))
        put("viewportNormalization", state.viewportNormalization.name)
        put("segmentBudget", state.segmentBudget ?: -1)
        put("simplificationTolerance", state.simplificationTolerance.toDouble())
        put("anchorEntries", org.json.JSONArray().apply {
            state.customAnchors.forEach { entry ->
                put(org.json.JSONObject().apply {
                    put("name", entry.pathName)
                    put("fraction", entry.fraction.toDouble())
                })
            }
        })
        put("mappings", org.json.JSONArray().apply {
            state.customMappings.forEach { entry ->
                put(org.json.JSONObject().apply {
                    put("source", entry.source)
                    put("target", entry.target)
                })
            }
        })
        put("customDrawOrder", org.json.JSONArray().apply {
            state.customDrawOrderNames.forEach { name -> put(name) }
        })
        put("debugEnabled", state.debugEnabled)
        put("showPathPoints", state.showPathPoints)
        put("showPathNumbers", state.showPathNumbers)
        put("showBoundingBoxes", state.showBoundingBoxes)
        put("showCentroids", state.showCentroids)
        put("showDirection", state.showDirection)
        put("showStartPoints", state.showStartPoints)
        put("showPathMatching", state.showPathMatching)
        put("markerArcFraction", state.markerArcFraction.toDouble())
        put("iconWidthDp", state.iconWidthDp ?: -1f)
        put("iconHeightDp", state.iconHeightDp ?: -1f)
        put("alignment", state.alignment.name)
        put("specKind", state.specKind.name)
    }.toString()

    private fun fromJson(json: JSONObject, state: ShowcaseState) {
        with(state) {
            // Restored icon names must still exist in the catalog: a saved name from an
            // older build would otherwise crash the icon getter on next use.
            fromIconName = json.optString("fromIconName", fromIconName)
                .takeIf { IconCatalog.hasIcon(it) } ?: fromIconName
            toIconName = json.optString("toIconName", toIconName)
                .takeIf { IconCatalog.hasIcon(it) } ?: toIconName
            primary = colorFrom(json.optJSONObject("primary"), primary)
            secondary = colorFrom(json.optJSONObject("secondary"), secondary)
            accent = colorFrom(json.optJSONObject("accent"), accent)
            tintMode = parseEnum(json.optString("tintMode", tintMode.name), tintMode, TintMode.entries)
            durationMillis = parseNumber(json, "durationMillis", durationMillis)
            motionPreference = parseEnum(json.optString("motionPreference", motionPreference.name), motionPreference, MotionPreferenceEntries)
            pathMatching = parseEnum(json.optString("pathMatching", pathMatching.name), pathMatching, PathMatchingEntries)
            missingPath = parseEnum(json.optString("missingPath", missingPath.name), missingPath, MissingPathEntries)
            fallback = parseEnum(json.optString("fallback", fallback.name), fallback, FallbackEntries)
            timing = parseEnum(json.optString("timing", timing.name), timing, TimingEntries)
            colorSpace = parseEnum(json.optString("colorSpace", colorSpace.name), colorSpace, ColorSpaceEntries)
            strokeTravelChoice = parseEnum(
                json.optString("strokeTravelChoice", strokeTravelChoice.name),
                strokeTravelChoice,
                StrokeTravelChoice.entries,
            )
            strokeAnchor = parseStrokeAnchor(json.optString("strokeAnchor", strokeAnchorKey(strokeAnchor)), strokeAnchor)
            fillReveal = ShowcaseOptions.fillReveals.firstOrNull {
                it.label() == json.optString("fillReveal", fillReveal.label())
            } ?: fillReveal
            staggerDelay = parseNumber(json, "staggerDelay", staggerDelay)
            customDrawOrderNames = names(json.optJSONArray("customDrawOrder"))
            staggerOrder = parsePaintOrder(
                json.optString("staggerOrder", paintOrderKey(staggerOrder)),
                staggerOrder,
                customDrawOrderNames,
            )
            startScale = parseNumber(json, "startScale", startScale)
            endScale = parseNumber(json, "endScale", endScale)
            startRotation = parseNumber(json, "startRotation", startRotation)
            endRotation = parseNumber(json, "endRotation", endRotation)
            strokeWidth = parseNumber(json, "strokeWidth", strokeWidth)
            revealEnabled = json.optBoolean("revealEnabled", revealEnabled)
            colorEnabled = json.optBoolean("colorEnabled", colorEnabled)
            startPoint = parseEnum(json.optString("startPoint", startPoint.name), startPoint, StartPointEntries)
            pathDirection = parseEnum(json.optString("pathDirection", pathDirection.name), pathDirection, PathDirectionEntries)
            drawOrder = parsePaintOrder(
                json.optString("drawOrder", paintOrderKey(drawOrder)),
                drawOrder,
                customDrawOrderNames,
            )
            viewportNormalization = parseEnum(
                json.optString("viewportNormalization", viewportNormalization.name),
                viewportNormalization, ViewportNormalizationEntries)
            segmentBudget = json.optInt("segmentBudget", -1).takeIf { it >= 2 }
            simplificationTolerance = parseNumber(json, "simplificationTolerance", simplificationTolerance)
                .let { if (it < 0f || it.isInfinite()) defaultSimplificationTolerance else it }
            customAnchors = entries(
                json.optJSONArray("anchorEntries"),
                { obj -> AnchorEntry(obj.optString("name"), fractionOf(obj.optDouble("fraction", 0.0))) },
            )
            customMappings = entries(
                json.optJSONArray("mappings"),
                { obj -> PathMappingEdit(obj.optString("source"), obj.optString("target")) },
            )
            debugEnabled = json.optBoolean("debugEnabled", debugEnabled)
            showPathPoints = json.optBoolean("showPathPoints", showPathPoints)
            showPathNumbers = json.optBoolean("showPathNumbers", showPathNumbers)
            showBoundingBoxes = json.optBoolean("showBoundingBoxes", showBoundingBoxes)
            showCentroids = json.optBoolean("showCentroids", showCentroids)
            showDirection = json.optBoolean("showDirection", showDirection)
            showStartPoints = json.optBoolean("showStartPoints", showStartPoints)
            showPathMatching = json.optBoolean("showPathMatching", showPathMatching)
            markerArcFraction = parseNumber(json, "markerArcFraction", markerArcFraction)
                .let { if (it.isNaN()) defaultMarkerArcFraction else it.coerceIn(0f, 1f) }
            iconWidthDp = parseNumberKey(json, "iconWidthDp")
            iconHeightDp = parseNumberKey(json, "iconHeightDp")
            alignment = parseEnum(json.optString("alignment", alignment.name), alignment, AlignmentEntries)
            specKind = parseEnum(json.optString("specKind", specKind.name), specKind, SpecKindEntries)
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun colorJson(color: Color) = JSONObject().apply {
        put("a", color.alpha.toDouble())
        put("r", color.red.toDouble())
        put("g", color.green.toDouble())
        put("b", color.blue.toDouble())
    }

    private fun colorFrom(json: JSONObject?, fallback: Color): Color {
        json ?: return fallback
        return runCatching {
            Color(
                red = json.optDouble("r", fallback.red.toDouble()).toFloat(),
                green = json.optDouble("g", fallback.green.toDouble()).toFloat(),
                blue = json.optDouble("b", fallback.blue.toDouble()).toFloat(),
                alpha = json.optDouble("a", fallback.alpha.toDouble()).toFloat(),
            )
        }.getOrDefault(fallback)
    }

    /** Numbers must be finite: NaN and +/-Infinity (e.g. a 1e308 double narrowed to Float) fall back. */
    private fun parseNumber(json: JSONObject, key: String, fallback: Float): Float =
        json.optDouble(key, fallback.toDouble()).toFloat().let { if (it.isNaN() || it.isInfinite()) fallback else it }

    private inline fun <reified E : Enum<E>> parseEnum(
        raw: String,
        fallback: E,
        entries: EnumEntries<E>,
    ): E = entries.firstOrNull { it.name == raw } ?: fallback

    /** Parses a nullable dp value: negative/missing/NaN maps off (null), NaN guard included. */
    private fun parseNumberKey(json: JSONObject, key: String): Float? {
        if (!json.has(key)) return null
        val raw = json.optDouble(key, -1.0)
        if (raw.isNaN() || raw.isInfinite()) return null
        val value = raw.toFloat()
        return value.takeIf { it >= 0f }
    }

    private fun fractionOf(raw: Double): Float {
        if (raw.isNaN() || raw.isInfinite()) return 0f
        return raw.toFloat().coerceIn(0f, 1f)
    }

    private inline fun <reified T> entries(
        raw: org.json.JSONArray?,
        build: (JSONObject) -> T,
    ): List<T> {
        raw ?: return emptyList()
        val built = mutableListOf<T>()
        for (index in 0 until raw.length()) {
            val element = runCatching { raw.getJSONObject(index) }.getOrNull() ?: continue
            runCatching { built.add(build(element)) }
        }
        return built
    }

    private fun names(raw: org.json.JSONArray?): List<String> {
        raw ?: return emptyList()
        val parsed = mutableListOf<String>()
        for (index in 0 until raw.length()) {
            parsed.add(raw.optString(index, ""))
        }
        return parsed.filter { it.isNotBlank() }
    }

    /** Stable persistence key for a typed stroke anchor. */
    private fun strokeAnchorKey(anchor: StrokeReveal.StrokeAnchor): String = when (anchor) {
        StrokeReveal.StrokeAnchor.Start -> "Start"
        StrokeReveal.StrokeAnchor.End -> "End"
        StrokeReveal.StrokeAnchor.Center -> "Center"
        is StrokeReveal.StrokeAnchor.Corner -> "Corner.${anchor.corner.name}"
        is StrokeReveal.StrokeAnchor.Edge -> "Edge.${anchor.edge.name}"
        is StrokeReveal.StrokeAnchor.Custom -> "Custom.${anchor.arcFraction}"
    }

    /** Stable persistence key for a typed paint order. */
    private fun paintOrderKey(order: PaintOrder): String = when (order) {
        PaintOrder.DeclarationOrder -> "DeclarationOrder"
        PaintOrder.ByName -> "ByName"
        is PaintOrder.Spatial -> "Spatial.${order.axis.name}"
        is PaintOrder.Custom -> "Custom"
    }

    /** Parses [paintOrderKey]; unknown keys keep [fallback]. `Custom` carries [customNames]. */
    private fun parsePaintOrder(raw: String, fallback: PaintOrder, customNames: List<String>): PaintOrder {
        if (raw == "DeclarationOrder") return PaintOrder.DeclarationOrder
        if (raw == "ByName") return PaintOrder.ByName
        if (raw == "Custom") return PaintOrder.Custom(customNames)
        if (raw.startsWith("Spatial.")) {
            val axisName = raw.removePrefix("Spatial.")
            SpatialAxis.entries.firstOrNull { it.name == axisName }?.let { return PaintOrder.Spatial(it) }
        }
        return fallback
    }

    /** Only the anchors the playground offers are restorable; unknown keys keep [fallback]. */
    private fun parseStrokeAnchor(raw: String, fallback: StrokeReveal.StrokeAnchor): StrokeReveal.StrokeAnchor =
        ShowcaseOptions.strokeAnchors.firstOrNull { strokeAnchorKey(it) == raw } ?: fallback

    // Enum entry lists referenced above (kept as vals so parseEnum stays allocation-free).
    private val MotionPreferenceEntries = com.imorpher.vectormorph.core.model.MotionPreference.entries
    private val PathMatchingEntries = com.imorpher.vectormorph.core.model.PathMatchingStrategy.entries
    private val MissingPathEntries = com.imorpher.vectormorph.core.model.MissingPathBehavior.entries
    private val FallbackEntries = com.imorpher.vectormorph.core.model.FallbackStrategy.entries
    private val TimingEntries = com.imorpher.vectormorph.core.model.TimingMode.entries
    private val ColorSpaceEntries = com.imorpher.vectormorph.core.model.ColorInterpolationSpace.entries
    private val StartPointEntries = com.imorpher.vectormorph.core.model.StartPointStrategy.entries
    private val PathDirectionEntries = com.imorpher.vectormorph.core.model.PathDirectionStrategy.entries
    private val ViewportNormalizationEntries = com.imorpher.vectormorph.core.model.ViewportNormalization.entries
    private val AlignmentEntries = AlignmentKind.entries
    private val SpecKindEntries = AnimationSpecKind.entries

    // Defaults for numeric clamping (kept in sync with ShowcaseState defaults).
    private const val defaultSimplificationTolerance = 0.25f
    private const val defaultMarkerArcFraction = 0f
}
