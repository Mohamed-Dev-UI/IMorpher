package com.imorpher.vectormorph.core.perf

import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.core.animation.EvaluatedFrame
import com.imorpher.vectormorph.core.animation.TimelineEvaluator
import com.imorpher.vectormorph.core.animation.VectorAnimation
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.geometry.ContourData
import com.imorpher.vectormorph.core.geometry.Cubic
import com.imorpher.vectormorph.core.geometry.Subdivider
import com.imorpher.vectormorph.core.geometry.bounds
import com.imorpher.vectormorph.core.geometry.centroid
import com.imorpher.vectormorph.core.geometry.measureContour
import com.imorpher.vectormorph.core.geometry.measureContourMetrics
import com.imorpher.vectormorph.core.geometry.signedArea
import com.imorpher.vectormorph.core.gradients.BrushSpec
import com.imorpher.vectormorph.core.interpolation.GeometryInterpolator
import com.imorpher.vectormorph.core.interpolation.GradientInterpolator
import com.imorpher.vectormorph.core.matching.ContourAligner
import com.imorpher.vectormorph.core.matching.PathMatcher
import com.imorpher.vectormorph.core.model.ColorInterpolationSpace
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.PathMatchingStrategy
import com.imorpher.vectormorph.core.model.PreparedVector
import com.imorpher.vectormorph.core.model.StartPointStrategy
import com.imorpher.vectormorph.core.model.planningKey
import com.imorpher.vectormorph.core.plan.MorphPlan
import com.imorpher.vectormorph.core.plan.MorphPlanCache
import com.imorpher.vectormorph.core.plan.MorphPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * JVM performance baseline for the planning/compilation/evaluation hot paths.
 *
 * This is a lightweight, dependency-free benchmark (no JMH) that runs on the same JVM
 * Gradle already uses for unit tests, so it works without a device. It writes a compact
 * report to `build/perf/core-report.txt` and prints it, and asserts only correctness
 * invariants (never timing), so CI is not flaky.
 *
 * Run it explicitly with:
 * ```
 * ./gradlew :vector-morph-core:testDebugUnitTest --tests "*CorePerfBenchmarkTest"
 * ```
 */
class CorePerfBenchmarkTest {

    // ------------------------------------------------------------------ fixtures

    /** Round shape with `segments` cubics around a circle. */
    private fun circle(centerX: Float, centerY: Float, radius: Float): List<PathNode> {
        val k = radius * 0.5522848f
        return listOf(
            PathNode.MoveTo(centerX, centerY - radius),
            PathNode.CurveTo(centerX + k, centerY - radius, centerX + radius, centerY - k, centerX + radius, centerY),
            PathNode.CurveTo(centerX + radius, centerY + k, centerX + k, centerY + radius, centerX, centerY + radius),
            PathNode.CurveTo(centerX - k, centerY + radius, centerX - radius, centerY + k, centerX - radius, centerY),
            PathNode.CurveTo(centerX - radius, centerY - k, centerX - k, centerY - radius, centerX, centerY - radius),
            PathNode.Close,
        )
    }

    /** Star polygon with `points` tips; alternating outer/inner radius. */
    private fun star(points: Int, outer: Float = 11f, inner: Float = 4.5f): List<PathNode> {
        val nodes = ArrayList<PathNode>(points * 2 + 2)
        for (i in 0 until points * 2) {
            val angle = -PI / 2 + i * PI / points
            val r = if (i % 2 == 0) outer else inner
            val x = 12f + (r * cos(angle)).toFloat()
            val y = 12f + (r * sin(angle)).toFloat()
            if (i == 0) nodes.add(PathNode.MoveTo(x, y)) else nodes.add(PathNode.LineTo(x, y))
        }
        nodes.add(PathNode.Close)
        return nodes
    }

    /** Wavy closed contour with `segments` cubic segments — a dense, curvy icon path. */
    private fun blob(segments: Int, centerX: Float, centerY: Float, radius: Float, wobble: Float): List<PathNode> {
        val points = ArrayList<Pair<Float, Float>>(segments + 1)
        for (i in 0..segments) {
            val angle = i.toDouble() / segments * 2.0 * PI
            val r = radius + wobble * sin(angle * 3.0).toFloat()
            points.add((centerX + r * cos(angle)).toFloat() to (centerY + r * sin(angle)).toFloat())
        }
        val nodes = ArrayList<PathNode>(segments * 3 + 2)
        nodes.add(PathNode.MoveTo(points[0].first, points[0].second))
        for (i in 0 until segments) {
            val p0 = points[i]
            val p3 = points[i + 1]
            val p1 = points[(i + 1) % segments]
            val p2 = points[(i + 2) % segments]
            nodes.add(
                PathNode.CurveTo(
                    p0.first * 2f / 3f + p1.first / 3f, p0.second * 2f / 3f + p1.second / 3f,
                    p3.first * 2f / 3f + p2.first / 3f, p3.second * 2f / 3f + p2.second / 3f,
                    p3.first, p3.second,
                ),
            )
        }
        nodes.add(PathNode.Close)
        return nodes
    }

