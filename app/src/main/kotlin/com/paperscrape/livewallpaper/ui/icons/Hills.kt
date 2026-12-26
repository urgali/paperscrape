package com.paperscrape.livewallpaper.ui.icons

import androidx.compose.material.icons.materialIcon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path

/**
 * *Hills*' icon in the settings: a ground line under two round hills, the near one lower and in front, the far one taller
 * and behind it -- the scene's hills, so the row's icon is the thing of its row and not the *Mountains* row's Terrain
 * (decision 107), the drawing the maintainer approved (decision 161). In the 24 x 24 of a Material icon: the ground line
 * at y = 17 from x = 1 to 23; the near hill from x = 1 to 15, up to y = 11; the far hill from x = 7 to 23, up to y = 8.5,
 * its line beginning at (11.476, 11.754), where it comes out from behind the near hill. Each hill is two cubic curves,
 * level at the ground and level at the top; the far hill's first is drawn from where it comes out. One stroke 2 units
 * wide, with no fill, butt ends and mitred corners:
 * `Icon` tints the whole vector with the row's colour, the stroke too. The numbers are the approved drawing's, in its
 * order, and `HillsIconTest` holds them, call for call, with the stroke and the rows that draw it. Built at the first
 * call and kept.
 */
internal val Hills: ImageVector
    get() {
        _hills?.let { return it }
        return materialIcon(name = "PaperScrape.Hills") {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Butt,
                strokeLineJoin = StrokeJoin.Miter,
            ) {
                moveTo(1f, 17f)
                horizontalLineTo(23f)
                moveTo(1f, 17f)
                curveTo(4.5f, 17f, 4.5f, 11f, 8f, 11f)
                curveTo(11.5f, 11f, 11.5f, 17f, 15f, 17f)
                moveTo(11.476f, 11.754f)
                curveTo(12.34f, 10.008f, 13.315f, 8.5f, 15f, 8.5f)
                curveTo(19f, 8.5f, 19f, 17f, 23f, 17f)
            }
        }.also { _hills = it }
    }

private var _hills: ImageVector? = null
