package app.onde.radio.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import app.onde.radio.data.Station
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Réglages de l'égaliseur. Trois bandes en dB : graves (110 Hz), présence (2,8 kHz), aigus (7 kHz).
 * [AUTO] n'est pas un son : il choisit l'un des autres selon le style de la station.
 */
enum class EqPreset(val label: String, val description: String, val low: Float, val mid: Float, val high: Float) {
    AUTO("Auto", "Choisi selon la station : voix claire pour les infos, basses pour le hip-hop et l'électro.", 0f, 0f, 0f),
    NORMAL("Normal", "Le son tel que la station l'envoie.", 0f, 0f, 0f),
    BASS("Basses", "Des graves plus présents, pour le hip-hop, l'électro, le reggae.", 6f, 0f, 1f),
    VOICE("Voix claire", "Les voix ressortent, les graves s'effacent : idéal pour les infos et les émissions.", -5f, 4f, 1f),
    TREBLE("Aigus", "Plus de brillance et de détail, utile au casque ou sur un son étouffé.", 0f, 1.5f, 5f),
    SOFT("Doux", "Moins d'aigus, plus de rondeur : pour le soir et pour s'endormir.", 1.5f, -3f, -6f);

    companion object {
        fun of(name: String?): EqPreset = entries.firstOrNull { it.name == name } ?: AUTO

        private val VOICE_TAGS = listOf(
            "news", "talk", "info", "actualit", "sport", "comedy", "humour", "podcast", "spoken", "speech",
            "politic", "debate", "culture", "public radio", "religio",
        )
        private val BASS_TAGS = listOf(
            "hip", "rap", "trap", "electro", "dance", "house", "techno", "drum and bass", "dnb", "dubstep",
            "reggae", "dub", "edm", "bass", "afro", "rnb", "r&b", "club",
        )

        /** Le réglage qu'« Auto » choisit pour cette station. */
        fun auto(station: Station?): EqPreset {
            val tags = station?.tagList?.map { it.lowercase() }.orEmpty()
            if (tags.isEmpty()) return NORMAL
            // Le premier style annoncé par la station compte le plus.
            for (tag in tags.take(3)) {
                if (VOICE_TAGS.any { tag.contains(it) }) return VOICE
                if (BASS_TAGS.any { tag.contains(it) }) return BASS
            }
            return NORMAL
        }
    }
}

/**
 * Égaliseur trois bandes calculé dans l'appli (filtres biquad), pour qu'il marche pareil sur tous les
 * téléphones. Les changements de réglage glissent en environ un tiers de seconde, sans clic.
 * Placé avant le volume égalisé, qui rattrape le niveau et évite la saturation.
 */
@OptIn(UnstableApi::class)
class EqualizerAudioProcessor : BaseAudioProcessor() {

    /** Gains visés (graves, présence, aigus), en dB. */
    @Volatile private var target = floatArrayOf(0f, 0f, 0f)

    fun setPreset(preset: EqPreset) {
        target = floatArrayOf(preset.low, preset.mid, preset.high)
    }

    private var channels = 2
    private var sampleRate = 44_100
    private var blockFrames = 441
    private var smoothing = 0f
    private val gains = FloatArray(BANDS)
    private var applied = FloatArray(BANDS) { Float.NaN }
    private var preGain = 1f

    // Coefficients normalisés par bande : b0, b1, b2, a1, a2.
    private val coef = Array(BANDS) { FloatArray(5) }
    // État des filtres (forme directe transposée II) : [canal][bande][z1, z2].
    private var z = Array(2) { Array(BANDS) { FloatArray(2) } }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw UnhandledAudioFormatException(inputAudioFormat)
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        blockFrames = maxOf(1, sampleRate / 100)
        smoothing = 1f - exp(-(blockFrames.toFloat() / sampleRate) / GLIDE_S)
        z = Array(channels) { Array(BANDS) { FloatArray(2) } }
        applied = FloatArray(BANDS) { Float.NaN }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        inputBuffer.order(ByteOrder.nativeOrder())
        val out = replaceOutputBuffer(remaining)
        val totalFrames = remaining / (2 * channels)
        val goal = target

