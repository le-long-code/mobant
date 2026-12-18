package com.example.ui.viewmodel

import com.example.capture.LiveCaptureState
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity

data class TutorialUiState(
    val projects: List<TutorialProjectEntity> = emptyList(),
    val allSteps: List<TutorialStepEntity> = emptyList(),
    val selectedProject: TutorialProjectEntity? = null,
    val selectedProjectSteps: List<TutorialStepEntity> = emptyList(),
    val selectedStep: TutorialStepEntity? = null,
    val isImporting: Boolean = false,
    val liveCapture: LiveCaptureState = LiveCaptureState(),
)
