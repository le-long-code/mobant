package com.example.core.di

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.example.core.session.SessionManager
import com.example.data.repository.BrowserRepository
import com.example.data.repository.McpRepository
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import java.lang.ref.WeakReference

/**
 * Lightweight constructor-DI container providing shared singleton repositories
 * across Activities, ViewModels, and Services without requiring a heavy DI framework.
 */
interface AppContainer {
    val sessionManager: SessionManager
    val mobantRepository: MobantRepository
    val tutorialRepository: TutorialRepository
    val browserRepository: BrowserRepository
    val mcpRepository: McpRepository

    companion object {
        @Volatile
        private var instance: DefaultAppContainer? = null

        fun get(context: Context): AppContainer {
            val appContext = context.applicationContext
            val existing = instance
            if (existing != null && existing.matchesContext(appContext)) {
                return existing
            }
            return synchronized(this) {
                val rechecked = instance
                if (rechecked != null && rechecked.matchesContext(appContext)) {
                    rechecked
                } else {
                    DefaultAppContainer(appContext).also { instance = it }
                }
            }
        }

        @VisibleForTesting
        fun resetForTesting() {
            synchronized(this) {
                instance = null
            }
        }
    }
}

class DefaultAppContainer(private val appContext: Context) : AppContainer {
    private val contextRef = WeakReference(appContext)

    internal fun matchesContext(candidate: Context): Boolean = contextRef.get() === candidate

    override val sessionManager: SessionManager by lazy {
        SessionManager(appContext)
    }

    override val mobantRepository: MobantRepository by lazy {
        MobantRepository(appContext, sessionManager = sessionManager)
    }

    override val tutorialRepository: TutorialRepository by lazy {
        TutorialRepository(appContext, sessionManager = sessionManager)
    }

    override val browserRepository: BrowserRepository by lazy {
        BrowserRepository(appContext, sessionManager = sessionManager)
    }

    override val mcpRepository: McpRepository by lazy {
        McpRepository(appContext, sessionManager = sessionManager)
    }
}
