package cl.andradereyes.stix

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cl.andradereyes.stix.data.EditRecord
import cl.andradereyes.stix.data.Pack
import cl.andradereyes.stix.data.StickerStore
import cl.andradereyes.stix.data.WhatsApp
import cl.andradereyes.stix.media.AudioClip
import cl.andradereyes.stix.media.Downloader
import cl.andradereyes.stix.media.FrameSource
import cl.andradereyes.stix.media.LoopMode
import cl.andradereyes.stix.media.Motion
import cl.andradereyes.stix.media.Sources
import cl.andradereyes.stix.media.StickerRenderer
import cl.andradereyes.stix.media.Transform
import cl.andradereyes.stix.media.VideoSource
import cl.andradereyes.stix.media.VideoTrim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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

enum class BusyStage { SEARCH, DOWNLOAD, OPEN }

/** Trabajo en curso: etapa, avance (si se sabe) y cuadros del video para mostrar mientras tanto. */
data class Busy(
    val label: String,
    val progress: Float? = null,
    val frames: List<Bitmap> = emptyList(),
    val detail: String? = null,
    val stage: BusyStage? = null,
)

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
    /** Miniaturas del tramo visible cuando la tira tiene zoom, y ese tramo (ms). */
    val zoomStrip: List<Bitmap> = emptyList(),
    val zoomWindow: Pair<Long, Long>? = null,
    val loop: LoopMode = LoopMode.NORMAL,
    val playFrames: List<Bitmap>? = null,
    /** Momento del video (ms) que corresponde a cada fotograma de la vista previa. */
    val playTimes: List<Long> = emptyList(),
    val playFrameMs: Long = 100L,
    /** Cuadros de la vista previa que ya están listos, para reproducir mientras se cargan los demás. */
    val partialFrames: List<Bitmap> = emptyList(),
    val loadingPlayback: Boolean = false,
    /** Cuánto lleva preparada la vista previa animada (0..1). */
    val playProgress: Float = 0f,
    /** Cuánto cabe en 500 KB para este tramo; null mientras se mide. */
    val plan: StickerRenderer.ClipPlan? = null,
    /** Modo elegido a mano; null = automático. */
    val chosenMotion: Motion? = null,
    /** Posición y zoom actuales del lienzo (para crear el sticker real en segundo plano). */
    val transform: Transform = Transform(),
    /** Sticker real ya creado para el estado actual, si está listo. */
    val real: RealSticker? = null,
    /** Pista de sonido del propio video, si tiene. */
    val videoAudio: File? = null,
    val sound: Sound = Sound(),
    /** Menos nitidez a cambio de más segundos en cada modo. */
    val soft: Boolean = false,
    /** Sticker que se está volviendo a editar (pack, nombre); null si es uno nuevo. */
    val replacing: Pair<String, String>? = null,
) {
    val canAnimate get() = source.durationMs > 0
    val animatedMode get() = animated && canAnimate

    /** Tramo máximo (ms) de cada modo según lo que cabe. */
    fun maxMsFor(m: Motion): Long {
        val p = plan ?: return StickerRenderer.maxClipMs(loop)
        return p.maxMsAt(m.fps ?: FPS_FLOOR, soft)
    }

    /** El modo que elige la app: el más fluido en que cabe todo el tramo. */
    val autoMotion: Motion
        get() {
            val len = endMs - startMs
            return when {
                plan == null -> Motion.BALANCED
                len <= maxMsFor(Motion.FLUID) -> Motion.FLUID
                len <= maxMsFor(Motion.BALANCED) -> Motion.BALANCED
                else -> Motion.LONG
            }
        }

    val motion get() = chosenMotion ?: autoMotion

    /** Fin real del tramo: si el modo elegido no alcanza para todo, se acorta. */
    val clipEndMs get() = min(endMs, startMs + maxMsFor(motion))

    /** Cuadros por segundo del sticker. */
    val fps: Int
        get() = motion.fps ?: (plan?.fpsFor(clipEndMs - startMs, soft) ?: DEFAULT_FPS)

    /** Lo que tiene que coincidir para reutilizar el sticker real ya creado. */
    val realKey get() = RealKey(startMs, clipEndMs, loop, fps, transform, soft)
    val realReady get() = real != null && real.key == realKey

    /** Largo del sticker animado ya con el efecto de bucle. */
    val finalLenMs get() = (clipEndMs - startMs) * (if (loop == LoopMode.BOOMERANG) 2 else 1)

    companion object {
        const val DEFAULT_FPS = 12
        private const val FPS_FLOOR = 6
    }

    /** Cuánto dura el sonido como máximo: lo que dura la animación, o 10 s en un sticker fijo. */
    val soundWindowMs get() = if (animatedMode) min(finalLenMs, AudioClip.MAX_MS) else AudioClip.MAX_MS

    /** Tramo (inicio, largo) del archivo de sonido que irá en el sticker, o null si va sin sonido. */
    val soundRange: Pair<Long, Long>?
        get() = when (sound.mode) {
            SoundMode.NONE -> null
            SoundMode.VIDEO -> {
                val start = if (animatedMode) startMs else previewMs
                val len = if (animatedMode) clipEndMs - startMs else soundWindowMs
                start to min(len, sound.durationMs - start).coerceAtLeast(0)
            }
            SoundMode.FILE -> sound.offsetMs to min(soundWindowMs, sound.durationMs - sound.offsetMs).coerceAtLeast(0)
        }
}

