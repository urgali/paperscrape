package com.paperscrape.livewallpaper.engine

/**
 * **The salts the scene's seeds take** (decisions 143 and 146): a number `xor`ed into a seed that was the theme's alone,
 * so the same theme draws another sky, another street, other people. Every salt is 0 for the number 0, the theme's own
 * seeds unchanged; for any other number a well-spread word (a golden-ratio step and a mix, so 1 and 2 do not differ in one
 * bit).
 *
 * - **The sky and the far** ([skySalt]): the clouds, the birds, the rain and the snow, the falling leaves, the stars. The
 *   wallpaper hands in a number drawn from the scene's seed ([SceneState]), never the date: the sky is the same day after
 *   day (decision 146).
 * - **The street and the people** ([streetSalt]): who stands in the places among the houses and below the road, the
 *   buildings' colours and pieces, the people in them; each stretch of the endless street ([EndlessStreet]) hands in its
 *   own salt, the road's people and cars the scene's 0.
 * - **A stretch** ([stretchSalt]): each copy of a layer's two screens, numbered by the scroll alone ([GroundGeometry]'s
 *   `scrollTileBias`), takes a salt of its own from the scene's seed, the layer and the copy (decision 143): the street, the
 *   row below the road, the hills, the two mountain rows and the meadow each salt apart.
 *
 * Nothing here reads a clock.
 */
object SceneSalt {

    /** The salt the sky's and the far's seeds take for [n]: 0 for 0. */
    fun skySalt(n: Int): Int = if (n == 0) 0 else mix(n * GOLDEN + SKY)

    /** The salt the street's and the people's seeds take for [n]: 0 for 0, another word than [skySalt]'s. */
    fun streetSalt(n: Int): Int = if (n == 0) 0 else mix(n * GOLDEN + STREET)

    /** The layers a stretch is salted for ([stretchSalt]). */
    const val LAYER_STREET = 0x51
    const val LAYER_NEAR = 0x52
    const val LAYER_HILLS = 0x53
    const val LAYER_MOUNTAINS_BACK = 0x54
    const val LAYER_MOUNTAINS_FRONT = 0x55
    const val LAYER_GROUND = 0x56

    /** The salt of stretch [copy] of layer [layer] for the scene's seed [seed]: never 0. */
    fun stretchSalt(seed: Int, layer: Int, copy: Int): Int = mix(mix(seed * GOLDEN + layer) xor (copy * 0x2C1B3C6D + 0x297A2D39))

    private const val GOLDEN = -0x61c88647
    private const val SKY = 0x5C1E5
    private const val STREET = 0x57EE7

    /** A 32-bit mix (two multiply-xorshift rounds), never 0. */
    fun mix(v: Int): Int {
        var h = v
        h = h xor (h ushr 16)
        h *= -0x7a143595
        h = h xor (h ushr 13)
        h *= -0x3d4d51cb
        h = h xor (h ushr 16)
        return if (h == 0) 1 else h
    }
}
