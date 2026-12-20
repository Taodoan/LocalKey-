package com.kbtr.aikeyboard.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.kbtr.aikeyboard.ai.AiCoordinator
import com.kbtr.aikeyboard.data.AppPreferences
import com.kbtr.aikeyboard.data.EngineMode
import com.kbtr.aikeyboard.data.OnlineProvider
import kotlinx.coroutines.launch

@Composable
fun OnlineAiScreen() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences.getInstance(context) }
    val coordinator = remember { AiCoordinator.getInstance(context) }
    val settings by prefs.settings.collectAsState()
    val scope = rememberCoroutineScope()

    var showKey by remember { mutableStateOf(false) }
    var testInput by remember { mutableStateOf("ukm ok nha bro, chiều mai tầm 3h mik gửi file cho b check nhé") }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "Chọn chế độ chạy AI (Hybrid / Online / Offline), nhà cung cấp API và test tốc độ dịch.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Engine Mode Selector
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Chế độ chạy AI", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                EngineMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.engineMode == mode,
                            onClick = { prefs.setEngineMode(mode) },
                        )
                        Column(modifier = Modifier.padding(start = 4.dp)) {
                            Text(mode.labelVi, fontWeight = FontWeight.Medium)
                            Text(
                                mode.descVi,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // Provider Selector & Key Input
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Nhà cung cấp AI Online", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(OnlineProvider.entries) { provider ->
                        FilterChip(
                            selected = settings.onlineProvider == provider,
                            onClick = { prefs.setOnlineProvider(provider) },
                            label = { Text(provider.label) },
                        )
                    }
                }

                val activeProvider = settings.onlineProvider
                var apiKeyText by remember(activeProvider) { mutableStateOf(settings.apiKeyFor(activeProvider)) }
                var modelText by remember(activeProvider) { mutableStateOf(settings.modelFor(activeProvider)) }
                var baseUrlText by remember(activeProvider) { mutableStateOf(settings.customBaseUrl) }

                Text(
                    text = activeProvider.keyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = apiKeyText,
                    onValueChange = {
                        apiKeyText = it
                        prefs.setApiKey(activeProvider, it)
                    },
                    label = { Text("API Key (${activeProvider.label})") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Hiện/ẩn key",
                            )
                        }
                    },
                )

                if (activeProvider == OnlineProvider.CUSTOM) {
                    OutlinedTextField(
                        value = baseUrlText,
                        onValueChange = {
                            baseUrlText = it
                            prefs.setCustomBaseUrl(it)
                        },
                        label = { Text("Base URL (OpenAI Compatible / Ollama)") },
                        placeholder = { Text("https://openrouter.ai/api/v1 hoặc http://IP:11434/v1") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }

                Text("Model khuyên dùng:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(activeProvider.presetModels) { model ->
                        FilterChip(
                            selected = modelText == model,
                            onClick = {
                                modelText = model
                                prefs.setModel(activeProvider, model)
                            },
                            label = { Text(model) },
                        )
                    }
                }

                OutlinedTextField(
                    value = modelText,
                    onValueChange = {
                        modelText = it
                        prefs.setModel(activeProvider, it)
                    },
                    label = { Text("Tên model tùy chỉnh") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
        }

        // Quick latency test
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Test dịch & đo tốc độ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = testInput,
                    onValueChange = { testInput = it },
                    label = { Text("Câu tiếng Việt viết tắt / lóng") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        testing = true
                        testResult = ""
                        scope.launch {
                            val res = coordinator.translateOutgoing(testInput, emptyList())
                            testing = false
                            testResult = res.fold(
                                onSuccess = { "✅ ${it.text}\n\n(${it.engineLabel} • ${it.latencyMs} ms)" },
                                onFailure = { "❌ ${it.message}" },
                            )
                        }
                    },
                    enabled = !testing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (testing) {
                        CircularProgressIndicator(modifier = Modifier.height(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("⚡ Test Dịch Ngay")
                    }
                }
                if (testResult.isNotBlank()) {
                    Text(testResult, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}