data class RealKey(val startMs: Long, val endMs: Long, val loop: LoopMode, val fps: Int, val transform: Transform, val soft: Boolean)

/** Sticker animado ya creado en segundo plano: si nada cambió, «Listo» lo guarda al tiro. */
class RealSticker(val key: RealKey, val bytes: ByteArray)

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
    private var realJob: Job? = null
    private var filmstripJob: Job? = null

    /** Cambia la etapa; los cuadros que ya se estaban mostrando siguen. */
    private fun busy(
        label: String,
        progress: Float? = null,
        frames: List<Bitmap>? = null,
        detail: String? = null,
        stage: BusyStage? = null,
    ) = _state.update {
        it.copy(busy = Busy(label, progress, frames ?: it.busy?.frames.orEmpty(), detail, stage))
    }

    // ---------- Entrada ----------

    fun openLink(text: String) {
        val url = Downloader.extractUrl(text)
        if (url == null) {
            showMessage("Eso no parece un link")
            return
        }
        load {
            Downloader.fetch(
                url,
                app.cacheDir,
                onStage = { stage, label, detail, p ->
                    val s = when (stage) {
                        Downloader.Stage.SEARCH -> BusyStage.SEARCH
                        Downloader.Stage.DOWNLOAD -> BusyStage.DOWNLOAD
                        Downloader.Stage.OPEN -> BusyStage.OPEN
                    }
                    busy(label, p, detail = detail, stage = s)
                },
                onThumb = { thumb ->
                    _state.update { st ->
                        val cur = st.busy
                        if (cur != null && cur.frames.isEmpty()) st.copy(busy = cur.copy(frames = listOf(thumb))) else st
                    }
                },
            ) { Sources.open(it) }
        }
    }

    fun openUri(uri: Uri) = load {
        withContext(Dispatchers.IO) {
            busy("Abriendo", stage = BusyStage.OPEN)
            Sources.open(copyToCache(uri, "in_"))
        }
    }

    private fun copyToCache(uri: Uri, prefix: String): File {
        val file = File(app.cacheDir, "$prefix${System.currentTimeMillis()}")
        val input = app.contentResolver.openInputStream(uri) ?: throw UserError("No pude abrir ese archivo")
        input.use { i -> file.outputStream().use { i.copyTo(it) } }
        return file
    }

    /** Un sticker guardado que se vuelve a abrir: dónde está y cómo quedó. */
    private class Restore(val packId: String, val name: String, val record: EditRecord) {
        var soundFile: File? = null
    }

    fun canReedit(pack: Pack, name: String) = EditRecord.exists(store.packDir(pack.id), name)

    /** Abre en el editor un sticker ya hecho, con el mismo tramo, encuadre y sonido. */
    fun reedit(pack: Pack, name: String) {
        val dir = store.packDir(pack.id)
        val record = EditRecord.read(dir, name)
        if (record == null || !EditRecord.sourceFile(dir, name).exists()) {
            showMessage("Este sticker no se puede volver a editar")
            return
        }
        val restore = Restore(pack.id, name, record)
        load(restore) {
            withContext(Dispatchers.IO) {
                busy("Abriendo", stage = BusyStage.OPEN)
                val copy = File(app.cacheDir, "in_${System.currentTimeMillis()}")
                EditRecord.sourceFile(dir, name).copyTo(copy, overwrite = true)
                val snd = EditRecord.soundFile(dir, name)
                if (record.sound == SoundMode.FILE.name && snd.exists()) {
                    restore.soundFile = File(app.cacheDir, "aud_${System.currentTimeMillis()}").also { snd.copyTo(it, overwrite = true) }
                }
                Sources.open(copy)
            }
        }
    }

    private fun EditorState.restored(r: Restore): EditorState {
        val rec = r.record
        val dur = source.durationMs
        val start = rec.startMs.coerceIn(0L, max(0L, dur - 100))
        val end = rec.endMs.coerceIn(start + 100, max(start + 100, dur))
        return copy(
            animated = rec.animated && dur > 0,
            startMs = if (dur > 0) start else 0,
            endMs = if (dur > 0) end else endMs,
            previewMs = rec.previewMs.coerceIn(0L, max(0L, dur)),
            loop = rec.loop,
            chosenMotion = rec.motion,
            soft = rec.soft,
            transform = rec.transform,
            replacing = r.packId to r.name,
        )
    }

    private fun load(restore: Restore? = null, block: suspend () -> FrameSource) {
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
                busy("Abriendo", 1f, stage = BusyStage.OPEN)
                val preview = withContext(Dispatchers.Default) {
                    source.frameAt(0).copy(Bitmap.Config.ARGB_8888, false)
                }
                // El video aparece dentro de la forma de carga antes de pasar al editor.
                // Si ya se veía la imagen del post, se queda; si no, aparece el primer cuadro.
                if (_state.value.busy?.frames.isNullOrEmpty()) {
                    busy("Abriendo", 1f, frames = listOf(StickerRenderer.thumb(preview, BUSY_SIDE)), stage = BusyStage.OPEN)
                }
                delay(BUSY_REVEAL_MS)
                val videoAudio = withContext(Dispatchers.IO) { source.audioFile }
                val fresh = EditorState(
                    source = source,
                    preview = preview,
                    animated = source.durationMs > 0,
                    endMs = min(source.durationMs, StickerRenderer.DEFAULT_CLIP_MS),
                    videoAudio = videoAudio,
                )
                val editor = restore?.let { fresh.restored(it) } ?: fresh
                _state.update { it.copy(editor = editor) }
                if (restore != null) {
                    val rec = restore.record
                    if (editor.animatedMode) previewAt(editor.startMs)
                    else if (editor.previewMs > 0) previewAt(editor.previewMs)
                    when {
                        rec.sound == SoundMode.VIDEO.name && videoAudio != null -> loadSound(source, SoundMode.VIDEO, videoAudio)
                        rec.sound == SoundMode.FILE.name -> restore.soundFile?.let { loadSound(source, SoundMode.FILE, it, rec.soundOffsetMs) }
                    }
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
        filmstripJob?.cancel()
        filmstripJob = viewModelScope.launch {
            val thumbs = withContext(Dispatchers.Default) {
                sourceLock.withLock {
                    val n = 8
                    runCatching {
                        List(n) { i -> StickerRenderer.thumb(source.frameAt(source.durationMs * i / n), 160) }
                    }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                }
            } ?: return@launch
            updateEditor(source) { it.copy(filmstrip = thumbs) }
        }
    }

    private var zoomJob: Job? = null

    /** La tira se acercó a [fromMs, toMs]: miniaturas nuevas para ese tramo. null = sin zoom. */
    fun zoomStrip(fromMs: Long, toMs: Long) {
        val ed = _state.value.editor ?: return
        zoomJob?.cancel()
        if (toMs - fromMs >= ed.source.durationMs * 0.97) {
            updateEditor(ed.source) { it.copy(zoomStrip = emptyList(), zoomWindow = null) }
            return
        }
        zoomJob = viewModelScope.launch {
            delay(ZOOM_DELAY_MS)
            val n = 8
            val thumbs = withContext(Dispatchers.Default) {
                sourceLock.withLock {
                    runCatching {
                        List(n) { i -> StickerRenderer.thumb(ed.source.frameAt(fromMs + (toMs - fromMs) * (2 * i + 1) / (2 * n)), 160) }
                    }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                }
            } ?: return@launch
            updateEditor(ed.source) { it.copy(zoomStrip = thumbs, zoomWindow = fromMs to toMs) }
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
        realJob?.cancel()
        val maxLen = StickerRenderer.maxClipMs(loop)
        val end = if (ed.endMs - ed.startMs > maxLen) ed.startMs + maxLen else ed.endMs
        updateEditor(ed.source) { it.copy(loop = loop, endMs = end).resetPlayback().clampSound() }
        refreshClip()
    }

    fun setRange(startMs: Long, endMs: Long) {
        val ed = _state.value.editor ?: return
        realJob?.cancel()
        updateEditor(ed.source) { it.copy(startMs = startMs, endMs = endMs).resetPlayback().clampSound() }
        previewAt(startMs)
        refreshClip()
    }

    /** Elegir un modo a mano; tocar el que ya estaba elegido vuelve a automático. */
    fun setMotion(m: Motion) {
        val ed = _state.value.editor ?: return
        realJob?.cancel()
        val chosen = if (ed.chosenMotion == m) null else m
        updateEditor(ed.source) { it.copy(chosenMotion = chosen).resetPlayback().clampSound() }
        preparePlayback()
    }

    fun setSoft(soft: Boolean) {
        val ed = _state.value.editor ?: return
        if (ed.soft == soft) return
        realJob?.cancel()
        updateEditor(ed.source) {
            val next = it.copy(soft = soft)
            if (next.clipEndMs == it.clipEndMs && next.fps == it.fps) next.copy(real = null) else next.resetPlayback()
        }
        preparePlayback()
        scheduleReal()
    }

    /** El lienzo cambió de posición o zoom: el sticker real hay que rehacerlo. */
    fun setTransform(t: Transform) {
        val ed = _state.value.editor ?: return
        if (ed.transform == t) return
        realJob?.cancel()
        updateEditor(ed.source) { it.copy(transform = t) }
        // Cuánto cabe depende de cuánto del cuadro ocupa el video: se vuelve a medir.
        if (ed.animatedMode) refreshClip() else scheduleReal()
    }

    private fun EditorState.resetPlayback() =
        copy(playFrames = null, playTimes = emptyList(), partialFrames = emptyList(), loadingPlayback = false, playProgress = 0f)

    /**
     * Cada vez que cambia el tramo: mide cuánto cabe en 500 KB y deja lista la vista previa,
     * sin esperar a que el usuario toque play.
     */
    private fun refreshClip() {
        val ed = _state.value.editor ?: return
        if (!ed.canAnimate) return
        clipJob?.cancel()
        clipJob = viewModelScope.launch {
            val plan = withContext(Dispatchers.Default) {
                sourceLock.withLock {
                    runCatching { StickerRenderer.analyze(ed.source, ed.startMs, ed.endMs, ed.loop, ed.transform) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                }
            }
            updateEditor(ed.source) {
                if (plan != null && it.startMs == ed.startMs && it.endMs == ed.endMs && it.loop == ed.loop) {
                    val next = it.copy(plan = plan)
                    // Si el tramo y los cuadros por segundo no cambian, la vista previa ya hecha sirve.
                    if (next.clipEndMs == it.clipEndMs && next.fps == it.fps) next else next.resetPlayback()
                } else {
                    it
                }
            }
            preparePlayback()
            scheduleReal()
        }
    }

    /**
     * Crea el sticker real en segundo plano cuando el usuario deja de tocar cosas.
     * Si sigue igual al apretar «Listo», se guarda sin esperar.
     */
    private fun scheduleReal() {
        realJob?.cancel()
        val ed = _state.value.editor ?: return
        if (!ed.animatedMode || ed.plan == null || ed.realReady) return
        realJob = viewModelScope.launch {
            delay(REAL_DELAY_MS)
            val e = _state.value.editor ?: return@launch
            if (e.source !== ed.source || e.playFrames == null) return@launch
            val key = e.realKey
            val bytes = withContext(Dispatchers.Default) {
                sourceLock.withLock {
                    runCatching {
                        StickerRenderer.encodeAnimated(e.source, key.transform, key.startMs, key.endMs, key.loop, key.fps, key.soft) { _, _ -> }
                    }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                }
            } ?: return@launch
            updateEditor(e.source) { it.copy(real = RealSticker(key, bytes)) }
        }
    }

    fun previewAt(ms: Long) {
        val ed = _state.value.editor ?: return
        realJob?.cancel()
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val bmp = withContext(Dispatchers.Default) {
                sourceLock.withLock {
                    runCatching { ed.source.frameAt(ms).copy(Bitmap.Config.ARGB_8888, false) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                }
            } ?: return@launch
            updateEditor(ed.source) { it.copy(preview = bmp, previewMs = ms) }
            scheduleReal()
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

    private fun loadSound(source: FrameSource, mode: SoundMode, file: File, offsetMs: Long = 0) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.Default) {
                runCatching {
                    val dur = if (mode == SoundMode.VIDEO) source.durationMs else AudioClip.durationMs(file)
                    if (dur <= 0) throw UserError("Ese archivo no tiene sonido")
                    Sound(mode, file, dur, AudioClip.envelope(file, WAVE_BINS, dur), offsetMs)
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
        // Crear el sticker final compite por el mismo video: la vista previa va primero.
        realJob?.cancel()
        val start = ed.startMs
        val end = ed.clipEndMs
        val loop = ed.loop
        val fps = ed.fps
        val dur = (end - start).coerceAtLeast(100L)
        val n = (dur * fps / 1000L).toInt().coerceIn(2, MAX_PREVIEW_FRAMES)
        updateEditor(ed.source) {
            it.copy(loadingPlayback = true, playProgress = 0f, partialFrames = emptyList(), playFrameMs = dur / n)
        }
        playJob?.cancel()
        playJob = viewModelScope.launch {
            val times = List(n) { i -> start + dur * i / n }
            val forward = withContext(Dispatchers.Default) {
                val job = coroutineContext[Job]
                val out = ArrayList<Bitmap>(n)
                sourceLock.withLock {
                    runCatching {
                        ed.source.framesAt(times, PREVIEW_SIDE, { job?.isActive == false }) { i, b ->
                            out += StickerRenderer.thumb(b, PREVIEW_SIDE)
                            if (i % 4 == 3) {
                                val ready = out.toList()
                                updateEditor(ed.source) { it.copy(playProgress = (i + 1f) / n, partialFrames = ready) }
                            }
                            job?.isActive != false
                        }
                    }.onFailure { if (it is CancellationException) throw it }
                }
                ensureActive()
                out.takeIf { it.size >= 2 }
            }
            if (forward == null) {
                updateEditor(ed.source) { it.copy(loadingPlayback = false) }
                showMessage("No pude preparar la vista previa")
                return@launch
            }
            val m = forward.size
            val shownTimes = times.take(m)
            val (frames, frameTimes) = withContext(Dispatchers.Default) {
                when (loop) {
                    LoopMode.NORMAL -> forward to shownTimes
                    LoopMode.BOOMERANG -> {
                        val back = forward.subList(1, m - 1).asReversed()
                        val backTimes = shownTimes.subList(1, m - 1).asReversed()
                        (forward + back) to (shownTimes + backTimes)
                    }
                    LoopMode.CROSSFADE -> {
                        val fade = StickerRenderer.fadeFrames(m)
                        val blended = forward.mapIndexed { i, b ->
                            val k = i - (m - fade)
                            if (k < 0) b
                            else b.copy(Bitmap.Config.ARGB_8888, true).also {
                                StickerRenderer.blendInto(it, forward[0], (k + 1f) / (fade + 1f))
                            }
                        }
                        blended to shownTimes
                    }
                }
            }
            updateEditor(ed.source) {
                if (it.startMs == start && it.clipEndMs == end && it.loop == loop && it.fps == fps) {
                    it.copy(
                        playFrames = frames,
                        playTimes = frameTimes,
                        playFrameMs = dur / n,
                        partialFrames = emptyList(),
                        loadingPlayback = false,
                        playProgress = 1f,
                    )
                } else {
                    it.copy(loadingPlayback = false)
                }
            }
            val now = _state.value.editor
            if (now != null && now.playFrames == null && now.source === ed.source) preparePlayback() else scheduleReal()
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
        realJob?.cancel()
        filmstripJob?.cancel()
        zoomJob?.cancel()
        _state.update { it.copy(editor = null) }
        viewModelScope.launch(Dispatchers.Default) { sourceLock.withLock { ed.source.close() } }
    }

    fun save(t: Transform) {
        val ed = _state.value.editor ?: return
        if (_state.value.busy != null) return
        val animated = ed.animatedMode
        val clip = ed.playFrames?.takeIf { animated }?.let { f -> f.filterIndexed { i, _ -> i % max(1, f.size / 16) == 0 } }
        busy("Creando sticker", 0f, frames = clip ?: listOf(StickerRenderer.thumb(ed.preview, BUSY_SIDE)))
        workJob = viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    sourceLock.withLock {
                        val real = ed.real
                        if (animated && real != null && real.key == ed.realKey.copy(transform = t)) {
                            real.bytes
                        } else if (animated) {
                            StickerRenderer.encodeAnimated(
                                ed.source, t, ed.startMs, ed.clipEndMs, ed.loop, ed.fps, ed.soft,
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
                val target = ed.replacing?.takeIf { (id, _) -> store.packs().any { it.id == id && it.animated == animated } }
                val (pack, name) = withContext(Dispatchers.IO) {
                    if (target != null) {
                        (store.replace(target.first, target.second, bytes, sound) ?: throw UserError("Ese sticker ya no está")) to target.second
                    } else {
                        store.add(bytes, animated, sound).let { it to it.stickers.last() }
                    }
                }
                withContext(Dispatchers.IO) { keepForReedit(ed.copy(transform = t), store.packDir(pack.id), name) }
                closeEditor()
                if (target != null) {
                    _state.update { it.copy(packs = store.packs()) }
                    showMessage(if (soundLost) "Guardado sin sonido" else "Sticker actualizado", ok = !soundLost)
                } else {
                    _state.update { it.copy(packs = store.packs(), saved = Saved(pack, name)) }
                    if (soundLost) showMessage("Guardado sin sonido")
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

    /**
     * Guarda junto al sticker lo necesario para volver a editarlo: del video, solo el tramo usado
     * con un margen; de lo demás, el archivo entero si no es muy grande. Si no se puede, no pasa nada.
     */
    private fun keepForReedit(ed: EditorState, dir: File, name: String) {
        val src = ed.source.file ?: return
        val dest = EditRecord.sourceFile(dir, name)
        val tmp = File(dir, "${EditRecord.stem(name)}.src.tmp")
        runCatching {
            var shift = 0L
            val trimmed = if (ed.source is VideoSource) {
                val at = if (ed.animatedMode) ed.startMs else ed.previewMs
                val until = if (ed.animatedMode) ed.clipEndMs else ed.previewMs
                VideoTrim.trim(src, tmp, at - KEEP_MARGIN_MS, until + KEEP_MARGIN_MS)?.also { shift = it }
            } else {
                null
            }
            if (trimmed == null) {
                if (src.length() > KEEP_MAX_BYTES) {
                    tmp.delete()
                    return
                }
                src.copyTo(tmp, overwrite = true)
            }
            dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            val snd = EditRecord.soundFile(dir, name)
            val soundFile = ed.sound.file
            if (ed.sound.mode == SoundMode.FILE && soundFile != null) soundFile.copyTo(snd, overwrite = true) else snd.delete()
            val record = EditRecord(
                animated = ed.animatedMode,
                startMs = (ed.startMs - shift).coerceAtLeast(0),
                endMs = (ed.endMs - shift).coerceAtLeast(0),
                previewMs = (ed.previewMs - shift).coerceAtLeast(0),
                loop = ed.loop,
                motion = ed.chosenMotion,
                soft = ed.soft,
                transform = ed.transform,
                sound = ed.sound.mode.name,
                soundOffsetMs = ed.sound.offsetMs,
            )
            EditRecord.jsonFile(dir, name).writeText(record.toJson())
        }.onFailure {
            tmp.delete()
            EditRecord.jsonFile(dir, name).delete()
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

    fun renameSticker(pack: Pack, name: String, title: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (store.renameSticker(pack.id, name, title)) _state.update { it.copy(packs = store.packs()) }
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
        private const val REAL_DELAY_MS = 800L
        private const val BUSY_SIDE = 200
        private const val BUSY_REVEAL_MS = 700L
        private const val PREVIEW_SIDE = 300
        private const val MAX_PREVIEW_FRAMES = 240
        private const val KEEP_MARGIN_MS = 3_000L
        private const val ZOOM_DELAY_MS = 250L
        private const val KEEP_MAX_BYTES = 40L * 1024 * 1024
    }
}
