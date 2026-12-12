package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class OnboardingStep(
    val badge: String,
    val title: String,
    val description: String,
    val tip: String
)

private val onboardingSteps = listOf(
    OnboardingStep(
        badge = "STEP 01 · 频率精调",
        title = "毫秒间隔与点击频率联动",
        description = "支持 5ms ~ 60000ms 毫秒级自定义间隔（最高 200 CPS），与每秒点击次数实时双向联动，并可自由切换单点连击或多点循环。",
        tip = "小贴士：搭配「定时倒计时」或「定次停止」，到点自动停止更省心。"
    ),
    OnboardingStep(
        badge = "STEP 02 · 防检测引擎",
        title = "随机坐标偏移 + 时间抖动",
        description = "开启防检测后，每次点击都会在设定的圆形散射半径内随机微调落点，并叠加毫秒级节奏抖动，模拟自然人工触控。",
        tip = "小贴士：画布上虚线圆环会实时预览偏移范围，方便精准校准。"
    ),
    OnboardingStep(
        badge = "STEP 03 · 悬浮与隐身",
        title = "可拖拽悬浮面板与隐身隐藏",
        description = "自由拖动悬浮操作面板，一键启停、增删靶点或快速切换方案；开启「隐身」模式后立即隐藏控制栏，录屏与操作零遮挡。",
        tip = "小贴士：隐身后轻触画布右上角半透明恢复标签，随时唤回面板。"
    ),
    OnboardingStep(
        badge = "STEP 04 · 本地与云端",
        title = "免登录即用 · 可选云端备份",
        description = "无需登录即可在本地保存并切换多套配置方案，支持导入/导出 JSON 文件共享；登录 Google 账号后可自动备份至云端同步。",
        tip = "小贴士：随时可在「设置诊断」中一键恢复所有默认参数。"
    )
)

