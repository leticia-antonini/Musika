package dev.musika.player

/**
 * Decide quando uma faixa conta como ouvida, como o Last.fm: depois de tocar de verdade metade da
 * duração ou 4 minutos (o que vier primeiro). Faixas com menos de 30 s não contam. Só o tempo tocando
 * soma: pausa e seek não contam, então pular para o fim não vale uma escuta.
 *
 * [now] é o relógio monotônico (elapsedRealtime) e [wallClock] a hora real, que vai como "playedAt"
 * (o momento em que a escuta começou).
 */
class ListenTracker(
    private val now: () -> Long,
    private val wallClock: () -> Long,
    private val onListen: (trackId: Long, playedAt: Long) -> Unit,
) {
    private var trackId: Long? = null
    private var durationMs: Long = 0
    private var playedMs: Long = 0
    private var playingSince: Long? = null
    private var startedAt: Long? = null
    private var counted = false

    /** Uma faixa nova (ou a mesma de novo, no repetir) começou. */
    fun start(trackId: Long?, durationMs: Long, playing: Boolean) {
        this.trackId = trackId
        this.durationMs = durationMs
        playedMs = 0
        counted = false
        startedAt = null
        playingSince = null
        setPlaying(playing)
    }

    /** A duração só fica conhecida depois que o player prepara a faixa. */
    fun setDuration(durationMs: Long) {
        if (durationMs > 0) this.durationMs = durationMs
        check()
    }

    fun setPlaying(playing: Boolean) {
        val t = now()
        if (playing && playingSince == null) {
            playingSince = t
            if (startedAt == null) startedAt = wallClock()
        } else if (!playing) {
            playingSince?.let { playedMs += t - it }
            playingSince = null
        }
        check()
    }

    /** Quanto ainda falta tocar para contar, ou null quando não há o que esperar. */
    fun remainingMs(): Long? {
        val target = thresholdMs() ?: return null
        if (counted || trackId == null) return null
        return (target - played()).coerceAtLeast(0)
    }

    /** Conta a escuta se já passou do ponto. Chamado nas mudanças de estado e por um timer. */
    fun check() {
        val id = trackId ?: return
        val target = thresholdMs() ?: return
        if (!counted && played() >= target) {
            counted = true
            onListen(id, startedAt ?: wallClock())
        }
    }

    /** A faixa acompanhada agora (null antes da primeira). */
    val currentId: Long? get() = trackId

    /** Quanto a faixa atual tocou de verdade até agora (ms). */
    fun playedMs(): Long = played()

    private fun played(): Long = playedMs + (playingSince?.let { now() - it } ?: 0)

    private fun thresholdMs(): Long? {
        // Duração desconhecida (ainda carregando): espera saber, a menos que já tenha passado de 4 min.
        if (durationMs <= 0) return MAX_MS
        if (durationMs < MIN_TRACK_MS) return null
        return minOf(durationMs / 2, MAX_MS)
    }

    companion object {
        const val MIN_TRACK_MS = 30_000L
        const val MAX_MS = 240_000L
    }
}
