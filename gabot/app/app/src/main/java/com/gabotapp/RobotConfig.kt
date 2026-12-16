package com.gabotapp

data class RobotConfig(
    val wheelSearchSpeed: Int = 15,
    val wheelCenteringSpeed: Int = 15,
    val shoulderLookSpeed: Int = 40,
    val approachSpeed: Int = 15,
    val lookDurationMs: Long = 400L,
    val searchDurationMs: Long = 350L,
    val centeringDurationMs: Long = 250L,
    val gotoApproachDurationMs: Long = 500L,
    val collectApproachDurationMs: Long = 350L,
    val grabDurationMs: Long = 500L,
    val cameraSettleMs: Long = 250L,
    val cameraCenterDeadZone: Float = 0.1f,
    val minimumVisionConfidence: Float = 0.25f,
    val maximumSearchAttempts: Int = 6,
    val maximumCollectCenterAttempts: Int = 8,
    val maximumCollectApproachAttempts: Int = 4,
    val maximumCollectVerifyAttempts: Int = 4,
    val failStopCommands: List<String> = DEFAULT_FAIL_STOP_COMMANDS
) {
    val cameraCenterLeft: Float
        get() = 0.5f - cameraCenterDeadZone

    val cameraCenterRight: Float
        get() = 0.5f + cameraCenterDeadZone

    init {
        require(wheelSearchSpeed > 0) { "wheelSearchSpeed must be positive" }
        require(wheelCenteringSpeed > 0) { "wheelCenteringSpeed must be positive" }
        require(shoulderLookSpeed > 0) { "shoulderLookSpeed must be positive" }
        require(approachSpeed > 0) { "approachSpeed must be positive" }
        require(lookDurationMs >= 0L) { "lookDurationMs must not be negative" }
        require(searchDurationMs >= 0L) { "searchDurationMs must not be negative" }
        require(centeringDurationMs >= 0L) { "centeringDurationMs must not be negative" }
        require(gotoApproachDurationMs >= 0L) { "gotoApproachDurationMs must not be negative" }
        require(collectApproachDurationMs >= 0L) { "collectApproachDurationMs must not be negative" }
        require(grabDurationMs >= 0L) { "grabDurationMs must not be negative" }
        require(cameraSettleMs >= 0L) { "cameraSettleMs must not be negative" }
        require(cameraCenterDeadZone in 0f..0.5f) {
            "cameraCenterDeadZone must be between 0.0 and 0.5"
        }
        require(minimumVisionConfidence in 0f..1f) {
            "minimumVisionConfidence must be between 0.0 and 1.0"
        }
        require(maximumSearchAttempts > 0) { "maximumSearchAttempts must be positive" }
        require(maximumCollectCenterAttempts > 0) {
            "maximumCollectCenterAttempts must be positive"
        }
        require(maximumCollectApproachAttempts > 0) {
            "maximumCollectApproachAttempts must be positive"
        }
        require(maximumCollectVerifyAttempts > 0) {
            "maximumCollectVerifyAttempts must be positive"
        }
        require(failStopCommands.isNotEmpty() && failStopCommands.none(String::isBlank)) {
            "failStopCommands must contain non-blank commands"
        }
    }

    companion object {
        val DEFAULT_FAIL_STOP_COMMANDS = listOf(
            "shoulder horizontal 0",
            "shoulder vertical 0",
            "wheels fb 0",
            "wheels rl 0",
            "wrist horizontal speed 0",
            "wrist vertical speed 0"
        )
    }
}
