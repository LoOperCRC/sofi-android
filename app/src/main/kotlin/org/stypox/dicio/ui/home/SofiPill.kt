package org.stypox.dicio.ui.home

import android.app.Activity
import android.content.Intent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.dicio.skill.context.SkillContext
import org.stypox.dicio.MainActivity
import org.stypox.dicio.io.input.SttState

private val PillCream = Color(0xFFFFF3DC)
private val PillOrange = Color(0xFFFFB86B)
private val PillInk = Color(0xFF2B1D0E)

/** Sofi: barra flotante tipo asistente (+, ondas, micrófono) con la respuesta arriba. */
@Composable
fun SofiPillScreen(
    skillContext: SkillContext,
    interactionLog: InteractionLog,
    sttState: SttState?,
    onSttClick: () -> Unit,
    onMicPermission: () -> Unit,
    micGranted: Boolean,
) {
    val context = LocalContext.current
    val hasContent = interactionLog.interactions.isNotEmpty() || interactionLog.pendingQuestion != null
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { (context as? Activity)?.finish() }
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hasContent) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.background,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { },
                ) {
                    InteractionList(
                        skillContext = skillContext,
                        skills = null,
                        interactionLog = interactionLog,
                        onConfirmedQuestionClick = {},
                        wakeState = null,
                        onWakeDownload = {},
                        onWakeDisable = {},
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(40.dp),
                color = PillCream,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(80.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = {
                        context.startActivity(
                            Intent(context, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        (context as? Activity)?.finish()
                    }) {
                        Icon(Icons.Default.Add, contentDescription = "Abrir Sofi", tint = PillInk,
                            modifier = Modifier.size(34.dp))
                    }
                    Box(
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val st = sttState
                        val text = if (st == null) "" else sttFabText(st)
                        if (st is SttState.Listening) {
                            WaveBars(active = true)
                        } else if (st is SttState.WaitingForResult) {
                            WaveBars(active = true, slow = true)
                        } else if (text.isNotEmpty()) {
                            Text(text, color = PillInk, textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodyLarge)
                        } else {
                            WaveBars(active = false)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .background(PillOrange)
                            .clickable { if (micGranted) onSttClick() else onMicPermission() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (micGranted) Icons.Default.Mic else Icons.Default.Warning,
                            contentDescription = "Hablar",
                            tint = PillInk,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WaveBars(active: Boolean, slow: Boolean = false) {
    val t = rememberInfiniteTransition(label = "wave")
    val phase by t.animateFloat(
        initialValue = 0f,
        targetValue = 6.2831855f,
        animationSpec = infiniteRepeatable(
            tween(if (slow) 1800 else 900, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    androidx.compose.foundation.Canvas(
        modifier = Modifier.fillMaxWidth().height(44.dp)
    ) {
        val n = 11
        val gap = size.width.coerceAtMost(260.dp.toPx()) / n
        val startX = (size.width - gap * (n - 1)) / 2f
        for (i in 0 until n) {
            val env = 1f - kotlin.math.abs(i - (n - 1) / 2f) / ((n - 1) / 2f) * 0.65f
            val k = if (active)
                0.35f + 0.65f * (0.5f + 0.5f * kotlin.math.sin(phase + i * 0.9f))
            else 0.15f
            val h = size.height * env * k
            val x = startX + gap * i
            drawLine(
                color = PillInk,
                start = Offset(x, size.height / 2f - h / 2f),
                end = Offset(x, size.height / 2f + h / 2f),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
