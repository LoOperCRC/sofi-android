package org.stypox.dicio.skills.sofi

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.os.Build
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.core.content.getSystemService
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.StandardRecognizerSkill
import org.stypox.dicio.io.graphical.HeadlineSpeechSkillOutput
import org.stypox.dicio.io.wake.RecordingTapper
import org.stypox.dicio.sentences.Sentences

/** Plain spoken answer, used by the small Sofi-only skills. */
class SofiExtraOutput(private val text: String) : HeadlineSpeechSkillOutput {
    override fun getSpeechOutput(ctx: SkillContext): String = text
}

// ---------------------------------------------------------------- linterna por voz (lumos / nox)

object SofiTorchInfo : SkillInfo("sofi_torch") {
    override fun name(context: Context) = "Linterna"
    override fun sentenceExample(context: Context) = "Lumos / Nox"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.LightMode)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiTorch[ctx.sentencesLanguage] ?: return null
        return SofiTorchSkill(SofiTorchInfo, data)
    }
}

class SofiTorchSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiTorch>) :
    StandardRecognizerSkill<Sentences.SofiTorch>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiTorch,
    ): SkillOutput {
        val on = inputData is Sentences.SofiTorch.On
        return try {
            val manager = ctx.android.getSystemService<CameraManager>()
            val cameraId = manager?.cameraIdList?.firstOrNull()
                ?: return SofiExtraOutput("Este teléfono no tiene linterna")
            manager.setTorchMode(cameraId, on)
            SofiExtraOutput(if (on) "Linterna encendida" else "Linterna apagada")
        } catch (t: Throwable) {
            SofiExtraOutput("No pude manejar la linterna")
        }
    }
}

// ---------------------------------------------------------------- operación cama

object SofiCamaInfo : SkillInfo("sofi_cama") {
    override fun name(context: Context) = "Operación cama"
    override fun sentenceExample(context: Context) = "Operación cama / Operación despertar"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.NotificationsOff)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiCama[ctx.sentencesLanguage] ?: return null
        return SofiCamaSkill(SofiCamaInfo, data)
    }
}

/**
 * "Hey Sofi, operación cama" means "do not tell me anything about work". The app cannot read other
 * apps' notifications any more (the notification listener permission is what got the APK flagged
 * by Play Protect), so the only way to actually stay quiet is Do Not Disturb, which needs the
 * user's one-time permission. Without it the skill opens the exact screen that grants it.
 */
class SofiCamaSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiCama>) :
    StandardRecognizerSkill<Sentences.SofiCama>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiCama,
    ): SkillOutput {
        val on = inputData is Sentences.SofiCama.On
        val manager = ctx.android.getSystemService<NotificationManager>()
            ?: return SofiExtraOutput("Este teléfono no deja cambiar el modo No molestar")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return SofiExtraOutput("Este Android no permite el modo No molestar")
        }
        if (!manager.isNotificationPolicyAccessGranted) {
            try {
                ctx.android.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {
                // ignore: the spoken answer still explains what to do
            }
            return SofiExtraOutput(
                "Para no avisarte nada de trabajo necesito el permiso de No molestar. " +
                    "Te abrí la pantalla: activá Sofi en la lista y pedímelo otra vez."
            )
        }
        manager.setInterruptionFilter(
            if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        return SofiExtraOutput(
            if (on) "Listo, operación cama. No te aviso nada de trabajo."
            else "Operación cama desactivada."
        )
    }
}

// ---------------------------------------------------------------- grabar audio

object SofiRecordInfo : SkillInfo("sofi_record") {
    override fun name(context: Context) = "Grabar audio"
    override fun sentenceExample(context: Context) = "Graba audio / Detener la grabación"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.Mic)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiRecord[ctx.sentencesLanguage] ?: return null
        return SofiRecordSkill(SofiRecordInfo, data)
    }
}

class SofiRecordSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiRecord>) :
    StandardRecognizerSkill<Sentences.SofiRecord>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiRecord,
    ): SkillOutput {
        return when (inputData) {
            is Sentences.SofiRecord.Start -> {
                if (RecordingTapper.isRecording) {
                    SofiExtraOutput("Ya estoy grabando")
                } else {
                    RecordingTapper.start(ctx.android)
                    SofiExtraOutput("Grabando. Decí «detener la grabación» para cortar.")
                }
            }
            is Sentences.SofiRecord.Stop -> {
                val file = RecordingTapper.stop(ctx.android)
                if (file == null) {
                    SofiExtraOutput("No estaba grabando")
                } else {
                    SofiExtraOutput("Grabación guardada en Música/Sofi: ${file.name}")
                }
            }
        }
    }
}