@Composable
fun OnboardingOverlay(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    var currentStep by remember { mutableIntStateOf(0) }

    BackHandler(onBack = onFinish)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = onboardingSteps[currentStep].badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(
                        onClick = onFinish,
                        modifier = Modifier.testTag("onboarding_skip_button")
                    ) {
                        Text("跳过引导")
                    }
                }

                // Animated Vector Illustration Stage
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(targetState = currentStep, label = "onboarding_anim") { step ->
                        OnboardingStepAnimation(
                            stepIndex = step,
                            primaryColor = MaterialTheme.colorScheme.primary,
                            secondaryColor = MaterialTheme.colorScheme.secondary,
                            tertiaryColor = MaterialTheme.colorScheme.tertiary,
                            gridColor = MaterialTheme.colorScheme.outlineVariant
                        )
                    }
                }

                val stepData = onboardingSteps[currentStep]
                Text(
                    text = stepData.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = stepData.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = stepData.tip,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Step Indicators
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    onboardingSteps.indices.forEach { idx ->
                        val active = idx == currentStep
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .size(width = if (active) 24.dp else 8.dp, height = 8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (currentStep > 0) {
                        OutlinedButton(
                            onClick = { currentStep -= 1 },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("onboarding_prev_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("上一步")
                        }
                    }
                    Button(
                        onClick = {
                            if (currentStep < onboardingSteps.lastIndex) {
                                currentStep += 1
                            } else {
                                onFinish()
                            }
                        },
                        modifier = Modifier
                            .weight(1.4f)
                            .height(48.dp)
                            .testTag("onboarding_next_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            if (currentStep < onboardingSteps.lastIndex) "下一步" else "开始体验"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingStepAnimation(
    stepIndex: Int,
    primaryColor: Color,
    secondaryColor: Color,
    tertiaryColor: Color,
    gridColor: Color
) {
    val transition = rememberInfiniteTransition(label = "guide_motion")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_progress"
    )
    val swing by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "swing_progress"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width / 2f
        val cy = size.height / 2f

        // Subtle technical micro-grid
        val stepPx = 28.dp.toPx()
        var x = stepPx
        while (x < size.width) {
            drawLine(gridColor.copy(alpha = 0.25f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            x += stepPx
        }
        var y = stepPx
        while (y < size.height) {
            drawLine(gridColor.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += stepPx
        }

        when (stepIndex) {
            0 -> {
                // Step 1: High-frequency pulse rings + cadence bars
                val maxR = size.minDimension * 0.38f
                val r1 = maxR * progress
                val r2 = maxR * ((progress + 0.5f) % 1f)
                drawCircle(primaryColor.copy(alpha = 1f - progress), radius = r1, center = Offset(cx, cy), style = Stroke(width = 3.dp.toPx()))
                drawCircle(secondaryColor.copy(alpha = 1f - ((progress + 0.5f) % 1f)), radius = r2, center = Offset(cx, cy), style = Stroke(width = 2.dp.toPx()))
                drawCircle(primaryColor, radius = 14.dp.toPx(), center = Offset(cx, cy))
                drawCircle(Color.White, radius = 5.dp.toPx(), center = Offset(cx, cy))
            }
            1 -> {
                // Step 2: Anti-detection circular scatter zone with hopping hit dots
                val zoneRadius = size.minDimension * 0.34f
                drawCircle(
                    color = secondaryColor.copy(alpha = 0.14f),
                    radius = zoneRadius,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = secondaryColor,
                    radius = zoneRadius,
                    center = Offset(cx, cy),
                    style = Stroke(
                        width = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                    )
                )
                // Crosshair center
                drawLine(primaryColor, Offset(cx - 12.dp.toPx(), cy), Offset(cx + 12.dp.toPx(), cy), strokeWidth = 2.dp.toPx())
                drawLine(primaryColor, Offset(cx, cy - 12.dp.toPx()), Offset(cx, cy + 12.dp.toPx()), strokeWidth = 2.dp.toPx())

                // Animated scatter landing points
                val angles = listOf(0.4, 2.1, 3.8, 5.2)
                angles.forEachIndexed { idx, baseAngle ->
                    val theta = baseAngle + progress * 2.0 * PI
                    val dist = zoneRadius * (0.35f + (idx * 0.15f))
                    val px = cx + (cos(theta) * dist).toFloat()
                    val py = cy + (sin(theta) * dist).toFloat()
                    drawCircle(tertiaryColor.copy(alpha = 0.9f), radius = 5.dp.toPx(), center = Offset(px, py))
                }
            }
            2 -> {
                // Step 3: Floating Panel sliding & fading into Stealth Mode
                val panelW = 132.dp.toPx()
                val panelH = 44.dp.toPx()
                val slideX = (cx - panelW / 2f) + (swing - 0.5f) * 70.dp.toPx()
                val panelAlpha = 1f - (swing * 0.72f)
                drawRoundRect(
                    color = primaryColor.copy(alpha = 0.25f * panelAlpha),
                    topLeft = Offset(slideX, cy - panelH / 2f),
                    size = Size(panelW, panelH),
                    cornerRadius = CornerRadius(22.dp.toPx(), 22.dp.toPx())
                )
                drawRoundRect(
                    color = primaryColor.copy(alpha = panelAlpha),
                    topLeft = Offset(slideX, cy - panelH / 2f),
                    size = Size(panelW, panelH),
                    cornerRadius = CornerRadius(22.dp.toPx(), 22.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )
                // Mini buttons inside pill
                drawCircle(secondaryColor.copy(alpha = panelAlpha), radius = 10.dp.toPx(), center = Offset(slideX + 24.dp.toPx(), cy))
                drawCircle(tertiaryColor.copy(alpha = panelAlpha), radius = 7.dp.toPx(), center = Offset(slideX + 66.dp.toPx(), cy))
                drawCircle(primaryColor.copy(alpha = panelAlpha), radius = 7.dp.toPx(), center = Offset(slideX + 104.dp.toPx(), cy))
            }
            else -> {
                // Step 4: Cloud sync orbits connecting two device nodes
                val leftNode = Offset(cx - 72.dp.toPx(), cy + 16.dp.toPx())
                val rightNode = Offset(cx + 72.dp.toPx(), cy + 16.dp.toPx())
                val cloudNode = Offset(cx, cy - 32.dp.toPx())

                drawLine(primaryColor.copy(alpha = 0.5f), leftNode, cloudNode, strokeWidth = 2.dp.toPx())
                drawLine(secondaryColor.copy(alpha = 0.5f), cloudNode, rightNode, strokeWidth = 2.dp.toPx())

                val packet1 = Offset(
                    leftNode.x + (cloudNode.x - leftNode.x) * progress,
                    leftNode.y + (cloudNode.y - leftNode.y) * progress
                )
                val packet2 = Offset(
                    cloudNode.x + (rightNode.x - cloudNode.x) * progress,
                    cloudNode.y + (rightNode.y - cloudNode.y) * progress
                )
                drawCircle(primaryColor, radius = 6.dp.toPx(), center = packet1)
                drawCircle(secondaryColor, radius = 6.dp.toPx(), center = packet2)

                drawCircle(primaryColor.copy(alpha = 0.25f), radius = 24.dp.toPx(), center = cloudNode)
                drawCircle(primaryColor, radius = 14.dp.toPx(), center = cloudNode)
                drawCircle(secondaryColor, radius = 12.dp.toPx(), center = leftNode)
                drawCircle(tertiaryColor, radius = 12.dp.toPx(), center = rightNode)
            }
        }
    }
}
