package com.gabotapp

class CommandPlanner(
    private val config: RobotConfig = RobotConfig()
) {
    fun plan(command: HighLevelCommand, state: RobotState): PlanningResult {
        if (!state.serialConnected) {
            return PlanningResult.Error("serial disconnected")
        }

        return when (command) {
            HighLevelCommand.Status -> PlanningResult.Complete("status")
            HighLevelCommand.Cancel -> PlanningResult.Complete("cancel")
            HighLevelCommand.Pause -> PlanningResult.Complete("pause")
            HighLevelCommand.Resume -> PlanningResult.Complete("resume")
            HighLevelCommand.Stop -> PlanningResult.Execute(
                CommandPlan(
                    label = "stop",
                    commands = SerialCommandExecutor.STOP_COMMANDS.map(::PlannedCommand)
                )
            )
            is HighLevelCommand.Look -> planLook(command)
            is HighLevelCommand.GoTo -> planVisionMovement(command, state, collect = false)
            is HighLevelCommand.Collect -> planCollect(command, state)
        }
    }

    private fun planLook(command: HighLevelCommand.Look): PlanningResult.Execute {
        if (command.direction == HighLevelCommand.Direction.CENTER) {
            return PlanningResult.Execute(
                CommandPlan(
                    label = "look center",
                    commands = listOf(PlannedCommand("shoulder horizontal 0"))
                )
            )
        }
        val speed = when (command.direction) {
            HighLevelCommand.Direction.LEFT -> -config.shoulderLookSpeed
            HighLevelCommand.Direction.RIGHT -> config.shoulderLookSpeed
            HighLevelCommand.Direction.CENTER -> 0
        }
        return PlanningResult.Execute(
            CommandPlan(
                label = "look ${command.direction.name.lowercase()}",
                commands = listOf(
                    PlannedCommand("shoulder horizontal $speed", config.lookDurationMs),
                    PlannedCommand("shoulder horizontal 0")
                )
            )
        )
    }

    private fun planVisionMovement(
        command: HighLevelCommand,
        state: RobotState,
        collect: Boolean
    ): PlanningResult {
        if (!state.cameraAvailable) {
            return PlanningResult.Error("camera unavailable")
        }

        val vision = state.visionResult
        if (!hasUsableVision(state, targetName(command))) {
            if (state.searchAttempts >= config.maximumSearchAttempts) {
                return PlanningResult.Error(
                    "object not found after ${config.maximumSearchAttempts} attempts"
                )
            }
            val direction = if (state.searchAttempts % 2 == 0) {
                config.wheelSearchSpeed
            } else {
                -config.wheelSearchSpeed
            }
            return PlanningResult.Execute(
                CommandPlan(
                    label = "search object",
                    commands = listOf(
                        PlannedCommand("wheels rl $direction", config.searchDurationMs),
                        PlannedCommand("wheels rl 0", config.cameraSettleMs)
                    ),
                    replanAfterCompletion = true,
                    countsAsSearchAttempt = true
                )
            )
        }

        if (vision.centerX < config.cameraCenterLeft) {
            return centeringPlan(-config.wheelCenteringSpeed, "center left")
        }
        if (vision.centerX > config.cameraCenterRight) {
            return centeringPlan(config.wheelCenteringSpeed, "center right")
        }

        val targetLabel = when (command) {
            is HighLevelCommand.Collect -> command.objectName
            is HighLevelCommand.GoTo -> command.objectName ?: command.target
            else -> "object"
        }
        val commands = mutableListOf(
            PlannedCommand("wheels rl 0"),
            PlannedCommand("wheels fb ${config.approachSpeed}", config.gotoApproachDurationMs),
            PlannedCommand("wheels fb 0")
        )
        if (collect) {
            commands += PlannedCommand("grab 0", config.grabDurationMs)
            commands += PlannedCommand("grab 1")
        }
        return PlanningResult.Execute(
            CommandPlan(
                label = if (collect) "collect $targetLabel" else "goto $targetLabel",
                commands = commands
            )
        )
    }

    private fun planCollect(command: HighLevelCommand.Collect, state: RobotState): PlanningResult {
        if (!state.cameraAvailable) {
            return PlanningResult.Error("camera unavailable")
        }

        return when (state.collectStage ?: CollectStage.SEARCH_OBJECT) {
            CollectStage.SEARCH_OBJECT -> planCollectSearch(command.objectName, state)
            CollectStage.CENTER_OBJECT -> planCollectCenter(command.objectName, state)
            CollectStage.APPROACH_OBJECT -> planCollectApproach(command.objectName, state)
            CollectStage.VERIFY_OBJECT -> planCollectVerify(command.objectName, state)
            CollectStage.GRAB_OBJECT -> planCollectGrab(command)
            CollectStage.DONE -> PlanningResult.Complete("collect ${command.objectName}")
        }
    }

    private fun planCollectSearch(targetName: String, state: RobotState): PlanningResult {
        if (hasUsableVision(state, targetName)) {
            return transitionCollectStage(
                label = "collect search object found",
                nextStage = CollectStage.CENTER_OBJECT
            )
        }
        if (state.searchAttempts >= config.maximumSearchAttempts) {
            return PlanningResult.Error(
                "object not found after ${config.maximumSearchAttempts} attempts"
            )
        }
        val direction = if (state.searchAttempts % 2 == 0) {
            config.wheelSearchSpeed
        } else {
            -config.wheelSearchSpeed
        }
        return PlanningResult.Execute(
            CommandPlan(
                label = "collect search object",
                commands = listOf(
                    PlannedCommand("wheels rl $direction", config.searchDurationMs),
                    PlannedCommand("wheels rl 0", config.cameraSettleMs)
                ),
                replanAfterCompletion = true,
                countsAsSearchAttempt = true,
                collectStageAfterCompletion = CollectStage.SEARCH_OBJECT
            )
        )
    }

    private fun planCollectCenter(targetName: String, state: RobotState): PlanningResult {
        if (!hasUsableVision(state, targetName)) {
            return transitionCollectStage(
                label = "collect lost object",
                nextStage = CollectStage.SEARCH_OBJECT
            )
        }
        if (isCentered(state.visionResult)) {
            return transitionCollectStage(
                label = "collect object centered",
                nextStage = CollectStage.APPROACH_OBJECT
            )
        }
        if (state.collectCenterAttempts >= config.maximumCollectCenterAttempts) {
            return PlanningResult.Error(
                "collect center iteration limit reached after " +
                    "${config.maximumCollectCenterAttempts} attempts"
            )
        }
        return if (state.visionResult.centerX < config.cameraCenterLeft) {
            collectCenteringPlan(-config.wheelCenteringSpeed, "collect center left")
        } else {
            collectCenteringPlan(config.wheelCenteringSpeed, "collect center right")
        }
    }

    private fun planCollectApproach(targetName: String, state: RobotState): PlanningResult {
        if (!hasUsableVision(state, targetName)) {
            return transitionCollectStage(
                label = "collect lost object before approach",
                nextStage = CollectStage.SEARCH_OBJECT
            )
        }
        if (!isCentered(state.visionResult)) {
            return transitionCollectStage(
                label = "collect object off center",
                nextStage = CollectStage.CENTER_OBJECT
            )
        }
        if (state.collectApproachAttempts >= config.maximumCollectApproachAttempts) {
            return PlanningResult.Error(
                "collect approach iteration limit reached after " +
                    "${config.maximumCollectApproachAttempts} attempts"
            )
        }
        return PlanningResult.Execute(
            CommandPlan(
                label = "collect approach object",
                commands = listOf(
                    PlannedCommand(
                        "wheels fb ${config.approachSpeed}",
                        config.collectApproachDurationMs
                    ),
                    PlannedCommand("wheels fb 0", config.cameraSettleMs)
                ),
                replanAfterCompletion = true,
                collectStageAfterCompletion = CollectStage.VERIFY_OBJECT,
                countsAsCollectApproachAttempt = true
            )
        )
    }

    private fun planCollectVerify(targetName: String, state: RobotState): PlanningResult {
        if (state.collectVerifyAttempts >= config.maximumCollectVerifyAttempts) {
            return PlanningResult.Error(
                "collect verify iteration limit reached after " +
                    "${config.maximumCollectVerifyAttempts} attempts"
            )
        }
        if (!hasUsableVision(state, targetName)) {
            return transitionCollectStage(
                label = "collect verify lost object",
                nextStage = CollectStage.SEARCH_OBJECT,
                countsAsVerifyAttempt = true
            )
        }
        if (!isCentered(state.visionResult)) {
            return transitionCollectStage(
                label = "collect verify off center",
                nextStage = CollectStage.CENTER_OBJECT,
                countsAsVerifyAttempt = true
            )
        }
        return transitionCollectStage(
            label = "collect verify object",
            nextStage = CollectStage.GRAB_OBJECT,
            countsAsVerifyAttempt = true
        )
    }

    private fun planCollectGrab(command: HighLevelCommand.Collect): PlanningResult.Execute =
        PlanningResult.Execute(
            CommandPlan(
                label = "collect grab ${command.objectName}",
                commands = listOf(
                    PlannedCommand("wheels fb 0"),
                    PlannedCommand("wheels rl 0"),
                    PlannedCommand("grab 0", config.grabDurationMs),
                    PlannedCommand("grab 1")
                ),
                replanAfterCompletion = true,
                collectStageAfterCompletion = CollectStage.DONE
            )
        )

    private fun centeringPlan(speed: Int, label: String) = PlanningResult.Execute(
        CommandPlan(
            label = label,
            commands = listOf(
                PlannedCommand("wheels rl $speed", config.centeringDurationMs),
                PlannedCommand("wheels rl 0", config.cameraSettleMs)
            ),
            replanAfterCompletion = true
        )
    )

    private fun collectCenteringPlan(speed: Int, label: String) = PlanningResult.Execute(
        CommandPlan(
            label = label,
            commands = listOf(
                PlannedCommand("wheels rl $speed", config.centeringDurationMs),
                PlannedCommand("wheels rl 0", config.cameraSettleMs)
            ),
            replanAfterCompletion = true,
            collectStageAfterCompletion = CollectStage.CENTER_OBJECT,
            countsAsCollectCenterAttempt = true
        )
    )

    private fun transitionCollectStage(
        label: String,
        nextStage: CollectStage,
        countsAsVerifyAttempt: Boolean = false
    ) = PlanningResult.Execute(
        CommandPlan(
            label = label,
            commands = emptyList(),
            replanAfterCompletion = true,
            collectStageAfterCompletion = nextStage,
            countsAsCollectVerifyAttempt = countsAsVerifyAttempt
        )
    )

    private fun hasUsableVision(state: RobotState, targetName: String?): Boolean =
        state.visionResult.objectVisible &&
            state.visionResult.confidence >= config.minimumVisionConfidence &&
            targetMatchesVision(targetName, state.visionResult.objectName)

    private fun isCentered(vision: VisionModule.Result): Boolean =
        vision.centerX >= config.cameraCenterLeft && vision.centerX <= config.cameraCenterRight

    private fun targetName(command: HighLevelCommand): String? = when (command) {
        is HighLevelCommand.Collect -> command.objectName
        is HighLevelCommand.GoTo -> command.objectName ?: command.target
        else -> null
    }

    private fun targetMatchesVision(targetName: String?, detectedName: String?): Boolean {
        if (targetName.isNullOrBlank() || detectedName.isNullOrBlank()) {
            return true
        }
        val expectedProfile = targetToProfile(targetName) ?: return true
        return detectedName.equals(expectedProfile, ignoreCase = true)
    }

    private fun targetToProfile(targetName: String): String? =
        when (targetName.trim().lowercase()) {
            "object", "visible_object", "target", "any" -> null
            "apple", "red", "apple_red" -> "apple_red"
            "cube", "blue", "cube_blue" -> "cube_blue"
            "marker", "green", "marker_green" -> "marker_green"
            else -> targetName.trim().lowercase()
        }

}
