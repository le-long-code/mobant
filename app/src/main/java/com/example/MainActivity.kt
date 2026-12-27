package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MobantApp
import com.example.ui.theme.MobantTheme
import com.example.ui.viewmodel.MobantViewModel

class MainActivity : FragmentActivity() {

    private val mobantViewModel: MobantViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        mobantViewModel.handleIncomingIntent(intent)
        setContent {
            val uiState by mobantViewModel.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val useDark = uiState.darkThemeOverride ?: systemDark

            MobantTheme(darkTheme = useDark) {
                MobantApp(
                    viewModel = mobantViewModel,
                    isDarkTheme = useDark,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        mobantViewModel.handleIncomingIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        mobantViewModel.checkAutoLockIfIdle()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        mobantViewModel.recordSessionActivity()
    }
}
