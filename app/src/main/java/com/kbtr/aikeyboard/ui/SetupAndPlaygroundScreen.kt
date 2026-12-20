package com.kbtr.aikeyboard.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kbtr.aikeyboard.context.KbtrAccessibilityService

fun isKbtrReady(imeEnabled: Boolean, imeSelected: Boolean, a11yEnabled: Boolean): Boolean =
    imeEnabled && imeSelected && a11yEnabled

@Composable
fun SetupStatusBanner(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDark = isSystemInDarkTheme()

    var isImeEnabled by remember { mutableStateOf(checkImeEnabled(context)) }
    var isImeSelected by remember { mutableStateOf(checkImeSelected(context)) }
    var isA11yEnabled by remember { mutableStateOf(checkAccessibilityEnabled(context)) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isImeEnabled = checkImeEnabled(context)
                isImeSelected = checkImeSelected(context)
                isA11yEnabled = checkAccessibilityEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val ready = isKbtrReady(isImeEnabled, isImeSelected, isA11yEnabled)
    var expanded by remember(ready) { mutableStateOf(!ready) }

    val readyBg = if (isDark) Color(0xFF064E3B).copy(alpha = 0.55f) else Color(0xFFECFDF5)
    val readyBorder = Color(0xFF10B981).copy(alpha = 0.45f)
    val readyTextColor = if (isDark) Color(0xFFA7F3D0) else Color(0xFF065F46)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (ready) readyBg else MaterialTheme.colorScheme.surface,
        ),
        border = if (ready) BorderStroke(1.dp, readyBorder) else null,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = if (ready && !expanded) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (ready) {
                        "✅ Bàn phím Kbtr đã sẵn sàng"
                    } else {
                        "Thiết lập nhanh (3 bước)"
                    },
                    style = if (ready && !expanded) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (ready) readyTextColor else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = if (expanded) "Thu gọn" else "Mở rộng",
                        tint = if (ready) readyTextColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SetupStepRow(
                        done = isImeEnabled,
                        title = "1. Bật bàn phím Kbtr",
                        subtitle = "Cho phép Kbtr xuất hiện trong danh sách bàn phím Android",
                        buttonLabel = if (isImeEnabled) "Đã bật" else "Mở Cài đặt",
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                        },
                    )

                    SetupStepRow(
                        done = isImeSelected,
                        title = "2. Chọn Kbtr làm bàn phím gõ",
                        subtitle = "Chuyển sang bàn phím Kbtr AI để dùng ngay",
                        buttonLabel = if (isImeSelected) "Đang dùng" else "Chọn bàn phím",
                        onClick = {
                            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                            imm.showInputMethodPicker()
                        },
                    )

                    SetupStepRow(
                        done = isA11yEnabled,
                        title = "3. Bật Đọc ngữ cảnh Chat",
                        subtitle = "Tự đọc tin nhắn đối phương để dịch chuẩn xưng hô & gợi ý trả lời",
                        buttonLabel = if (isA11yEnabled) "Đã bật" else "Bật Trợ năng",
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                    )

                    if (!isA11yEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF2D2212))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Nếu Android báo \"Ứng dụng đã bị từ chối cấp quyền\":",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFFBBF24),
                            )
                            Text(
                                text = "• Bước A: Bấm nút [Gỡ hạn chế] bên dưới → chạm dấu 3 chấm (⋮) góc trên phải (hoặc kéo xuống cuối trên Xiaomi / HyperOS) → chọn \"Cho phép cài đặt bị hạn chế\".\n• Bước B: Quay lại bấm [Bật Trợ năng] → Ứng dụng đã tải xuống → Kbtr AI Keyboard → Bật.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFDE68A),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:${context.packageName}"),
                                            ),
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("1. Gỡ hạn chế")
                                }
                                Button(
                                    onClick = {
                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("2. Bật Trợ năng")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class SampleMessage(val fromPartner: Boolean, val text: String)

private data class SampleScenario(val title: String, val messages: List<SampleMessage>)

private val SCENARIOS = listOf(
    SampleScenario(
        title = "🇺🇸 Khách hàng Anh",
        messages = listOf(
            SampleMessage(true, "Hey bro, could we push tomorrow's call to 3 PM? My morning is packed."),
            SampleMessage(false, "Sure, 3 PM works for me!"),
            SampleMessage(true, "Awesome! Also, do you have the updated quote ready?"),
        ),
    ),
    SampleScenario(
        title = "🇨🇳 Shop / Bạn Trung",
        messages = listOf(
            SampleMessage(true, "你好呀！这件衣服现在还有L码，明天可以发货哦。"),
            SampleMessage(true, "如果你买两件的话，我可以给你包邮。"),
        ),
    ),
    SampleScenario(
        title = "🇯🇵 Đồng nghiệp Nhật",
        messages = listOf(
            SampleMessage(true, "お疲れ様です！先ほどの資料、確認していただけましたか？"),
            SampleMessage(true, "急ぎではないので、明日中にお返事いただければ大丈夫です。"),
        ),
    ),
    SampleScenario(
        title = "🇰🇷 Bạn Hàn Quốc",
        messages = listOf(
            SampleMessage(true, "야 오늘 저녁에 시간 돼? 새로 생긴 쌀국수 집 가자!"),
            SampleMessage(false, "오 좋아 몇 시에 만날까?"),
            SampleMessage(true, "7시쯤 어때? 거기 웨이팅 좀 있대."),
        ),
    ),
)

@Composable
fun PlaygroundScreen() {
    var scenarioIdx by remember { mutableIntStateOf(0) }
    val chatMessages = remember { mutableStateListOf<SampleMessage>().apply { addAll(SCENARIOS[0].messages) } }
    var draft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Phòng Chat Thử Nghiệm",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Chạm vào ô nhập tin nhắn bên dưới để mở bàn phím Kbtr, bấm [🌐] đổi nhanh VI / EN / 拼音, bấm [Dịch] để gõ tự dịch đồng bộ kiểu Gboard, hoặc bấm [💬 Chat] để đọc ngữ cảnh và gợi ý trả lời!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SCENARIOS.indices.toList()) { idx ->
                        FilterChip(
                            selected = scenarioIdx == idx,
                            onClick = {
                                scenarioIdx = idx
                                chatMessages.clear()
                                chatMessages.addAll(SCENARIOS[idx].messages)
                            },
                            label = { Text(SCENARIOS[idx].title) },
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    chatMessages.forEach { msg ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (msg.fromPartner) Arrangement.Start else Arrangement.End,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (msg.fromPartner) MaterialTheme.colorScheme.surfaceVariant
                                        else MaterialTheme.colorScheme.primary,
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = msg.text,
                                    color = if (msg.fromPartner) MaterialTheme.colorScheme.onSurface else Color.White,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Chạm để test bàn phím Kbtr...") },
                        singleLine = false,
                        maxLines = 3,
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            if (draft.isNotBlank()) {
                                chatMessages.add(SampleMessage(false, draft.trim()))
                                draft = ""
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Gửi thử")
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SetupStepRow(
    done: Boolean,
    title: String,
    subtitle: String,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (done) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (done) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (done) {
            OutlinedButton(onClick = onClick) { Text(buttonLabel) }
        } else {
            Button(onClick = onClick) { Text(buttonLabel) }
        }
    }
}

private fun checkImeEnabled(context: Context): Boolean {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return false
    return imm.enabledInputMethodList.any { it.packageName == context.packageName }
}

private fun checkImeSelected(context: Context): Boolean {
    val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
    return current.startsWith(context.packageName)
}

private fun checkAccessibilityEnabled(context: Context): Boolean {
    val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
    val enabled = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
    return enabled.any {
        it.resolveInfo?.serviceInfo?.packageName == context.packageName &&
            it.resolveInfo?.serviceInfo?.name == KbtrAccessibilityService::class.java.name
    }
}
