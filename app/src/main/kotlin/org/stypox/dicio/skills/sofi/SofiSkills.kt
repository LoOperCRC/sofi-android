package org.stypox.dicio.skills.sofi

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.BatteryManager
import android.media.AudioManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAlert
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.Permission
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.StandardRecognizerSkill
import org.json.JSONObject
import org.stypox.dicio.io.graphical.HeadlineSpeechSkillOutput
import org.stypox.dicio.sentences.Sentences
import org.stypox.dicio.util.PERMISSION_COARSE_LOCATION
import org.stypox.dicio.util.PERMISSION_READ_CALENDAR
import org.stypox.dicio.util.PERMISSION_READ_CONTACTS
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Texto hablado y mostrado. */
class SofiOutput(private val text: String) : HeadlineSpeechSkillOutput {
    override fun getSpeechOutput(ctx: SkillContext): String = text
}

private fun Context.launch(intent: Intent) {
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent)
}

private fun normalize(s: String): String =
    Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

private fun levenshtein(a: String, b: String): Int {
    if (a == b) return 0
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val cur = IntArray(b.length + 1)
        cur[0] = i
        for (j in 1..b.length) {
            cur[j] = minOf(
                cur[j - 1] + 1,
                prev[j] + 1,
                prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            )
        }
        prev = cur
    }
    return prev[b.length]
}

// ---------------------------------------------------------------- 1. Codi / panel agente

object SofiWebInfo : SkillInfo("sofi_web") {
    override fun name(context: Context) = "Abrir Codi y panel agente"
    override fun sentenceExample(context: Context) = "Abre Codi / Abre panel agente"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.Language)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiWeb[ctx.sentencesLanguage] ?: return null
        return SofiWebSkill(SofiWebInfo, data)
    }
}

class SofiWebSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiWeb>) :
    StandardRecognizerSkill<Sentences.SofiWeb>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiWeb
    ): SkillOutput {
        val (url, text) = when (inputData) {
            is Sentences.SofiWeb.Codi -> Pair("https://codi.codexcr.com", "Abriendo Codi")
            is Sentences.SofiWeb.Panel ->
                Pair("https://agente.codexcr.com", "Abriendo el panel agente")
        }
        return try {
            ctx.android.launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            SofiOutput(text)
        } catch (e: Exception) {
            SofiOutput("No pude abrir la página")
        }
    }
}

// ---------------------------------------------------------------- 2. WhatsApp de un contacto

object SofiWhatsappInfo : SkillInfo("sofi_whatsapp") {
    override fun name(context: Context) = "WhatsApp de un contacto"
    override fun sentenceExample(context: Context) = "Abre WhatsApp de Laura"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.Chat)

    override val neededPermissions: List<Permission> = listOf(PERMISSION_READ_CONTACTS)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiWhatsapp[ctx.sentencesLanguage] ?: return null
        return SofiWhatsappSkill(SofiWhatsappInfo, data)
    }
}

class SofiWhatsappSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiWhatsapp>) :
    StandardRecognizerSkill<Sentences.SofiWhatsapp>(info, data) {

    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiWhatsapp
    ): SkillOutput {
        val who = when (inputData) {
            is Sentences.SofiWhatsapp.Contact -> inputData.who?.trim()
        }
        if (who.isNullOrBlank()) return SofiOutput("¿Con qué contacto?")
        val wanted = normalize(who)

        var bestName: String? = null
        var bestNumber: String? = null
        var bestScore = Int.MAX_VALUE
        withContext(Dispatchers.IO) {
            ctx.android.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val number = c.getString(1) ?: continue
                    val n = normalize(name)
                    val score = if (n == wanted) 0
                    else if (n.contains(wanted) || wanted.contains(n)) 1 + kotlin.math.abs(n.length - wanted.length)
                    else 100 + levenshtein(n, wanted)
                    if (score < bestScore) {
                        bestScore = score; bestName = name; bestNumber = number
                    }
                }
            }
        }
        val name = bestName
        val number = bestNumber
        if (name == null || number == null || bestScore > 100 + maxOf(2, wanted.length / 2)) {
            return SofiOutput("No encontré a $who en tus contactos")
        }
        var digits = number.filter { it.isDigit() }
        if (!number.trim().startsWith("+") && digits.length == 8) digits = "506$digits"
        return try {
            val uri = Uri.parse("https://wa.me/$digits")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            val pm = ctx.android.packageManager
            if (pm.getLaunchIntentForPackage("com.whatsapp") != null) intent.setPackage("com.whatsapp")
            ctx.android.launch(intent)
            SofiOutput("Abriendo WhatsApp con $name")
        } catch (e: Exception) {
            SofiOutput("No pude abrir WhatsApp")
        }
    }
}

