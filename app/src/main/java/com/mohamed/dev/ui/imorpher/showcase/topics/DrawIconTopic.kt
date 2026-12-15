package com.mohamed.dev.ui.imorpher.showcase.topics

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.compose.DrawIcon
import com.imorpher.vectormorph.core.model.TimingMode
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.mohamed.dev.ui.imorpher.showcase.ApiSignature
import com.mohamed.dev.ui.imorpher.showcase.ConfigurationPanel
import com.mohamed.dev.ui.imorpher.showcase.CopySnippetButton
import com.mohamed.dev.ui.imorpher.showcase.LabeledSlider
import com.mohamed.dev.ui.imorpher.showcase.PairSuggestions
import com.mohamed.dev.ui.imorpher.showcase.SnippetGenerator
import com.mohamed.dev.ui.imorpher.showcase.PlaygroundControls
import com.mohamed.dev.ui.imorpher.showcase.PreviewTile
import com.mohamed.dev.ui.imorpher.showcase.ShowcaseCard
import com.mohamed.dev.ui.imorpher.showcase.ShowcaseCardHeader
import com.mohamed.dev.ui.imorpher.showcase.ShowcaseDropdown
import com.mohamed.dev.ui.imorpher.showcase.ShowcaseOptions
import com.mohamed.dev.ui.imorpher.showcase.ShowcaseRow
import com.mohamed.dev.ui.imorpher.showcase.ShowcaseState
import com.mohamed.dev.ui.imorpher.showcase.StrokeTravelChoice
import com.mohamed.dev.ui.imorpher.showcase.TintBuilders
import com.mohamed.dev.ui.imorpher.showcase.TintMode
import com.mohamed.dev.ui.imorpher.showcase.TopicHeader
import com.mohamed.dev.ui.imorpher.showcase.label
import com.mohamed.dev.ui.imorpher.showcase.resolveIcon
import com.mohamed.dev.ui.imorpher.showcase.toAlignment
import com.mohamed.dev.ui.imorpher.showcase.toAnimationSpec
import com.mohamed.dev.ui.imorpher.showcase.toConfiguration
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import androidx.compose.foundation.layout.size as layoutSize
import kotlin.math.roundToInt

