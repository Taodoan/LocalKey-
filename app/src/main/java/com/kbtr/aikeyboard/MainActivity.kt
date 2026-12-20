package com.kbtr.aikeyboard

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.kbtr.aikeyboard.clipboard.ClipboardHistoryManager
import com.kbtr.aikeyboard.ui.HomeHubScreen
import com.kbtr.aikeyboard.ui.KbtrTheme
import com.kbtr.aikeyboard.ui.LayoutAndUtilitiesScreen
import com.kbtr.aikeyboard.ui.OfflineModelScreen
import com.kbtr.aikeyboard.ui.OnlineAiScreen
import com.kbtr.aikeyboard.ui.PlaygroundScreen
import com.kbtr.aikeyboard.ui.SettingsScreen
import com.kbtr.aikeyboard.ui.ThemeScreen

enum class SettingsDestination(val titleVi: String) {
    HOME("Kbtr AI Keyboard"),
    LANGUAGES("Ngôn ngữ & Kiểu gõ"),
    ONLINE_AI("AI Online & Chế độ dịch"),
    OFFLINE_MODEL("Model Local (Offline GGUF)"),
    THEME("Giao diện (Theme)"),
    LAYOUT_AND_UTILITIES("Bố cục, Cử chỉ & Tiện ích"),
    PLAYGROUND("Phòng chat thử nghiệm"),
}

class MainActivity : ComponentActivity() {

    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            ClipboardHistoryManager.getInstance(this).refreshFromSystem()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handlePermissionIntent(intent)
        setContent {
            KbtrTheme {
                KbtrSettingsApp()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePermissionIntent(intent)
    }

    fun requestMediaImagesPermission() {
        val manager = ClipboardHistoryManager.getInstance(this)
        if (!manager.hasMediaImagesPermission()) {
            mediaPermissionLauncher.launch(manager.requiredMediaPermission())
        } else {
            manager.refreshFromSystem()
        }
    }

    private fun handlePermissionIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_REQUEST_MEDIA_IMAGES, false) == true) {
            intent.removeExtra(EXTRA_REQUEST_MEDIA_IMAGES)
            requestMediaImagesPermission()
        }
    }

    companion object {
        const val EXTRA_REQUEST_MEDIA_IMAGES = "request_media_images"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KbtrSettingsApp() {
    var destination by rememberSaveable { mutableStateOf(SettingsDestination.HOME) }

    BackHandler(enabled = destination != SettingsDestination.HOME) {
        destination = SettingsDestination.HOME
    }

    Scaffold(
        topBar = {
            if (destination != SettingsDestination.HOME) {
                TopAppBar(
                    title = {
                        Text(
                            text = destination.titleVi,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { destination = SettingsDestination.HOME }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Quay lại",
                            )
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (destination) {
                SettingsDestination.HOME -> HomeHubScreen(onNavigate = { destination = it })
                SettingsDestination.LANGUAGES -> SettingsScreen()
                SettingsDestination.ONLINE_AI -> OnlineAiScreen()
                SettingsDestination.OFFLINE_MODEL -> OfflineModelScreen()
                SettingsDestination.THEME -> ThemeScreen()
                SettingsDestination.LAYOUT_AND_UTILITIES -> LayoutAndUtilitiesScreen()
                SettingsDestination.PLAYGROUND -> PlaygroundScreen()
            }
        }
    }
}