    private fun vector(name: String, paths: List<Pair<String, List<PathNode>>>): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        val colors = listOf(0xFF536DFE, 0xFF00C853, 0xFFD50000, 0xFFFF6D00, 0xFFAA00FF)
        paths.forEachIndexed { index, (pathName, data) ->
            builder.addPath(
                pathData = data,
                fill = SolidColor(Color(colors[index % colors.size])),
                name = pathName,
            )
        }
        return builder.build()
    }

    /** Simple pair: 4-cubic circle vs 4-cubic-ish rounded square (small segment counts). */
    private val simpleFrom = vector("simple-from", listOf("body" to circle(12f, 12f, 10f)))
    private val simpleTo = vector(
        "simple-to",
        listOf(
            "body" to listOf(
                PathNode.MoveTo(3f, 5f),
                PathNode.CurveTo(3f, 3.9f, 3.9f, 3f, 5f, 3f),
                PathNode.LineTo(19f, 3f),
                PathNode.CurveTo(20.1f, 3f, 21f, 3.9f, 21f, 5f),
                PathNode.LineTo(21f, 19f),
                PathNode.CurveTo(21f, 20.1f, 20.1f, 21f, 19f, 21f),
                PathNode.LineTo(5f, 21f),
                PathNode.CurveTo(3.9f, 21f, 3f, 20.1f, 3f, 19f),
                PathNode.Close,
            ),
        ),
    )

    /** Typical pair: two multi-contour solid icons with dense curvy geometry. */
    private val typicalFrom = vector(
        "typical-from",
        listOf(
            "body" to circle(12f, 12f, 11f),
            "hole" to circle(12f, 12f, 5f),
            "detail-left" to blob(12, 7f, 12f, 2.5f, 0.4f),
            "detail-right" to blob(12, 17f, 12f, 2.5f, 0.4f),
        ),
    )
    private val typicalTo = vector(
        "typical-to",
        listOf(
            "body" to star(10),
            "hole" to star(5, outer = 5.5f, inner = 2.5f),
            "detail-left" to circle(7f, 12f, 3f),
            "detail-right" to circle(17f, 12f, 3f),
        ),
    )

    /** Large pair: many paths, dense geometry, the worst realistic planning case. */
    private val largeFrom = vector(
        "large-from",
        (0 until 10).map { i ->
            val x = 3f + (i % 5) * 4f
            val y = 3f + (i / 5) * 14f
            "p$i" to blob(16, x, y, 2f, 0.25f)
        },
    )
    private val largeTo = vector(
        "large-to",
        (0 until 10).map { i ->
            val x = 3f + (i % 5) * 4f
            val y = 3f + (i / 5) * 14f
            "p$i" to star(6, outer = 2.4f, inner = 0.9f).map { node ->
                // Translate the star to its slot so matching also exercises centroid costs.
                when (node) {
                    is PathNode.MoveTo -> PathNode.MoveTo(node.x + x - 12f, node.y + y - 12f)
                    is PathNode.LineTo -> PathNode.LineTo(node.x + x - 12f, node.y + y - 12f)
                    else -> node
                }
            }
        },
    )

    private val denseContour: ContourData = run {
        val prepared = VectorCompiler.compile(
            vector("dense", listOf("p" to blob(48, 12f, 12f, 10f, 0.8f))),
        )
        prepared.paths.single().contours.single()
    }

    // ------------------------------------------------------------------ harness

    private class Sample(val name: String, val nanosPerOp: Double, val allocatedBytesPerOp: Double)
    private val samples = ArrayList<Sample>()

    private val allocationBean: com.sun.management.ThreadMXBean? = runCatching {
        ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean
    }.getOrNull()

    private fun allocatedBytes(): Long =
        allocationBean?.getCurrentThreadAllocatedBytes() ?: -1L

    /**
     * Measures [block] after a time-based warmup long enough for C2 to compile the hot path,
     * then across time-based batches of iterations. Fixed small warmups used to report the
     * interpreted/C1 phase (a 2 µs subdivision measured 20 µs when it ran early in the suite),
     * which made benchmark order look like a performance change. Reports the best batch (least
     * GC/scheduler disturbance) plus allocation per op.
     */
    private fun measure(
        name: String,
        warmupMillis: Long = 150,
        batchMillis: Long = 80,
        batches: Int = 5,
        block: () -> Unit,
    ) {
        val warmupStart = System.nanoTime()
        var warmupIterations = 0L
        while (System.nanoTime() - warmupStart < warmupMillis * 1_000_000L) {
            block()
            warmupIterations++
        }
        val warmupNanos = System.nanoTime() - warmupStart
        val perOp = warmupNanos.toDouble() / warmupIterations.coerceAtLeast(1)
        val iterations = (batchMillis * 1_000_000.0 / perOp.coerceAtLeast(1.0))
            .toInt().coerceIn(1, 5_000_000)

        var bestNanos = Double.MAX_VALUE
        var allocBytes = -1L
        repeat(batches) {
            val allocBefore = allocatedBytes()
            val start = System.nanoTime()
            repeat(iterations) { block() }
            val elapsed = System.nanoTime() - start
            val allocAfter = allocatedBytes()
            if (elapsed < bestNanos) bestNanos = elapsed.toDouble()
            if (allocBefore >= 0 && allocAfter >= allocBefore) {
                allocBytes = (allocAfter - allocBefore) / iterations
            }
        }
        samples += Sample(name, bestNanos / iterations, allocBytes.toDouble())
    }

    private fun report(): String {
        val width = samples.maxOf { it.name.length }
        return buildString {
            appendLine("IMorpher core performance report (JVM, ${System.getProperty("java.version")})")
            appendLine("%-${width}s  %12s  %10s".format("benchmark", "ns/op", "bytes/op"))
            for (s in samples) {
                appendLine(
                    "%-${width}s  %12.1f  %10s".format(
                        s.name,
                        s.nanosPerOp,
                        if (s.allocatedBytesPerOp < 0) "n/a" else "%.0f".format(s.allocatedBytesPerOp),
                    ),
                )
            }
        }
    }

    // ------------------------------------------------------------------ benchmarks

    @Test
    fun benchmarkCoreHotPaths() {
        val config = MorphConfiguration.Default
        val fromPrepared = VectorCompiler.compile(typicalFrom)
        val toPrepared = VectorCompiler.compile(typicalTo)

        // ---- compilation & keying
        measure("compile.typical (4 paths)") {
            VectorCompiler.compile(typicalFrom)
        }
        measure("contentKey (cold compile+hash fused)") {
            VectorCompiler.compile(typicalFrom).contentKey
        }
        val stable = VectorCompiler.compile(typicalFrom)
        stable.contentKey
        measure("contentKey (warm)") {
            stable.contentKey
        }

        // ---- planning (the cold-start jank source)
        measure("plan.simple cold (AUTO)") {
            MorphPlanner.plan(VectorCompiler.compile(simpleFrom), VectorCompiler.compile(simpleTo), config)
        }
        measure("plan.typical cold (AUTO)") {
            MorphPlanner.plan(fromPrepared, toPrepared, config)
        }
        measure("plan.typical cold (BY_INDEX+MATCH_SOURCE)") {
            MorphPlanner.plan(
                fromPrepared, toPrepared,
                config.copy(pairing = config.pairing.copy(pathMatching = PathMatchingStrategy.BY_INDEX, startPoint = StartPointStrategy.MATCH_SOURCE)),
            )
        }
        val largeFromPrepared = VectorCompiler.compile(largeFrom)
        val largeToPrepared = VectorCompiler.compile(largeTo)
        measure("plan.large cold (10 paths, AUTO)") {
            MorphPlanner.plan(largeFromPrepared, largeToPrepared, config)
        }

        // ---- cache
        // Precompute the PlanningKey exactly like the composable hot path does (the key is
        // remembered per configuration), so this measures the per-frame hit, not key building.
        val cache = MorphPlanCache(maxEntries = 8)
        val cacheHitKey = config.planningKey()
        cache.getOrPut(fromPrepared, toPrepared, cacheHitKey) { MorphPlanner.plan(fromPrepared, toPrepared, config) }
        measure("plan.cache hit") {
            cache.getOrPut(fromPrepared, toPrepared, cacheHitKey) { error("expected hit") }
        }

        // ---- geometry primitives
        val circleContour = ContourData(
            segments = listOf(
                Cubic(12f, 2f, 17.52f, 2f, 22f, 6.48f, 22f, 12f),
                Cubic(22f, 12f, 22f, 17.52f, 17.52f, 22f, 12f, 22f),
                Cubic(12f, 22f, 6.48f, 22f, 2f, 17.52f, 2f, 12f),
                Cubic(2f, 12f, 2f, 6.48f, 6.48f, 2f, 12f, 2f),
            ),
            closed = true,
        )
        measure("subdivider.equalize 4→64") {
            Subdivider.equalize(circleContour, 64)
        }
        measure("subdivider.split segment→8") {
            Subdivider.splitByArcLength(circleContour.segments[0], 8)
        }
        measure("measureContour (48 segments)") {
            measureContour(denseContour)
        }
        measure("contour.metrics single-pass (48 segs)") {
            measureContourMetrics(denseContour)
        }
        measure("contour.features four passes (48 segs)") {
            bounds(denseContour)
            signedArea(denseContour)
            centroid(denseContour)
            measureContour(denseContour)
        }
        val sourceAligned = denseContour
        val targetAligned = run {
            val prepared = VectorCompiler.compile(vector("dense2", listOf("p" to blob(48, 12f, 12f, 9.5f, 1.1f))))
            prepared.paths.single().contours.single()
        }
        measure("aligner.autoAlign (48 segs)") {
            ContourAligner.alignStartPoints(sourceAligned, targetAligned, StartPointStrategy.AUTO)
        }

        // ---- per-frame interpolation
        val packedA = GeometryInterpolator.pack(sourceAligned.segments)
        val packedB = GeometryInterpolator.pack(targetAligned.segments)
        val out = FloatArray(packedA.size)
        measure("interpolator.lerp (${packedA.size / 8} segs)") {
            GeometryInterpolator.lerpCoords(packedA, packedB, 0.37f, out)
        }

        // ---- per-frame timeline evaluation
        val plan: MorphPlan = MorphPlanner.plan(fromPrepared, toPrepared, config)
        val animation = VectorAnimation {
            defaultEasing(LinearEasing)
            at(0f) { alpha = 0f; scale = 0.9f }
            at(1f) { alpha = 1f; scale = 1f }
            allPaths {
                drawProgress(interval = 0f..1f)
                gradient(
                    from = BrushSpec.Solid(Color(0xFF536DFE)),
                    to = BrushSpec.Solid(Color(0xFF00C853)),
                    interval = 0f..1f,
                )
            }
        }
        val evaluator = TimelineEvaluator(animation, plan, ColorInterpolationSpace.SRGB)
        val frame = EvaluatedFrame(plan)
        measure("timeline.evaluate (one frame)") {
            evaluator.evaluate(0.42f, frame)
        }

        // ---- animated gradient interpolation (per-pair paint rebuild)
        val gradientA = BrushSpec.Linear(
            colors = listOf(Color(0xFF536DFE), Color(0xFF00C853), Color(0xFFD50000), Color(0xFFFF6D00)),
            stops = listOf(0f, 0.3f, 0.7f, 1f),
            startX = 0f, startY = 0f, endX = 24f, endY = 24f,
        )
        val gradientB = BrushSpec.Linear(
            colors = listOf(Color(0xFFAA00FF), Color(0xFF00B8D4), Color(0xFF00C853), Color(0xFFFF6D00)),
            stops = listOf(0f, 0.2f, 0.6f, 1f),
            startX = 4f, startY = 0f, endX = 20f, endY = 24f,
        )
        measure("gradient.lerp 4 stops") {
            GradientInterpolator.interpolate(gradientA, gradientB, 0.42f, ColorInterpolationSpace.SRGB)
        }

        // ---- path matching
        measure("matcher.geometry 4 paths") {
            PathMatcher.match(fromPrepared, toPrepared, PathMatchingStrategy.BY_GEOMETRY, emptyList())
        }
        measure("matcher.auto 4 paths") {
            PathMatcher.match(fromPrepared, toPrepared, PathMatchingStrategy.AUTO, emptyList())
        }

        // ---- correctness invariants
        val check = MorphPlanner.plan(fromPrepared, toPrepared, config)
        assertTrue(check.pairs.isNotEmpty())
        assertEquals(4, check.pairs.count { it.kind == com.imorpher.vectormorph.core.plan.PairKind.MORPH })
        val reduced = Subdivider.reduce(denseContour, 12)
        // reduce() stops early when the cheapest merge would exceed the tolerance, so the
        // result is bounded by the input, not guaranteed to reach the target exactly.
        assertTrue(reduced.segments.size in 12..denseContour.segments.size)
        assertEquals(sourceAligned.segments.size, packedA.size / 8)
        assertEquals(targetAligned.segments.size, packedB.size / 8)

        val text = report()
        println(text)
        val outFile = File("build/perf/core-report.txt")
        outFile.parentFile?.mkdirs()
        outFile.writeText(text)
    }

    @Test
    fun benchmarkPreparedVectorCachedKeyAndProfilesDoNotRegress() {
        // Guard the invariant the cache relies on: equal content has one key, distinct content
        // does not. This is cheap and protects the benchmark fixtures themselves.
        val a = VectorCompiler.compile(typicalFrom)
        val b = VectorCompiler.compile(typicalFrom)
        val c = VectorCompiler.compile(typicalTo)
        assertEquals(a.contentKey, b.contentKey)
        assertTrue(a.contentKey != c.contentKey)
        assertTrue(a.paths.isEmpty() == false)
        assertTrue(PreparedVector::class.java.isInstance(a))
    }
}
