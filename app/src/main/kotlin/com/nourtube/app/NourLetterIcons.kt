package com.nourtube.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * NourTube2: the four bottom-bar icons are the letters N O U R, each with a mark for its screen:
 * N with a roof (Home), O as a globe (Browser), U with a play triangle (Videos), R with a TV
 * antenna (Live TV). Stroke-only, so the bar's tint colours them.
 */
object NourLetterIcons {
    private fun icon(name: String, build: androidx.compose.ui.graphics.vector.ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(build).build()

    private fun androidx.compose.ui.graphics.vector.ImageVector.Builder.line(
        block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
    ) {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    /** N with a roof on top. */
    val N: ImageVector by lazy {
        icon("NourN") {
            line { moveTo(6f, 21f); verticalLineTo(10f); lineTo(18f, 21f); verticalLineTo(10f) }
            line { moveTo(3.5f, 8f); lineTo(12f, 2.5f); lineTo(20.5f, 8f) }
        }
    }

    /** O drawn as a globe. */
    val O: ImageVector by lazy {
        icon("NourO") {
            line {
                moveTo(3f, 12f)
                arcToRelative(9f, 9f, 0f, true, false, 18f, 0f)
                arcToRelative(9f, 9f, 0f, true, false, -18f, 0f)
            }
            line { moveTo(3f, 12f); horizontalLineTo(21f) }
            line {
                moveTo(12f, 3f)
                curveTo(8f, 7f, 8f, 17f, 12f, 21f)
                curveTo(16f, 17f, 16f, 7f, 12f, 3f)
            }
        }
    }

    /** U with a play triangle inside. */
    val U: ImageVector by lazy {
        icon("NourU") {
            line {
                moveTo(5f, 3.5f); verticalLineTo(13f)
                arcToRelative(7f, 7f, 0f, false, false, 14f, 0f)
                verticalLineTo(3.5f)
            }
            line { moveTo(10f, 9f); lineTo(10f, 15f); lineTo(15f, 12f); close() }
        }
    }

    /** R with a TV antenna (a V with a dot) on top. */
    val R: ImageVector by lazy {
        icon("NourR") {
            line {
                moveTo(6f, 21f); verticalLineTo(9f); horizontalLineTo(13f)
                arcToRelative(3.8f, 3.8f, 0f, false, true, 0f, 7.6f)
                horizontalLineTo(6f)
            }
            line { moveTo(13f, 16.6f); lineTo(18f, 21f) }
            line { moveTo(8f, 2f); lineTo(11f, 6f); lineTo(14f, 2f) }
            line { moveTo(10.2f, 12.8f); horizontalLineTo(10.3f) }
        }
    }
}
