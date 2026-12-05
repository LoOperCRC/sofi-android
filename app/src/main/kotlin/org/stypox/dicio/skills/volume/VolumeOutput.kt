package org.stypox.dicio.skills.volume

import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillOutput
import org.stypox.dicio.R
import org.stypox.dicio.io.graphical.HeadlineSpeechSkillOutput
import org.stypox.dicio.sentences.Sentences
import org.stypox.dicio.util.getString

sealed interface VolumeOutput : SkillOutput {
    data class Success(private val action: Sentences.Volume) : VolumeOutput,
        HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String =
            when (action) {
                Sentences.Volume.Up -> ctx.getString(R.string.skill_volume_turned_up)
                Sentences.Volume.Down -> ctx.getString(R.string.skill_volume_turned_down)
                Sentences.Volume.Max -> ctx.getString(R.string.skill_volume_max)
                Sentences.Volume.Mute -> ctx.getString(R.string.skill_volume_muted)
            }
    }

    data object Error : VolumeOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String =
            ctx.getString(R.string.skill_volume_error)
    }
}
