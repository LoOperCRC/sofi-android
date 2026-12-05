package org.stypox.dicio.skills.alarm

import android.content.Intent
import android.provider.AlarmClock
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.StandardRecognizerSkill
import org.stypox.dicio.sentences.Sentences.Alarm

class AlarmSkill(
    correspondingSkillInfo: AlarmInfo,
    data: StandardRecognizerData<Alarm>
) : StandardRecognizerSkill<Alarm>(correspondingSkillInfo, data) {

    override suspend fun generateOutput(ctx: SkillContext, inputData: Alarm): SkillOutput {
        val timeText = (inputData as Alarm.Set).time ?: return AlarmOutput.BadTime
        val hm = parseEsTime(timeText) ?: return AlarmOutput.BadTime
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(AlarmClock.EXTRA_HOUR, hm.first)
                .putExtra(AlarmClock.EXTRA_MINUTES, hm.second)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            ctx.android.startActivity(intent)
            AlarmOutput.Success(hm.first, hm.second)
        } catch (throwable: Throwable) {
            AlarmOutput.Error
        }
    }

    companion object {
        private val WORDS = mapOf(
            "una" to 1, "uno" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4,
            "cinco" to 5, "seis" to 6, "siete" to 7, "ocho" to 8, "nueve" to 9,
            "diez" to 10, "once" to 11, "doce" to 12, "mediodia" to 12, "medianoche" to 0)

        /** Parses Spanish times like "7", "siete", "siete y media", "7:30", "ocho de la noche". */
        fun parseEsTime(text: String): Pair<Int, Int>? {
            var t = text.lowercase()
                .replace("ó", "o").replace("í", "i").replace("á", "a").replace("é", "e")
                .replace(Regex("[^a-z0-9: ]"), " ").replace(Regex("\\s+"), " ").trim()
            var hour = -1
            var minute = 0
            var pm: Boolean? = null
            if (t.contains("de la noche")) pm = true
            if (t.contains("de la tarde")) pm = true
            if (t.contains("de la manana")) pm = false
            if (t.contains("pm")) pm = true
            if (t.contains("am")) pm = false
            val colon = Regex("(\\d{1,2}):(\\d{2})").find(t)
            if (colon != null) {
                hour = colon.groupValues[1].toInt()
                minute = colon.groupValues[2].toInt()
            } else {
                val digit = Regex("\\b(\\d{1,2})\\b").find(t)
                if (digit != null) {
                    hour = digit.groupValues[1].toInt()
                } else {
                    for ((w, v) in WORDS) if (Regex("\\b$w\\b").containsMatchIn(t)) { hour = v; break }
                }
                if (hour >= 0) {
                    when {
                        t.contains("y media") -> minute = 30
                        t.contains("y cuarto") -> minute = 15
                        t.contains("menos cuarto") -> { minute = 45; hour -= 1 }
                    }
                    val minWord = Regex("y (\\d{1,2})").find(t)
                    if (minWord != null) minute = minWord.groupValues[1].toInt()
                }
            }
            if (hour < 0 || hour > 24 || minute > 59) return null
            if (pm == true && hour in 1..11) hour += 12
            if (pm == false && hour == 12) hour = 0
            if (pm == null && hour in 1..7) hour += 12 // "alarma a las 7" suele ser de la tarde si no especifica
            if (hour == 24) hour = 0
            return Pair(hour, minute)
        }
    }
}