        var done = 0
        while (done < totalFrames) {
            val frames = minOf(blockFrames, totalFrames - done)
            val start = inputBuffer.position()
            val samples = frames * channels

            for (b in 0 until BANDS) gains[b] += (goal[b] - gains[b]) * smoothing
            val flat = gains.all { abs(it) < 0.05f } && goal.all { it == 0f }

            if (flat) {
                // Réglage plat : on recopie le son tel quel (et on remet les filtres à zéro).
                for (k in 0 until samples) out.putShort(inputBuffer.getShort(start + 2 * k))
                if (!applied.all { it == 0f }) resetFilters()
            } else {
                updateCoefficients()
                for (f in 0 until frames) {
                    for (ch in 0 until channels) {
                        val idx = start + 2 * (f * channels + ch)
                        var x = inputBuffer.getShort(idx) / 32768f * preGain
                        val state = z[ch]
                        for (b in 0 until BANDS) {
                            val c = coef[b]
                            val s = state[b]
                            val y = c[0] * x + s[0]
                            s[0] = c[1] * x - c[3] * y + s[1]
                            s[1] = c[2] * x - c[4] * y
                            x = y
                        }
                        out.putShort((x * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                    }
                }
            }
            inputBuffer.position(start + samples * 2)
            done += frames
        }
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()
    }

    override fun onReset() {
        resetFilters()
    }

    private fun resetFilters() {
        for (ch in z) for (s in ch) s.fill(0f)
        applied = FloatArray(BANDS)
    }

    private fun updateCoefficients() {
        var changed = false
        for (b in 0 until BANDS) {
            if (applied[b].isNaN() || abs(applied[b] - gains[b]) > 0.02f) changed = true
        }
        if (!changed) return
        shelf(coef[0], LOW_HZ, gains[0], high = false)
        peak(coef[1], MID_HZ, gains[1], MID_Q)
        shelf(coef[2], minOf(HIGH_HZ, sampleRate * 0.42f), gains[2], high = true)
        // On baisse le niveau d'entrée d'autant qu'on rehausse, pour ne jamais saturer.
        val boost = gains.maxOf { it }.coerceAtLeast(0f)
        preGain = 10f.pow(-boost / 20f)
        gains.copyInto(applied)
    }

    /** Filtres en plateau (graves ou aigus), d'après les formules classiques de R. Bristow-Johnson. */
    private fun shelf(c: FloatArray, hz: Float, db: Float, high: Boolean) {
        val a = 10.0.pow(db / 40.0)
        val w0 = 2 * PI * hz / sampleRate
        val cw = cos(w0)
        val alpha = sin(w0) / 2 * sqrt(2.0) // pente S = 1
        val sa = 2 * sqrt(a) * alpha
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        if (high) {
            b0 = a * ((a + 1) + (a - 1) * cw + sa)
            b1 = -2 * a * ((a - 1) + (a + 1) * cw)
            b2 = a * ((a + 1) + (a - 1) * cw - sa)
            a0 = (a + 1) - (a - 1) * cw + sa
            a1 = 2 * ((a - 1) - (a + 1) * cw)
            a2 = (a + 1) - (a - 1) * cw - sa
        } else {
            b0 = a * ((a + 1) - (a - 1) * cw + sa)
            b1 = 2 * a * ((a - 1) - (a + 1) * cw)
            b2 = a * ((a + 1) - (a - 1) * cw - sa)
            a0 = (a + 1) + (a - 1) * cw + sa
            a1 = -2 * ((a - 1) + (a + 1) * cw)
            a2 = (a + 1) + (a - 1) * cw - sa
        }
        set(c, b0, b1, b2, a0, a1, a2)
    }

    private fun peak(c: FloatArray, hz: Float, db: Float, q: Float) {
        val a = 10.0.pow(db / 40.0)
        val w0 = 2 * PI * hz / sampleRate
        val alpha = sin(w0) / (2 * q)
        val cw = cos(w0)
        set(c, 1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
    }

    private fun set(c: FloatArray, b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
        c[0] = (b0 / a0).toFloat()
        c[1] = (b1 / a0).toFloat()
        c[2] = (b2 / a0).toFloat()
        c[3] = (a1 / a0).toFloat()
        c[4] = (a2 / a0).toFloat()
    }

    private companion object {
        const val BANDS = 3
        const val LOW_HZ = 110f
        const val MID_HZ = 2_800f
        const val MID_Q = 0.9f
        const val HIGH_HZ = 7_000f
        const val GLIDE_S = 0.12f
    }
}
