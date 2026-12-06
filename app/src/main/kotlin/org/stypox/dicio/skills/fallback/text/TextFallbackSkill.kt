package org.stypox.dicio.skills.fallback.text

import android.content.Intent
import android.net.Uri
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.stypox.dicio.skills.sofi.SofiOutput
import org.stypox.dicio.util.RecognizeEverythingSkill
import java.net.URLEncoder

class TextFallbackSkill(correspondingSkillInfo: SkillInfo) :
    RecognizeEverythingSkill(correspondingSkillInfo) {

    override suspend fun generateOutput(ctx: SkillContext, inputData: String): SkillOutput {
        val text = inputData.trim()
        if (text.length < 3) {
            // ruido o silencio: comportamiento original
            return TextFallbackOutput(
                askToRepeat = (ctx.previousOutput as? TextFallbackOutput)?.let { !it.askToRepeat }
                    ?: true
            )
        }

        // Sofi: frase que no es un comando local. Abre el chat de WhatsApp de Instinct con el
        // mensaje ya escrito; falta que Leo toque "Enviar" (Android no permite enviarlo solo).
        return try {
            val url = "https://wa.me/$INSTINCT_NUMBER?text=" + URLEncoder.encode(text, "UTF-8")
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (ctx.android.packageManager.getLaunchIntentForPackage("com.whatsapp") != null) {
                intent.setPackage("com.whatsapp")
            }
            ctx.android.startActivity(intent)
            SofiOutput("Procesando tu solicitud. Toca enviar.")
        } catch (e: Exception) {
            SofiOutput("Procesando tu solicitud, pero no pude abrir WhatsApp")
        }
    }

    companion object {
        const val INSTINCT_NUMBER = "16508702892"
    }
}