// ---------------------------------------------------------------- 4. Anotar por voz

object SofiNoteInfo : SkillInfo("sofi_note") {
    override fun name(context: Context) = "Anotar por voz"
    override fun sentenceExample(context: Context) = "Anota comprar leche / Lee mis notas"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.EditNote)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiNote[ctx.sentencesLanguage] ?: return null
        return SofiNoteSkill(SofiNoteInfo, data)
    }
}

class SofiNoteSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiNote>) :
    StandardRecognizerSkill<Sentences.SofiNote>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiNote
    ): SkillOutput = withContext(Dispatchers.IO) {
        val file = File(ctx.android.filesDir, "notas.txt")
        when (inputData) {
            is Sentences.SofiNote.Add -> {
                val text = inputData.text?.trim().orEmpty()
                if (text.isEmpty()) {
                    SofiOutput("¿Qué anoto?")
                } else {
                    val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
                    file.appendText("$stamp | $text\n")
                    SofiOutput("Anotado: $text")
                }
            }
            is Sentences.SofiNote.Read -> {
                val lines = if (file.exists()) file.readLines().filter { it.isNotBlank() } else listOf()
                if (lines.isEmpty()) {
                    SofiOutput("No tienes notas guardadas")
                } else {
                    val last = lines.takeLast(5).map { it.substringAfter(" | ") }
                    SofiOutput("Tus últimas notas: " + last.joinToString(". "))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 5. Recordatorio

object SofiReminderInfo : SkillInfo("sofi_reminder") {
    override fun name(context: Context) = "Recordatorio"
    override fun sentenceExample(context: Context) = "Recuérdame en 10 minutos llamar a Juan"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.AddAlert)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiReminder[ctx.sentencesLanguage] ?: return null
        return SofiReminderSkill(SofiReminderInfo, data)
    }
}

class SofiReminderSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiReminder>) :
    StandardRecognizerSkill<Sentences.SofiReminder>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiReminder
    ): SkillOutput {
        val duration = when (inputData) {
            is Sentences.SofiReminder.Set -> inputData.duration?.toJavaDuration()
        }
        val what = when (inputData) {
            is Sentences.SofiReminder.Set -> inputData.what?.trim()?.takeIf { it.isNotEmpty() }
        }
        if (duration == null || duration.seconds <= 0) {
            return SofiOutput("No entendí en cuánto tiempo. Di, por ejemplo, recuérdame en 10 minutos llamar a Juan")
        }
        val seconds = duration.seconds.coerceAtMost(86400L).toInt()
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_MESSAGE, what ?: "Recordatorio de Sofi")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            ctx.android.launch(intent)
            SofiOutput("Listo, te aviso en ${spokenDuration(seconds)}" + (what?.let { ": $it" } ?: ""))
        } catch (e: ActivityNotFoundException) {
            SofiOutput("No encontré la app de reloj para guardar el recordatorio")
        } catch (e: Exception) {
            SofiOutput("No pude crear el recordatorio")
        }
    }

    private fun spokenDuration(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts.add(if (h == 1) "1 hora" else "$h horas")
        if (m > 0) parts.add(if (m == 1) "1 minuto" else "$m minutos")
        if (s > 0 && h == 0) parts.add(if (s == 1) "1 segundo" else "$s segundos")
        return parts.joinToString(" y ")
    }
}

// ---------------------------------------------------------------- 6. Colón / dólar

object SofiCurrencyInfo : SkillInfo("sofi_currency") {
    override fun name(context: Context) = "Colones y dólares"
    override fun sentenceExample(context: Context) = "Cuántos colones son 50 dólares"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.AttachMoney)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiCurrency[ctx.sentencesLanguage] ?: return null
        return SofiCurrencySkill(SofiCurrencyInfo, data)
    }
}

class SofiCurrencySkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiCurrency>) :
    StandardRecognizerSkill<Sentences.SofiCurrency>(info, data) {

    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiCurrency
    ): SkillOutput {
        val raw = when (inputData) {
            is Sentences.SofiCurrency.ToColones -> inputData.amount
            is Sentences.SofiCurrency.ToDollars -> inputData.amount
        }.orEmpty()
        val amount = parseAmount(ctx, raw)
            ?: return SofiOutput("No entendí la cantidad")
        val rate = withContext(Dispatchers.IO) { getRate(ctx.android) }
            ?: return SofiOutput("No pude consultar el tipo de cambio. Revisa tu internet")
        val rateText = Math.round(rate).toString()
        return when (inputData) {
            is Sentences.SofiCurrency.ToColones -> {
                val colones = Math.round(amount * rate)
                SofiOutput("${fmt(amount)} dólares son $colones colones, a $rateText colones por dólar")
            }
            is Sentences.SofiCurrency.ToDollars -> {
                val dollars = amount / rate
                SofiOutput("${fmt(amount)} colones son ${fmt(dollars)} dólares, a $rateText colones por dólar")
            }
        }
    }

    private fun fmt(v: Double): String =
        if (v == Math.floor(v) && v < 1e12) v.toLong().toString()
        else String.format(Locale.US, "%.2f", v).replace('.', ',')

    private fun parseAmount(ctx: SkillContext, raw: String): Double? {
        Regex("\\d+(?:[.,]\\d+)?").find(raw)?.let {
            return it.value.replace(',', '.').toDoubleOrNull()
        }
        val parsed = ctx.parserFormatter?.extractNumber(raw)?.parseMixedWithText()
        val n = parsed?.firstOrNull { it is org.dicio.numbers.unit.Number } as? org.dicio.numbers.unit.Number
        return n?.let { if (it.isDecimal) it.decimalValue() else it.integerValue().toDouble() }
    }

    private fun getRate(context: Context): Double? {
        val prefs = context.getSharedPreferences("sofi_prefs", Context.MODE_PRIVATE)
        try {
            val conn = URL("https://open.er-api.com/v6/latest/USD").openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val rate = JSONObject(body).getJSONObject("rates").getDouble("CRC")
            if (rate > 100) {
                prefs.edit().putFloat("crc_rate", rate.toFloat()).apply()
                return rate
            }
        } catch (_: Exception) {
        }
        val cached = prefs.getFloat("crc_rate", 0f)
        return if (cached > 100f) cached.toDouble() else null
    }
}

// ---------------------------------------------------------------- 8/9. Batería y notificaciones

object SofiDeviceInfo : SkillInfo("sofi_device") {
    override fun name(context: Context) = "Batería y notificaciones"
    override fun sentenceExample(context: Context) = "Cuánta batería tengo / Abre mis notificaciones"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.BatteryFull)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiDevice[ctx.sentencesLanguage] ?: return null
        return SofiDeviceSkill(SofiDeviceInfo, data)
    }
}

class SofiDeviceSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiDevice>) :
    StandardRecognizerSkill<Sentences.SofiDevice>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiDevice
    ): SkillOutput = when (inputData) {
        is Sentences.SofiDevice.Battery -> battery(ctx.android)
        is Sentences.SofiDevice.Notifications -> notifications(ctx.android)
    }

    private fun battery(context: Context): SkillOutput {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return SofiOutput("No pude leer la batería")
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (level < 0 || scale <= 0) return SofiOutput("No pude leer la batería")
        val pct = level * 100 / scale
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return SofiOutput(
            "La batería está al $pct por ciento" + if (charging) " y está cargando" else ""
        )
    }

    @SuppressLint("WrongConstant", "PrivateApi")
    private fun notifications(context: Context): SkillOutput {
        try {
            val sbs = context.getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager")
                .getMethod("expandNotificationsPanel")
                .invoke(sbs)
            return SofiOutput("Abriendo tus notificaciones. No puedo leerlas en voz alta")
        } catch (_: Throwable) {
        }
        return try {
            context.launch(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
            SofiOutput("No pude abrir el panel. Desliza desde arriba para ver tus notificaciones")
        } catch (e: Exception) {
            SofiOutput("Desliza desde arriba para ver tus notificaciones. No puedo leerlas en voz alta")
        }
    }
}

// ---------------------------------------------------------------- 9. Ubicación

object SofiLocationInfo : SkillInfo("sofi_location") {
    override fun name(context: Context) = "Dónde estoy"
    override fun sentenceExample(context: Context) = "Dónde estoy"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.LocationOn)

    override val neededPermissions: List<Permission> = listOf(PERMISSION_COARSE_LOCATION)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiLocation[ctx.sentencesLanguage] ?: return null
        return SofiLocationSkill(SofiLocationInfo, data)
    }
}

class SofiLocationSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiLocation>) :
    StandardRecognizerSkill<Sentences.SofiLocation>(info, data) {

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiLocation
    ): SkillOutput = withContext(Dispatchers.IO) {
        val lm = ctx.android.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext SofiOutput("No pude acceder a la ubicación")
        var best: Location? = null
        try {
            for (p in listOf(
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER,
                LocationManager.GPS_PROVIDER
            )) {
                val l = try { lm.getLastKnownLocation(p) } catch (_: Exception) { null }
                if (l != null && (best == null || l.time > best!!.time)) best = l
            }
        } catch (_: SecurityException) {
            return@withContext SofiOutput("Me falta el permiso de ubicación")
        }
        val loc = best
            ?: return@withContext SofiOutput(
                "No tengo una ubicación reciente. Abre Mapas un momento y pregúntame de nuevo"
            )
        try {
            val a = Geocoder(ctx.android, Locale("es", "CR"))
                .getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
            if (a != null) {
                val street = listOfNotNull(a.thoroughfare, a.subLocality).joinToString(", ")
                val place = listOfNotNull(
                    street.ifBlank { null }, a.locality, a.adminArea
                ).joinToString(", ")
                if (place.isNotBlank()) return@withContext SofiOutput("Estás cerca de $place")
            }
        } catch (_: Exception) {
        }
        SofiOutput(
            "Tu ubicación aproximada es latitud " +
                String.format(Locale.US, "%.4f", loc.latitude).replace('.', ',') +
                ", longitud " + String.format(Locale.US, "%.4f", loc.longitude).replace('.', ',')
        )
    }
}

// ---------------------------------------------------------------- 7. Agenda

object SofiAgendaInfo : SkillInfo("sofi_agenda") {
    override fun name(context: Context) = "Leer agenda"
    override fun sentenceExample(context: Context) = "Qué tengo hoy / Qué tengo mañana"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.CalendarMonth)

    override val neededPermissions: List<Permission> = listOf(PERMISSION_READ_CALENDAR)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiAgenda[ctx.sentencesLanguage] ?: return null
        return SofiAgendaSkill(SofiAgendaInfo, data)
    }
}

class SofiAgendaSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiAgenda>) :
    StandardRecognizerSkill<Sentences.SofiAgenda>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiAgenda
    ): SkillOutput = withContext(Dispatchers.IO) {
        val tomorrow = inputData is Sentences.SofiAgenda.Tomorrow
        val day = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            if (tomorrow) add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        val start = day.timeInMillis
        val end = start + 24L * 3600 * 1000
        val label = if (tomorrow) "mañana" else "hoy"
        val events = mutableListOf<Triple<Long, Boolean, String>>()
        try {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                .appendPath(start.toString()).appendPath(end.toString()).build()
            ctx.android.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.ALL_DAY
                ),
                null, null, CalendarContract.Instances.BEGIN + " ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val title = c.getString(0)?.takeIf { it.isNotBlank() } ?: "Sin título"
                    events.add(Triple(c.getLong(1), c.getInt(2) == 1, title))
                }
            }
        } catch (e: SecurityException) {
            return@withContext SofiOutput("Me falta el permiso para leer tu agenda")
        } catch (e: Exception) {
            return@withContext SofiOutput("No pude leer tu agenda")
        }
        if (events.isEmpty()) return@withContext SofiOutput("No tienes eventos $label")
        val fmt = SimpleDateFormat("h:mm a", Locale("es", "CR"))
        val parts = events.take(6).map { (begin, allDay, title) ->
            if (allDay) "todo el día, $title" else "a las ${fmt.format(Date(begin))}, $title"
        }
        val n = events.size
        val head = if (n == 1) "$label tienes 1 evento" else "$label tienes $n eventos"
        val extra = if (n > 6) ". Y ${n - 6} más" else ""
        SofiOutput(head.replaceFirstChar { it.uppercase() } + ": " + parts.joinToString(". ") + extra)
    }
}

// ---------------------------------------------------------------- 10. Modo reunión

object SofiMeetingInfo : SkillInfo("sofi_meeting") {
    override fun name(context: Context) = "Modo reunión"
    override fun sentenceExample(context: Context) = "Activa el modo reunión / Termina la reunión"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.NotificationsOff)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiMeeting[ctx.sentencesLanguage] ?: return null
        return SofiMeetingSkill(SofiMeetingInfo, data)
    }
}

class SofiMeetingSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiMeeting>) :
    StandardRecognizerSkill<Sentences.SofiMeeting>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiMeeting
    ): SkillOutput {
        val am = ctx.android.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return SofiOutput("No pude cambiar el modo del teléfono")
        return try {
            when (inputData) {
                is Sentences.SofiMeeting.On -> {
                    am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    SofiOutput("Modo reunión activado. El teléfono queda en vibración")
                }
                is Sentences.SofiMeeting.Off -> {
                    am.ringerMode = AudioManager.RINGER_MODE_NORMAL
                    SofiOutput("Modo reunión terminado. El sonido volvió a la normalidad")
                }
            }
        } catch (e: Exception) {
            SofiOutput("No pude cambiar el modo del teléfono")
        }
    }
}


// ---------------------------------------------------------------- 11. Grabar audio

object SofiRecordInfo : SkillInfo("sofi_record") {
    override fun name(context: Context) = "Grabar audio"
    override fun sentenceExample(context: Context) = "Graba audio / Detener grabación"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.NotificationsOff)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiRecord[ctx.sentencesLanguage] ?: return null
        return SofiRecordSkill(SofiRecordInfo, data)
    }
}

class SofiRecordSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiRecord>) :
    StandardRecognizerSkill<Sentences.SofiRecord>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiRecord
    ): SkillOutput {
        return try {
            when (inputData) {
                is Sentences.SofiRecord.Start -> {
                    if (org.stypox.dicio.io.wake.SofiRecorder.isRecording())
                        return SofiOutput("Ya estoy grabando")
                    ctx.android.startService(android.content.Intent(
                        ctx.android, org.stypox.dicio.io.wake.WakeService::class.java)
                        .apply { action = org.stypox.dicio.io.wake.WakeService.ACTION_REC_START })
                    kotlinx.coroutines.delay(600)
                    if (org.stypox.dicio.io.wake.SofiRecorder.isRecording())
                        SofiOutput("Grabando. Para terminar, di hey Sofi, detener grabación, o usa el botón de la notificación")
                    else SofiOutput("No pude empezar a grabar. Activa primero la escucha de Sofi")
                }
                is Sentences.SofiRecord.Stop -> {
                    if (!org.stypox.dicio.io.wake.SofiRecorder.isRecording())
                        return SofiOutput("No estoy grabando")
                    ctx.android.startService(android.content.Intent(
                        ctx.android, org.stypox.dicio.io.wake.WakeService::class.java)
                        .apply { action = org.stypox.dicio.io.wake.WakeService.ACTION_REC_STOP })
                    kotlinx.coroutines.delay(1500)
                    val n = org.stypox.dicio.io.wake.SofiRecorder.lastSavedName
                    if (!org.stypox.dicio.io.wake.SofiRecorder.isRecording() && n != null)
                        SofiOutput("Grabación guardada en la carpeta Música, Sofi")
                    else SofiOutput("No pude guardar la grabación")
                }
            }
        } catch (e: Exception) {
            SofiOutput("No pude manejar la grabación")
        }
    }
}


// ---------------------------------------------------------------- 12. Linterna (lumos / nox)

fun sofiTorchId(cm: android.hardware.camera2.CameraManager): String? =
    cm.cameraIdList.firstOrNull {
        cm.getCameraCharacteristics(it)
            .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    }

object SofiTorchInfo : SkillInfo("sofi_torch") {
    override fun name(context: Context) = "Linterna"
    override fun sentenceExample(context: Context) = "Lumos / Nox"

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.NotificationsOff)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.SofiTorch[ctx.sentencesLanguage] ?: return null
        return SofiTorchSkill(SofiTorchInfo, data)
    }
}

class SofiTorchSkill(info: SkillInfo, data: StandardRecognizerData<Sentences.SofiTorch>) :
    StandardRecognizerSkill<Sentences.SofiTorch>(info, data) {
    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: Sentences.SofiTorch
    ): SkillOutput {
        return try {
            val cm = ctx.android.getSystemService(Context.CAMERA_SERVICE)
                as android.hardware.camera2.CameraManager
            val id = sofiTorchId(cm) ?: return SofiOutput("Este teléfono no tiene linterna")
            val on = inputData is Sentences.SofiTorch.On
            cm.setTorchMode(id, on)
            SofiOutput(if (on) "Linterna encendida" else "Linterna apagada")
        } catch (e: Exception) {
            SofiOutput("No pude manejar la linterna")
        }
    }
}
