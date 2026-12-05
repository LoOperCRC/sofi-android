package org.stypox.dicio.skills.volume

import android.media.AudioManager
import androidx.core.content.getSystemService
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.StandardRecognizerSkill
import org.stypox.dicio.sentences.Sentences.Volume

class VolumeSkill(
    correspondingSkillInfo: VolumeInfo,
    data: StandardRecognizerData<Volume>
) : StandardRecognizerSkill<Volume>(correspondingSkillInfo, data) {

    override suspend fun generateOutput(ctx: SkillContext, inputData: Volume): SkillOutput {
        val audioManager = ctx.android.getSystemService<AudioManager>()
            ?: return VolumeOutput.Error
        return try {
            when (inputData) {
                Volume.Up -> audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                Volume.Down -> audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                Volume.Max -> audioManager.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                    AudioManager.FLAG_SHOW_UI)
                Volume.Mute -> audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            }
            VolumeOutput.Success(inputData)
        } catch (throwable: Throwable) {
            VolumeOutput.Error
        }
    }
}