/** A one-shot pen reveal with a replay control. */
@Composable
fun PenRevealShowcase() {
    var replayKey by remember { mutableIntStateOf(0) }
    val animation = remember {
        VectorAnimationSpec {
            allPaths {
                strokeReveal(
                    StrokeReveal.AlongPath(
                        StrokeReveal.StrokeTravel.Forward,
                        StrokeReveal.StrokeAnchor.Start,
                    ),
                    interval = 0f..1f,
                )
            }
        }
    }
    ShowcaseCard {
        ShowcaseCardHeader(
            number = "01",
            title = "Draw an icon with a pen",
            description = "Named paths get their own reveal interval, anchor, and direction.",
        )
        ShowcaseRow(
            preview = {
                key(replayKey) {
                    PreviewTile {
                        DrawIcon(
                            vector = resolveIcon("AlgorithmOutline"),
                            animation = animation,
                            animationSpec = tween(1100),
                            contentDescription = "Pen reveal icon",
                            modifier = Modifier,
                        )
                    }
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Every path strokes from its start anchor", fontWeight = FontWeight.SemiBold)
                Text(
                    "Timing follows geometric path length; replay to watch again.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { replayKey++ }) { Text("Replay") }
            }
        }
        ApiSignature("DrawIcon(vector, animation) + strokeReveal(StrokeReveal.AlongPath(...))")
    }
}

/** Draw-on with the fill sweeping in behind the pen: reveal(followWithFill = true). */
@Composable
fun FollowFillShowcase() {
    var replayKey by remember { mutableIntStateOf(0) }
    val animation = remember {
        VectorAnimationSpec {
            // AdditemSolid has a stroked path (index 0) and a filled path (index 1); scope
            // each effect to the path that owns the matching paint channel.
            pathIndex(0) {
                strokeReveal(
                    StrokeReveal.AlongPath(
                        StrokeReveal.StrokeTravel.Forward,
                        StrokeReveal.StrokeAnchor.Start,
                    ),
                    interval = 0f..0.65f,
                )
            }
            pathIndex(1) { fill(FillReveal.PathTraversal, interval = 0.35f..1f) }
        }
    }
    ShowcaseCard {
        ShowcaseCardHeader(
            number = "02",
            title = "Draw then fill",
            description = "reveal(followWithFill) draws the stroke and sweeps the fill in behind it.",
        )
        ShowcaseRow(
            preview = {
                key(replayKey) {
                    PreviewTile {
                        DrawIcon(
                            vector = resolveIcon("AdditemSolid"),
                            animation = animation,
                            animationSpec = tween(1500),
                            contentDescription = "Follow-fill icon",
                            modifier = Modifier,
                        )
                    }
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Stroke first, fill follows", fontWeight = FontWeight.SemiBold)
                Text(
                    "The fill trails the stroke by ~35% of the timeline and sweeps directionally.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { replayKey++ }) { Text("Replay") }
            }
        }
        ApiSignature("DrawIcon(vector, animation) + strokeReveal(...) + fill(FillReveal.PathTraversal)")
    }
}

/** Clip reveal over a clip-carrying demo icon: the inherited mask opens along an edge. */
@Composable
fun ClipRevealShowcase() {
    var replayKey by remember { mutableIntStateOf(0) }
    val animation = remember {
        VectorAnimationSpec {
            clipReveal(ClipReveal(ClipAxis.LEFT_TO_RIGHT), from = 0f, to = 1f)
        }
    }
    ShowcaseCard {
        ShowcaseCardHeader(
            number = "03",
            title = "Clip reveal",
            description = "clipReveal opens a named group's inherited mask along a directional edge.",
        )
        ShowcaseRow(
            preview = {
                key(replayKey) {
                    PreviewTile {
                        DrawIcon(
                            vector = resolveIcon("SealOutline"),
                            animation = animation,
                            animationSpec = tween(1400),
                            contentDescription = "Clip reveal icon",
                            modifier = Modifier,
                        )
                    }
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("SealOutline · left → right mask", fontWeight = FontWeight.SemiBold)
                Text(
                    "The vector's group clip grows from zero width to full coverage.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { replayKey++ }) { Text("Replay") }
            }
        }
        ApiSignature("DrawIcon(vector, animation) + clipReveal(ClipReveal(ClipAxis.LEFT_TO_RIGHT))")
    }
}

/** Global DrawIcon playground: anchor, direction, mode, duration, and tint, all live. */
@Composable
fun DrawIconPlayground(state: ShowcaseState) {
    var replayKey by remember { mutableIntStateOf(0) }
    val animation = remember(
        state.strokeTravelChoice, state.strokeAnchor, state.timing, state.staggerDelay,
        state.staggerOrder, state.strokeWidth,
    ) {
        VectorAnimationSpec {
            allPaths {
                draw(state.strokeReveal(), interval = 0f..1f)
                // Constant stroke-width track: the only supported way to override the
                // vector's authored width from the DSL.
                strokeWidth(from = state.strokeWidth, to = state.strokeWidth)
            }
            if (state.staggerDelay > 0f) stagger(state.staggerDelay, state.staggerOrder)
        }
    }
    ShowcaseCard {
        ShowcaseCardHeader(
            number = "GP",
            title = "DrawIcon playground",
            description = "Every draw parameter, live: icon, travel, anchor, duration, and tint.",
        )
        ShowcaseRow(
            preview = {
                key(replayKey, state.fromIconName, state.tintMode) {
                    DrawPreview(state = state, animation = animation)
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Text(state.fromIconName, fontWeight = FontWeight.SemiBold)
                Text(
                    "Changing any control replays the draw-on animation.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { replayKey++ }) { Text("Replay") }
            }
        }
        PlaygroundControls(state, secondIcon = false) {
            // DrawIcon animates a single vector: no second icon and no pair suggestions.
            // The shared panel owns every configuration knob including timing (DrawIcon
            // forwards its animationSpec to the auto-playing entry point).
            ConfigurationPanel(state, pathNames = PairSuggestions.pathNamesFor(state.fromIconName, state.fromIconName))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ShowcaseDropdown(
                    "Travel",
                    ShowcaseOptions.strokeTravelChoices,
                    state.strokeTravelChoice,
                    optionLabel = { it.label },
                ) { state.strokeTravelChoice = it }
                if (state.strokeTravelChoice != StrokeTravelChoice.OUTSIDE_IN) {
                    ShowcaseDropdown(
                        "Anchor",
                        ShowcaseOptions.strokeAnchors,
                        state.strokeAnchor,
                        optionLabel = { it.label() },
                    ) { state.strokeAnchor = it }
                }
            }
            LabeledSlider("Stroke width", state.strokeWidth, 0.5f..3f, "f") { state.strokeWidth = it }
            CopySnippetButton(SnippetGenerator.generate(state, SnippetGenerator.Target.DRAW_ICON))
        }
        ApiSignature("DrawIcon(vector, animation, tintFrom, tintTo, …)")
    }
}

/** One live DrawIcon wired to the shared playground state, honoring the tint mode. */
@Composable
private fun DrawPreview(state: ShowcaseState, animation: VectorAnimationSpec) {
    PreviewTile {
        val configuration = state.toConfiguration()
        val placement = state.toAlignment()
        val sized = Modifier.layoutSize(
            width = (state.iconWidthDp ?: 54f).dp,
            height = (state.iconHeightDp ?: 54f).dp,
        )
        val spec = state.toAnimationSpec()
        when (state.tintMode) {
            TintMode.NONE -> DrawIcon(
                vector = resolveIcon(state.fromIconName),
                animation = animation,
                animationSpec = spec,
                configuration = configuration,
                contentDescription = "Playground icon",
                modifier = sized,
                alignment = placement,
            )
            TintMode.SOLID -> DrawIcon(
                vector = resolveIcon(state.fromIconName),
                animation = animation,
                animationSpec = spec,
                configuration = configuration,
                tintFrom = TintBuilders.fromColor(state),
                tintTo = TintBuilders.toColor(state),
                contentDescription = "Playground icon",
                modifier = sized,
                alignment = placement,
            )
            TintMode.GRADIENT -> DrawIcon(
                vector = resolveIcon(state.fromIconName),
                animation = animation,
                animationSpec = spec,
                configuration = configuration,
                tintFrom = TintBuilders.fromBrush(state),
                tintTo = TintBuilders.toBrush(state),
                contentDescription = "Playground icon",
                modifier = sized,
                alignment = placement,
            )
        }
    }
}
