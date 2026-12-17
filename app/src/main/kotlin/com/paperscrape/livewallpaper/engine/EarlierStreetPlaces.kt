package com.paperscrape.livewallpaper.engine

/**
 * **Street 0 of each built-in theme as earlier builds planned it**, the places among the houses before the streets' plan
 * stopped keeping room for the street's parasols (decision 137): each place's
 * `tileFractionX`, deepest first, the float's exact bits with the decimal beside it. A built-in theme saved from the
 * gallery stores its street 0 with its places where the plan put them, so a theme saved before is recognised by these
 * ([StorefrontStreet.builtInStreetOf]) and its buildings keep the colours and people the built-in theme gives them.
 * Written by hand once and never generated: these are what those saves hold.
 */
internal object EarlierStreetPlaces {
    val SHOP_X: Map<String, FloatArray> = mapOf(
        "sunset" to floatArrayOf(Float.fromBits(0x3ed47ae1) /* 0.415 */, Float.fromBits(0x3f2e147b) /* 0.68 */, Float.fromBits(0x3d75c28f) /* 0.06 */, Float.fromBits(0x3f5ae148) /* 0.855 */, Float.fromBits(0x3e828f5c) /* 0.255 */),
        "autumn" to floatArrayOf(Float.fromBits(0x3f3851ec) /* 0.72 */, Float.fromBits(0x3eeb851f) /* 0.46 */, Float.fromBits(0x3f59999a) /* 0.85 */, Float.fromBits(0x3da3d70a) /* 0.08 */, Float.fromBits(0x3e8f5c29) /* 0.28 */),
        "winter" to floatArrayOf(Float.fromBits(0x3f6ccccd) /* 0.925 */, Float.fromBits(0x3ef851ec) /* 0.485 */, Float.fromBits(0x3dae147b) /* 0.085 */, Float.fromBits(0x3e91eb85) /* 0.285 */, Float.fromBits(0x3f251eb8) /* 0.645 */),
        "desert" to floatArrayOf(Float.fromBits(0x3f50a3d7) /* 0.815 */, Float.fromBits(0x3ed70a3d) /* 0.42 */, Float.fromBits(0x3f2147ae) /* 0.63 */, Float.fromBits(0x3ccccccd) /* 0.025 */, Float.fromBits(0x3e5c28f6) /* 0.215 */),
        "christmas" to floatArrayOf(Float.fromBits(0x3d4ccccd) /* 0.05 */, Float.fromBits(0x3e7ae148) /* 0.245 */, Float.fromBits(0x3f5851ec) /* 0.845 */, Float.fromBits(0x3ee147ae) /* 0.44 */, Float.fromBits(0x3f251eb8) /* 0.645 */),
        "new_year" to floatArrayOf(Float.fromBits(0x3e9eb852) /* 0.31 */, Float.fromBits(0x3f0147ae) /* 0.505 */, Float.fromBits(0x3f333333) /* 0.7 */, Float.fromBits(0x3c23d70a) /* 0.01 */, Float.fromBits(0x3e23d70a) /* 0.16 */),
        "beach" to floatArrayOf(Float.fromBits(0x3d0f5c29) /* 0.035 */, Float.fromBits(0x3e7ae148) /* 0.245 */, Float.fromBits(0x3f570a3d) /* 0.84 */, Float.fromBits(0x3ed1eb85) /* 0.41 */, Float.fromBits(0x3f200000) /* 0.625 */),
        "city" to floatArrayOf(Float.fromBits(0x3f7851ec) /* 0.97 */, Float.fromBits(0x3f30a3d7) /* 0.69 */, Float.fromBits(0x3e051eb8) /* 0.13 */, Float.fromBits(0x3ea8f5c3) /* 0.33 */, Float.fromBits(0x3f07ae14) /* 0.53 */),
        "tundra" to floatArrayOf(Float.fromBits(0x3eab851f) /* 0.335 */, Float.fromBits(0x3f466666) /* 0.775 */, Float.fromBits(0x3efd70a4) /* 0.495 */, Float.fromBits(0x3e0a3d71) /* 0.135 */, Float.fromBits(0x3f68f5c3) /* 0.91 */),
        "easter" to floatArrayOf(Float.fromBits(0x3d3851ec) /* 0.045 */, Float.fromBits(0x3e75c28f) /* 0.24 */, Float.fromBits(0x3f5851ec) /* 0.845 */, Float.fromBits(0x3edeb852) /* 0.435 */, Float.fromBits(0x3f23d70a) /* 0.64 */),
        "halloween" to floatArrayOf(Float.fromBits(0x3d23d70a) /* 0.04 */, Float.fromBits(0x3f23d70a) /* 0.64 */, Float.fromBits(0x3e75c28f) /* 0.24 */, Float.fromBits(0x3f570a3d) /* 0.84 */, Float.fromBits(0x3ee147ae) /* 0.44 */),
        "spring" to floatArrayOf(Float.fromBits(0x3e6147ae) /* 0.22 */, Float.fromBits(0x3f1eb852) /* 0.62 */, Float.fromBits(0x3ed9999a) /* 0.425 */, Float.fromBits(0x3d3851ec) /* 0.045 */, Float.fromBits(0x3f4e147b) /* 0.805 */),
    )
}
