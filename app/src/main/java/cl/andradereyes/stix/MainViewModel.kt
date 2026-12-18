package cl.andradereyes.stix

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cl.andradereyes.stix.data.Pack
import cl.andradereyes.stix.data.StickerStore
import cl.andradereyes.stix.data.WhatsApp
import cl.andradereyes.stix.media.AudioClip
import cl.andradereyes.stix.media.Downloader
import cl.andradereyes.stix.media.FrameSource
import cl.andradereyes.stix.media.LoopMode
import cl.andradereyes.stix.media.Sources
import cl.andradereyes.stix.media.StickerRenderer
import cl.andradereyes.stix.media.Transform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.math.max
import kotlin.math.min

/** Qué está haciendo la app ahora. progress = null significa "sin porcentaje". */
data class Busy(val label: String, val progress: Float? = null)

/** Aviso corto que sale abajo. */
data class Notice(val text: String, val ok: Boolean = false)

enum class SoundMode { NONE, VIDEO, FILE }

/** Sonido elegido en el editor. [envelope] es la forma de onda de todo el archivo. */
data class Sound(
    val mode: SoundMode = SoundMode.NONE,
    val file: File? = null,
    val durationMs: Long = 0,
    val envelope: FloatArray? = null,
    /** Dónde empieza el tramo cuando el sonido viene de un archivo aparte. */
    val offsetMs: Long = 0,
)

data class EditorState(
    val source: FrameSource,
    val preview: Bitmap,
    val previewMs: Long = 0,
    val animated: Boolean,
    val startMs: Long = 0,
    val endMs: Long,
    val filmstrip: List<Bitmap> = emptyList(),
    val loop: LoopMode = LoopMode.NORMAL,
    val playFrames: List<Bitmap>? = null,
    /** Momento del video (ms) que corresponde a cada fotograma de la vista previa. */
    val playTimes: List<Long> = emptyList(),
    val playFrameMs: Long = 100L,
    val loadingPlayback: Boolean = false,
    /** Cuánto lleva preparada la vista previa animada (0..1). */
    val playProgress: Float = 0f,
    /** Cuadros por segundo que caben en 500 KB para el tramo actual; null mientras se calcula. */
    val fps: Int? = null,
    /** Pista de sonido del propio video, si tiene. */
    val videoAudio: File? = null,
    val sound: Sound = Sound(),
) {
    val canAnimate get() = source.durationMs > 0
    val animatedMode get() = animated && canAnimate

    /** Largo del sticker animado ya con el efecto de bucle. */
    val finalLenMs get() = (endMs - startMs) * (if (loop == LoopMode.BOOMERANG) 2 else 1)

    /** Cuánto dura el sonido como máximo: lo que dura la animación, o 10 s en un sticker fijo. */
    val soundWindowMs get() = if (animatedMode) min(finalLenMs, AudioClip.MAX_MS) else AudioClip.MAX_MS

    /** Tramo (inicio, largo) del archivo de sonido que irá en el sticker, o null si va sin sonido. */
    val soundRange: Pair<Long, Long>?
        get() = when (sound.mode) {
            SoundMode.NONE -> null
            SoundMode.VIDEO -> {
                val start = if (animatedMode) startMs else previewMs
                val len = if (animatedMode) endMs - startMs else soundWindowMs
                start to min(len, sound.durationMs - start).coerceAtLeast(0)
            }
            SoundMode.FILE -> sound.offsetMs to min(soundWindowMs, sound.durationMs - sound.offsetMs).coerceAtLeast(0)
        }
}

/** Sticker recién guardado: se muestra para ponerle nombre al pack. */
data class Saved(val pack: Pack, val sticker: String)

data class UiState(
    val packs: List<Pack> = emptyList(),
    val added: Set<String> = emptySet(),
    val busy: Busy? = null,
    val editor: EditorState? = null,
    val saved: Saved? = null,
)

class MainViewModel(private val app: Application) : AndroidViewModel(app) {

    val store = StickerStore(app)
    private val _state = MutableStateFlow(UiState(packs = store.packs()))
    val state = _state.asStateFlow()

    // Los mensajes van por un canal: así no se pierden aunque la pantalla se redibuje.
    private val _messages = Channel<Notice>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val sourceLock = Mutex()
    private var previewJob: Job? = null
    private var workJob: Job? = null
    private var clipJob: Job? = null
    private var playJob: Job? = null

    private fun busy(label: String, progress: Float? = null) =
        _state.update { it.copy(busy = Busy(label, progress)) }

    // ---------- Entrada ----------

