package com.paperscrape.livewallpaper.ui.icons

import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * *Birds*' icon in the settings: the scene's own swallow, seen from the side with its wings half raised
 * (`tools/assets/sources/svg/bird_swallow_1.svg`), one of the settings' two icons that are not Material's, *Hills*' the
 * other: each is the thing of its row (decision 107). Its 4 papers -- the far wing, the tail, the body, the near wing --
 * in one colour, as an icon is drawn, level, [SWALLOW_SPAN] wide from x = 1 and centred on y = 12 in the 24 x 24 of a
 * Material icon, so it stands as wide as its neighbours. **Generated** by `tools/assets/birds/build_birds.py` from the
 * drawing's points (`SwallowIconTest` works them out again): a redraw of the bird is a redraw of the icon.
 */
internal val Swallow: ImageVector
    get() {
        _swallow?.let { return it }
        return materialIcon(name = "PaperScrape.Swallow") {
            materialPath {
                moveTo(18.826f, 14.260f)
                lineTo(17.995f, 12.049f)
                lineTo(16.528f, 9.962f)
                lineTo(14.813f, 8.041f)
                lineTo(13.294f, 6.744f)
                lineTo(12.142f, 5.571f)
                lineTo(12.870f, 7.374f)
                lineTo(13.366f, 9.533f)
                lineTo(14.120f, 11.796f)
                lineTo(14.787f, 14.239f)
                lineTo(15.314f, 16.068f)
                close()
            }
            materialPath {
                moveTo(10.313f, 16.342f)
                lineTo(4.048f, 14.312f)
                lineTo(1.449f, 13.903f)
                lineTo(5.763f, 16.109f)
                lineTo(3.464f, 18.041f)
                lineTo(1.000f, 18.418f)
                lineTo(6.672f, 17.612f)
                lineTo(10.303f, 17.592f)
                close()
            }
            materialPath {
                moveTo(9.234f, 16.429f)
                lineTo(12.328f, 15.309f)
                lineTo(15.866f, 14.931f)
                lineTo(18.583f, 14.787f)
                lineTo(20.293f, 15.190f)
                lineTo(21.285f, 15.810f)
                lineTo(23.000f, 16.269f)
                lineTo(21.419f, 16.626f)
                lineTo(20.154f, 17.607f)
                lineTo(16.894f, 18.429f)
                lineTo(12.932f, 18.139f)
                lineTo(9.854f, 17.478f)
                close()
            }
            materialPath {
                moveTo(17.308f, 14.281f)
                lineTo(16.285f, 12.302f)
                lineTo(14.844f, 10.551f)
                lineTo(12.736f, 9.125f)
                lineTo(11.083f, 8.092f)
                lineTo(9.595f, 7.436f)
                lineTo(10.381f, 8.717f)
                lineTo(11.378f, 10.928f)
                lineTo(12.096f, 13.072f)
                lineTo(12.710f, 15.267f)
                lineTo(13.490f, 16.931f)
                close()
            }
        }.also { _swallow = it }
    }

private var _swallow: ImageVector? = null

/** How wide the swallow stands in the icon's 24 units. */
internal const val SWALLOW_SPAN = 22f
