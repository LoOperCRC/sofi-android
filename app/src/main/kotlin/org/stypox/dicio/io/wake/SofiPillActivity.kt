package org.stypox.dicio.io.wake

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import org.stypox.dicio.di.SkillContextInternal
import org.stypox.dicio.di.SttInputDeviceWrapper
import org.stypox.dicio.eval.SkillEvaluator
import org.stypox.dicio.io.input.InputEvent
import org.stypox.dicio.io.input.SttState
import org.stypox.dicio.util.BaseActivity
import javax.inject.Inject

/**
 * Compact "pill" shown when the wake word is heard from another app or from the lock screen.
 * It only observes the already running wake/STT/skill pipeline (started by WakeService).
 */
@AndroidEntryPoint
class SofiPillActivity : BaseActivity() {

    @Inject
    lateinit var skillEvaluator: SkillEvaluator
    @Inject
    lateinit var sttInputDevice: SttInputDeviceWrapper
    @Inject
    lateinit var skillContext: SkillContextInternal

    private var initialCount by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        WakeService.cancelTriggeredNotification(this)

        initialCount = countAnswers()
        startAssistListeningIfNeeded(intent)

        composeSetContent {
            val log by skillEvaluator.state.collectAsState()
            val stt by sttInputDevice.uiState.collectAsState()
            var typed by remember { mutableStateOf("") }

            // close automatically a while after the last change; typing counts as a change,
            // and talking resets the clock so the pill does not vanish in the middle of a reply
            LaunchedEffect(log, stt, typed) {
                var waited = 0L
                while (waited < 20000L) {
                    delay(1000L)
                    waited += 1000L
                    if (org.stypox.dicio.di.SpeechDevices.current?.isSpeaking == true) {
                        waited = 0L
                    }
                }
                finish()
            }

            val total = log.interactions.sumOf { it.questionsAnswers.size }
            val pending = log.pendingQuestion
            val lastQa = log.interactions.lastOrNull()?.questionsAnswers?.lastOrNull()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { finish() },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(16.dp)
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { },
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (pending != null) {
                            Text(pending.userInput, style = MaterialTheme.typography.bodyLarge)
                            Text("Procesando…", style = MaterialTheme.typography.labelMedium)
                        } else if (total > initialCount && lastQa != null) {
                            if (lastQa.question != null) {
                                Text(
                                    lastQa.question,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            Box(modifier = Modifier.padding(top = 8.dp)) {
                                lastQa.answer.GraphicalOutput(ctx = skillContext)
                            }
                        } else {
                            ListeningBars()
                            Text(
                                if (stt == SttState.Listening) "Escuchando…" else "Sofi",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }

                        // se puede hablar o escribir, como pidió Leo
                        OutlinedTextField(
                            value = typed,
                            onValueChange = { typed = it },
                            placeholder = { Text("Escribí una orden") },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        val text = typed.trim()
                                        if (text.isNotEmpty()) {
                                            typed = ""
                                            skillEvaluator.processInputEvent(
                                                InputEvent.Final(listOf(Pair(text, 1.0f)))
                                            )
                                        }
                                    }
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Enviar",
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                        )
                    }
                }
            }
        }
    }

    private fun countAnswers(): Int =
        skillEvaluator.state.value.interactions.sumOf { it.questionsAnswers.size }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // new activation while the pill is open: show "listening" again instead of the old answer
        initialCount = countAnswers()
        startAssistListeningIfNeeded(intent)
    }

    private fun startAssistListeningIfNeeded(intent: Intent?) {
        // when opened by the assistant (power button), the wake word did not start the STT
        if (intent?.action == Intent.ACTION_ASSIST) {
            sttInputDevice.tryLoad(skillEvaluator::processInputEvent)
        }
    }
}

@Composable
private fun ListeningBars() {
    val transition = rememberInfiniteTransition(label = "bars")
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(40.dp),
    ) {
        for (i in 0 until 5) {
            val h by transition.animateFloat(
                initialValue = 8f,
                targetValue = 36f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 450 + i * 90, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "bar$i",
            )
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(h.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp)),
            )
        }
    }
}
