package org.stypox.dicio.skills.fallback.text

import android.content.Intent
import android.net.Uri
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.stypox.dicio.util.RecognizeEverythingSkill

class TextFallbackSkill(correspondingSkillInfo: SkillInfo) :
    RecognizeEverythingSkill(correspondingSkillInfo) {
    override suspend fun generateOutput(ctx: SkillContext, inputData: String): SkillOutput {
        // Leo asked for this: instead of "I don't understand", send the question to Sofi on
        // WhatsApp. The app cannot receive the answer back on its own, so it opens the chat with
        // the question already written and says so out loud.
        val relayed = try {
            val text = "Consultando: $inputData"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("https://wa.me/$SOFI_WHATSAPP?text=" + Uri.encode(text))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.android.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
        return TextFallbackOutput(
            // we ask to repeat only if we have not asked already just in the previous interaction
            askToRepeat = (ctx.previousOutput as? TextFallbackOutput)?.let { !it.askToRepeat }
                ?: true,
            relayedToSofi = relayed,
        )
    }

    companion object {
        /** Sofi's own WhatsApp Business line. */
        const val SOFI_WHATSAPP = "+50663803513"
    }
}
