package org.stypox.dicio.ui.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import org.stypox.dicio.io.wake.oww.WakeSelfTest
import java.io.File
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.stypox.dicio.App
import org.stypox.dicio.R
import org.stypox.dicio.di.SpeechDevices
import org.stypox.dicio.io.speech.VoiceStatus
import org.stypox.dicio.io.wake.WakeDiagnostics
import org.stypox.dicio.io.wake.WakeState

/**
 * Card shown on the home screen with live wake word diagnostics: whether the service is
 * listening, the score of the audio being heard right now, the highest score reached without
 * a detection, how many times the wake word was detected, and a slider to adjust the
 * detection threshold.
 */
@Composable
fun WakeDiagnosticsCard(wakeState: WakeState) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { WakeDiagnostics.ensureLoaded(context) }

    val score by WakeDiagnostics.lastScore.collectAsState()
    val peak by WakeDiagnostics.lastPeakScore.collectAsState()
    val count by WakeDiagnostics.detectionCount.collectAsState()
    val level by WakeDiagnostics.levelDb.collectAsState()
    val frameMillis by WakeDiagnostics.frameMillis.collectAsState()
    var threshold by remember { mutableFloatStateOf(WakeDiagnostics.threshold(context)) }
    var selfTest by remember { mutableStateOf<WakeSelfTest.Result?>(null) }
    var selfTestRunning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    MessageCard(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.wake_diag_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = when (wakeState) {
                WakeState.NoMicOrNotificationPermission ->
                    stringResource(R.string.wake_diag_state_no_permission)
                WakeState.NotDownloaded ->
                    stringResource(R.string.wake_diag_state_not_downloaded)
                is WakeState.Downloading ->
                    stringResource(R.string.wake_diag_state_downloading)
                is WakeState.ErrorDownloading ->
                    stringResource(R.string.wake_word_error_downloading)
                WakeState.NotLoaded ->
                    stringResource(R.string.wake_diag_state_stopped)
                WakeState.Loading ->
                    stringResource(R.string.wake_diag_state_loading)
                is WakeState.ErrorLoading ->
                    stringResource(R.string.wake_word_error_loading)
                WakeState.Loaded ->
                    stringResource(R.string.wake_diag_state_listening)
            },
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = stringResource(R.string.wake_diag_score_now, score),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LinearProgressIndicator(
            progress = { score.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.wake_diag_peak, peak),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = stringResource(R.string.wake_diag_count, count),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        TextButton(
            onClick = { WakeDiagnostics.reset(context) },
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Text(text = stringResource(R.string.wake_diag_reset))
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = stringResource(R.string.wake_diag_level, level),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LinearProgressIndicator(
            progress = { ((level + 90f) / 90f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        Text(
            text = stringResource(R.string.wake_diag_level_hint),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = stringResource(R.string.wake_diag_frame_ms, frameMillis),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(4.dp))

        OutlinedButton(
            onClick = {
                if (!selfTestRunning) {
                    selfTestRunning = true
                    selfTest = null
                    scope.launch {
                        selfTest = try {
                            WakeSelfTest.run(context)
                        } finally {
                            selfTestRunning = false
                        }
                    }
                }
            },
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Text(
                text = stringResource(
                    if (selfTestRunning) R.string.wake_diag_selftest_running
                    else R.string.wake_diag_selftest_button
                )
            )
        }
        selfTest?.let { result ->
            Text(
                text = if (result.passed)
                    stringResource(R.string.wake_diag_selftest_pass, result.maxScore)
                else
                    stringResource(
                        R.string.wake_diag_selftest_fail, result.maxScore, result.threshold
                    ),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Qué voz está hablando de verdad y, si no es Daniela, por qué. Además se puede oír
        // sin tener que pedirle la hora a Sofi.
        val voice by VoiceStatus.state.collectAsState()
        Text(
            text = voice,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        OutlinedButton(
            onClick = {
                // Ojo: la frase de prueba no dice "Sofi", porque el micrófono la oiría y la
                // propia palabra de activación cortaría la voz a mitad de la frase.
                SpeechDevices.current?.speak("Hola. Esta es mi voz nueva. ¿Me escuchás bien?")
            },
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Text("Probar la voz")
        }

        var lastError by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            lastError = try {
                val f = File(context.filesDir, App.CRASH_FILE)
                if (f.exists()) f.readText().take(700) else null
            } catch (_: Throwable) {
                null
            }
        }
        lastError?.let { err ->
            Text(
                text = "Último error registrado:\n$err",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            TextButton(
                onClick = {
                    try { File(context.filesDir, App.CRASH_FILE).delete() } catch (_: Throwable) {}
                    lastError = null
                },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                Text("Borrar el error")
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = stringResource(R.string.wake_diag_threshold_label, threshold),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Slider(
            value = threshold,
            onValueChange = {
                threshold = it
                WakeDiagnostics.setThreshold(context, it)
            },
            valueRange = 0.05f..0.95f,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        Text(
            text = stringResource(R.string.wake_diag_threshold_hint),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}
