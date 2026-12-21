package com.example.core.miniapp

import kotlinx.coroutines.flow.StateFlow

/**
 * Standardized state-holder contract implemented by all MOBANT mini-app controllers.
 * Ensures every feature exposes a lifecycle-collectable [StateFlow] under the same property name.
 */
interface MiniAppController<out S> {
    val uiState: StateFlow<S>
}
