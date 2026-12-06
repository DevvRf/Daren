package com.gamespace.app

/** Pure state policy for automatic overlay recovery; kept independent from Android storage. */
internal data class OverlayRecoveryState(
    val activeGameId: String? = null,
    val dismissedGameId: String? = null,
) {
    fun beginGame(profileId: String): OverlayRecoveryState =
        if (activeGameId == profileId) this else OverlayRecoveryState(profileId, null)

    fun dismissCurrent(): OverlayRecoveryState =
        activeGameId?.let { copy(dismissedGameId = it) } ?: this

    fun allowCurrent(): OverlayRecoveryState = copy(dismissedGameId = null)

    fun shouldRecover(profileId: String): Boolean =
        activeGameId == profileId && dismissedGameId != profileId

    fun endGame(): OverlayRecoveryState = OverlayRecoveryState()
}