    fun openLink(text: String) {
        val url = Downloader.extractUrl(text)
        if (url == null) {
            showMessage("Eso no parece un link")
            return
        }
        load {
            Downloader.fetch(url, app.cacheDir, onStage = { label, p -> busy(label, p) }) { Sources.open(it) }
        }
    }

    fun openUri(uri: Uri) = load {
        withContext(Dispatchers.IO) {
            busy("Abriendo archivo")
            Sources.open(copyToCache(uri, "in_"))
        }
    }

    private fun copyToCache(uri: Uri, prefix: String): File {
        val file = File(app.cacheDir, "$prefix${System.currentTimeMillis()}")
        val input = app.contentResolver.openInputStream(uri) ?: throw UserError("No pude abrir ese archivo")
        input.use { i -> file.outputStream().use { i.copyTo(it) } }
        return file
    }

    private fun load(block: suspend () -> FrameSource) {
        if (_state.value.busy != null) return
        closeEditor()
        busy("Preparando")
        workJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    app.cacheDir.listFiles { f -> f.name.startsWith("in_") || f.name.startsWith("aud_") }
                        ?.forEach { it.delete() }
                }
                val source = block()
                busy("Preparando editor")
                val preview = withContext(Dispatchers.Default) {
                    source.frameAt(0).copy(Bitmap.Config.ARGB_8888, false)
                }
                val videoAudio = withContext(Dispatchers.IO) { source.audioFile }
                _state.update {
                    it.copy(
                        editor = EditorState(
                            source = source,
                            preview = preview,
                            animated = source.durationMs > 0,
                            endMs = min(source.durationMs, StickerRenderer.DEFAULT_CLIP_MS),
                            videoAudio = videoAudio,
                        )
                    )
                }
                if (source.durationMs > 0) {
                    loadFilmstrip(source)
                    refreshClip()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(friendly(e))
            } finally {
                _state.update { it.copy(busy = null) }
            }
        }
    }

    // ---------- Editor ----------

    private fun loadFilmstrip(source: FrameSource) {
        viewModelScope.launch {
            val thumbs = withContext(Dispatchers.Default) {
                sourceLock.withLock {
                    val n = 8
                    List(n) { i -> StickerRenderer.thumb(source.frameAt(source.durationMs * i / n), 160) }
                }
            }
            updateEditor(source) { it.copy(filmstrip = thumbs) }
        }
    }

    fun setAnimated(animated: Boolean) {
        val ed = _state.value.editor ?: return
        updateEditor(ed.source) { it.copy(animated = animated).clampSound() }
        if (animated) {
            previewAt(ed.startMs)
            if (ed.playFrames == null) refreshClip()
        }
    }

    fun setLoop(loop: LoopMode) {
        val ed = _state.value.editor ?: return
        val maxLen = StickerRenderer.maxClipMs(loop)
        val end = if (ed.endMs - ed.startMs > maxLen) ed.startMs + maxLen else ed.endMs
        updateEditor(ed.source) { it.copy(loop = loop, endMs = end).resetPlayback().clampSound() }
        refreshClip()
    }

    fun setRange(startMs: Long, endMs: Long) {
        val ed = _state.value.editor ?: return
        updateEditor(ed.source) { it.copy(startMs = startMs, endMs = endMs).resetPlayback().clampSound() }
        previewAt(startMs)
        refreshClip()
    }

    private fun EditorState.resetPlayback() =
        copy(playFrames = null, playTimes = emptyList(), loadingPlayback = false, playProgress = 0f, fps = null)

    /**
     * Cada vez que cambia el tramo: calcula cuántos fps caben y deja lista la vista previa,
     * sin esperar a que el usuario toque play.
     */
    private fun refreshClip() {
        val ed = _state.value.editor ?: return
        if (!ed.canAnimate) return
        clipJob?.cancel()
        clipJob = viewModelScope.launch {
            val fps = withContext(Dispatchers.Default) {
                sourceLock.withLock {
                    runCatching { StickerRenderer.estimateFps(ed.source, ed.startMs, ed.endMs, ed.loop) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrDefault(DEFAULT_FPS)
                }
            }
            updateEditor(ed.source) {
                if (it.startMs == ed.startMs && it.endMs == ed.endMs && it.loop == ed.loop) it.copy(fps = fps) else it
            }
            preparePlayback()
        }
    }

    fun previewAt(ms: Long) {
        val ed = _state.value.editor ?: return
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val bmp = withContext(Dispatchers.Default) {
                sourceLock.withLock { ed.source.frameAt(ms).copy(Bitmap.Config.ARGB_8888, false) }
            }
            updateEditor(ed.source) { it.copy(preview = bmp, previewMs = ms) }
        }
    }

    // ---------- Sonido ----------

    fun soundOff() {
        val ed = _state.value.editor ?: return
        updateEditor(ed.source) { it.copy(sound = Sound()) }
    }

    fun soundFromVideo() {
        val ed = _state.value.editor ?: return
        val file = ed.videoAudio ?: return
        loadSound(ed.source, SoundMode.VIDEO, file)
    }

    fun soundFromUri(uri: Uri) {
        val ed = _state.value.editor ?: return
        viewModelScope.launch {
            val file = runCatching { withContext(Dispatchers.IO) { copyToCache(uri, "aud_") } }
                .getOrElse {
                    showMessage("No pude abrir ese audio")
                    return@launch
                }
            loadSound(ed.source, SoundMode.FILE, file)
        }
    }

    private fun loadSound(source: FrameSource, mode: SoundMode, file: File) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.Default) {
                runCatching {
                    val dur = if (mode == SoundMode.VIDEO) source.durationMs else AudioClip.durationMs(file)
                    if (dur <= 0) throw UserError("Ese archivo no tiene sonido")
                    Sound(mode, file, dur, AudioClip.envelope(file, WAVE_BINS, dur))
                }
            }
            loaded.onSuccess { s -> updateEditor(source) { it.copy(sound = s).clampSound() } }
                .onFailure { showMessage(if (it is UserError) it.message ?: "Ese audio no sirve" else "No pude leer ese audio") }
        }
    }

    fun setSoundOffset(ms: Long) {
        val ed = _state.value.editor ?: return
        updateEditor(ed.source) { it.copy(sound = it.sound.copy(offsetMs = ms)).clampSound() }
    }

    private fun EditorState.clampSound(): EditorState {
        if (sound.mode != SoundMode.FILE) return this
        val maxOffset = max(0L, sound.durationMs - soundWindowMs)
        return copy(sound = sound.copy(offsetMs = sound.offsetMs.coerceIn(0L, maxOffset)))
    }

    /**
     * Saca los fotogramas del tramo elegido (en baja resolución) para reproducirlos en el editor,
     * ya con el efecto de bucle aplicado, igual que quedará el sticker.
     */
    fun preparePlayback() {
        val ed = _state.value.editor ?: return
        if (ed.playFrames != null || ed.loadingPlayback || !ed.canAnimate) return
        updateEditor(ed.source) { it.copy(loadingPlayback = true, playProgress = 0f) }
        val start = ed.startMs
        val end = ed.endMs
        val loop = ed.loop
        val fps = ed.fps ?: DEFAULT_FPS
        playJob?.cancel()
        playJob = viewModelScope.launch {
            val dur = (end - start).coerceAtLeast(100L)
            val n = (dur * fps / 1000L).toInt().coerceIn(2, MAX_PREVIEW_FRAMES)
            val times = List(n) { i -> start + dur * i / n }
            val forward = withContext(Dispatchers.Default) {
                val job = coroutineContext[Job]
                val out = ArrayList<Bitmap>(n)
                sourceLock.withLock {
                    ed.source.framesAt(times, PREVIEW_SIDE) { i, b ->
                        out += StickerRenderer.thumb(b, PREVIEW_SIDE)
                        if (i % 4 == 3) updateEditor(ed.source) { it.copy(playProgress = (i + 1f) / n) }
                        job?.isActive != false
                    }
                }
                ensureActive()
                out
            }
            val (frames, frameTimes) = withContext(Dispatchers.Default) {
                when (loop) {
                    LoopMode.NORMAL -> forward to times
                    LoopMode.BOOMERANG -> {
                        val back = forward.subList(1, n - 1).asReversed()
                        val backTimes = times.subList(1, n - 1).asReversed()
                        (forward + back) to (times + backTimes)
                    }
                    LoopMode.CROSSFADE -> {
                        val fade = StickerRenderer.fadeFrames(n)
                        val blended = forward.mapIndexed { i, b ->
                            val k = i - (n - fade)
                            if (k < 0) b
                            else b.copy(Bitmap.Config.ARGB_8888, true).also {
                                StickerRenderer.blendInto(it, forward[0], (k + 1f) / (fade + 1f))
                            }
                        }
                        blended to times
                    }
                }
            }
            updateEditor(ed.source) {
                if (it.startMs == start && it.endMs == end && it.loop == loop) {
                    it.copy(
                        playFrames = frames,
                        playTimes = frameTimes,
                        playFrameMs = dur / n,
                        loadingPlayback = false,
                        playProgress = 1f,
                    )
                } else {
                    it.copy(loadingPlayback = false)
                }
            }
        }
    }

    private fun updateEditor(source: FrameSource, change: (EditorState) -> EditorState) {
        _state.update { st ->
            val cur = st.editor
            if (cur != null && cur.source === source) st.copy(editor = change(cur)) else st
        }
    }

    fun closeEditor() {
        val ed = _state.value.editor ?: return
        previewJob?.cancel()
        clipJob?.cancel()
        playJob?.cancel()
        _state.update { it.copy(editor = null) }
        viewModelScope.launch(Dispatchers.Default) { sourceLock.withLock { ed.source.close() } }
    }

    fun save(t: Transform) {
        val ed = _state.value.editor ?: return
        if (_state.value.busy != null) return
        val animated = ed.animatedMode
        busy("Creando sticker", 0f)
        workJob = viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    sourceLock.withLock {
                        if (animated) {
                            StickerRenderer.encodeAnimated(
                                ed.source, t, ed.startMs, ed.endMs, ed.loop, ed.fps ?: DEFAULT_FPS,
                            ) { attempt, p ->
                                busy(
                                    if (attempt == 0) "Creando sticker" else "Ajustando el peso para WhatsApp (${attempt + 1})",
                                    p,
                                )
                            }
                        } else {
                            StickerRenderer.encodeStatic(StickerRenderer.render(ed.preview, t))
                        }
                    }
                }
                // Si el sonido no queda como lo pide WhatsApp, el sticker se guarda igual, sin sonido.
                var soundLost = false
                val sound = ed.soundRange?.let { (start, len) ->
                    busy("Preparando el sonido")
                    withContext(Dispatchers.Default) {
                        runCatching { AudioClip.make(ed.sound.file!!, start, len) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                    }.also { if (it == null) soundLost = true }
                }
                busy("Guardando")
                val pack = withContext(Dispatchers.IO) { store.add(bytes, animated, sound) }
                closeEditor()
                _state.update { it.copy(packs = store.packs(), saved = Saved(pack, pack.stickers.last())) }
                if (soundLost) showMessage("Guardado sin sonido")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(friendly(e))
            } finally {
                _state.update { it.copy(busy = null) }
            }
        }
    }

    fun cancelWork() {
        workJob?.cancel()
        _state.update { it.copy(busy = null) }
    }

    fun dismissSaved() = _state.update { it.copy(saved = null) }

    // ---------- Packs ----------

    fun stickerFile(pack: Pack, name: String) = store.stickerFile(pack.id, name)

    fun delete(pack: Pack, name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            store.delete(pack.id, name)
            _state.update { it.copy(packs = store.packs()) }
        }
    }

    fun rename(packId: String, name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (store.rename(packId, name)) _state.update { it.copy(packs = store.packs()) }
        }
    }

    fun addIntent(pack: Pack): Intent? = WhatsApp.addIntent(app, pack)

    fun markSent(packId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            store.markSent(packId)
            _state.update { it.copy(packs = store.packs()) }
        }
    }

    /**
     * WhatsApp rechazó el pack. Si iba con sonidos, se marcan como rechazados para esta versión de
     * WhatsApp y se devuelve el pack para reintentar sin ellos. null si no hay nada que reintentar.
     */
    fun onRejected(packId: String): Pack? {
        val pack = store.packs().firstOrNull { it.id == packId } ?: return null
        val version = WhatsApp.version(app) ?: return null
        if (!pack.hasSounds || pack.soundsRejectedBy == version) return null
        store.rejectSounds(packId, version)
        val updated = store.packs().firstOrNull { it.id == packId }
        _state.update { it.copy(packs = store.packs()) }
        return updated
    }

    fun refreshAdded() {
        viewModelScope.launch(Dispatchers.IO) {
            val added = store.packs().filter { WhatsApp.isAdded(app, it) }.map { it.id }.toSet()
            _state.update { it.copy(added = added) }
        }
    }

    // ---------- Mensajes ----------

    fun showMessage(text: String, ok: Boolean = false) {
        _messages.trySend(Notice(text, ok))
    }

    private fun friendly(e: Exception): String = when (e) {
        is UserError -> e.message ?: "Algo salió mal"
        is UnknownHostException -> "Sin conexión a internet"
        is SocketTimeoutException -> "El sitio tardó demasiado en responder"
        is IOException -> "No se pudo descargar (${e.message ?: e.javaClass.simpleName})"
        else -> "Algo salió mal (${e.javaClass.simpleName}: ${e.message ?: "sin detalle"})"
    }

    override fun onCleared() {
        _state.value.editor?.source?.close()
    }

    companion object {
        const val WAVE_BINS = 64
        private const val DEFAULT_FPS = 12
        private const val PREVIEW_SIDE = 300
        private const val MAX_PREVIEW_FRAMES = 240
    }
}
