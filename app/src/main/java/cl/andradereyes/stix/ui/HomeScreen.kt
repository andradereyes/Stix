package cl.andradereyes.stix.ui

import android.media.MediaPlayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cl.andradereyes.stix.Saved
import cl.andradereyes.stix.data.Pack
import cl.andradereyes.stix.data.StickerStore
import java.io.File
import kotlin.math.roundToInt

/** Ancho mínimo de una tarjeta de pack: en tablet o en horizontal caben varias columnas. */
private val PACK_MIN_WIDTH = 340.dp

/** Tamaño ideal de cada sticker en la cuadrícula de un pack. */
private val CELL_TARGET = 76.dp

@Composable
fun HomeScreen(
    packs: List<Pack>,
    added: Set<String>,
    saved: Saved?,
    fileOf: (Pack, String) -> File,
    canEdit: (Pack, String) -> Boolean,
    onEdit: (Pack, String) -> Unit,
    onLink: (String) -> Unit,
    onPick: () -> Unit,
    onEmptyClipboard: () -> Unit,
    onAdd: (Pack) -> Unit,
    onDelete: (Pack, String) -> Unit,
    onRename: (Pack, String) -> Unit,
    onRenameSticker: (Pack, String, String) -> Unit,
    onDismissSaved: () -> Unit,
) {
    var menuTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var renaming by remember { mutableStateOf<Pack?>(null) }
    var renamingSticker by remember { mutableStateOf<Pair<Pack, String>?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val bars = WindowInsets.systemBars.asPaddingValues()

    fun stopSound() {
        player?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        player = null
    }

    fun playSound(file: File) {
        stopSound()
        player = runCatching {
            MediaPlayer().apply {
                setDataSource(file.path)
                setOnCompletionListener { mp ->
                    mp.release()
                    if (player === mp) player = null
                }
                setOnErrorListener { mp, _, _ ->
                    mp.release()
                    if (player === mp) player = null
                    true
                }
                prepare()
                start()
            }
        }.getOrNull()
    }

    DisposableEffect(Unit) { onDispose { stopSound() } }

    LaunchedEffect(packs, menuTarget) {
        val t = menuTarget ?: return@LaunchedEffect
        if (packs.none { it.id == t.first && t.second in it.stickers }) {
            stopSound()
            menuTarget = null
        }
    }

    val focus = LocalFocusManager.current
    val menuBlur by animateDpAsState(if (menuTarget != null) 10.dp else 0.dp, tween(200), label = "menuBlur")
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().blur(menuBlur)) {
            PaperBackground()

            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Adaptive(PACK_MIN_WIDTH),
                modifier = Modifier
                    .fillMaxSize()
                    // Tocar fuera de la barra o deslizar la lista baja el teclado.
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            focus.clearFocus()
                        }
                    },
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = bars.calculateTopPadding() + 16.dp,
                    bottom = bars.calculateBottomPadding() + 120.dp,
                ),
                verticalItemSpacing = 14.dp,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (packs.isEmpty()) {
                    item(key = "empty", span = StaggeredGridItemSpan.FullLine) { EmptyState() }
                }
                items(packs.asReversed(), key = { it.id }) { pack ->
                    PackCard(
                        pack = pack,
                        added = pack.id in added,
                        menuSticker = if (menuTarget?.first == pack.id) menuTarget?.second else null,
                        fileOf = fileOf,
                        canEdit = { name -> canEdit(pack, name) },
                        onEdit = { name -> onEdit(pack, name) },
                        onPick = onPick,
                        onAdd = { onAdd(pack) },
                        onOpenMenu = { name -> menuTarget = pack.id to name },
                        onDismissMenu = {
                            stopSound()
                            menuTarget = null
                        },
                        onPlaySound = ::playSound,
                        onRename = { renaming = pack },
                        onRenameSticker = { name ->
                            stopSound()
                            menuTarget = null
                            renamingSticker = pack to name
                        },
                        onDeleteSticker = { name ->
                            stopSound()
                            menuTarget = null
                            onDelete(pack, name)
                        },
                    )
                }
            }

            InputDock(
                onLink = onLink,
                onPick = onPick,
                onEmptyClipboard = onEmptyClipboard,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .widthIn(max = 560.dp),
            )
        }

        AnimatedVisibility(
            visible = menuTarget != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
        }
    }

    renaming?.let { pack ->
        NameSheet(
            pack = pack,
            sticker = null,
            fileOf = fileOf,
            onDone = { name ->
                onRename(pack, name)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }

    renamingSticker?.let { (pack, name) ->
        StickerNameSheet(
            initial = pack.titleOf(name),
            onDone = { title ->
                onRenameSticker(pack, name, title)
                renamingSticker = null
            },
            onDismiss = { renamingSticker = null },
        )
    }

    // Recién creado: se puede dejar el nombre del pack como está o cambiarlo.
    saved?.let { s ->
        NameSheet(
            pack = s.pack,
            sticker = s.sticker,
            fileOf = fileOf,
            onDone = { name ->
                onRename(s.pack, name)
                onDismissSaved()
            },
            onDismiss = onDismissSaved,
        )
    }
}

/** Barra flotante abajo, al alcance del pulgar: link + pegar + galería. */
@Composable
private fun InputDock(
    onLink: (String) -> Unit,
    onPick: () -> Unit,
    onEmptyClipboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun hideKeyboard() {
        keyboard?.hide()
        focus.clearFocus()
    }
    fun submit() {
        if (text.isNotBlank()) {
            hideKeyboard()
            onLink(text)
            text = ""
        }
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 10.dp,
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Link, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (text.isEmpty()) {
                        Text("Pega un link", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submit() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (text.isBlank()) {
                    // Un toque: pega y abre de inmediato.
                    IconButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        hideKeyboard()
                        val clip = clipboard.getText()?.text
                        if (clip.isNullOrBlank()) onEmptyClipboard() else onLink(clip)
                    }) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = "Pegar y abrir")
                    }
                } else {
                    IconButton(
                        onClick = { submit() },
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Abrir")
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalIconButton(
                onClick = {
                    hideKeyboard()
                    onPick()
                },
                modifier = Modifier.size(52.dp),
            ) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Elegir de la galería")
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Tres stickers de mentira, inclinados.
        Box(Modifier.size(width = 220.dp, height = 140.dp), contentAlignment = Alignment.Center) {
            val c = MaterialTheme.colorScheme
            listOf(
                Triple(-14f, -56, c.tertiaryContainer),
                Triple(10f, 56, c.secondaryContainer),
                Triple(-3f, 0, c.primaryContainer),
            ).forEach { (angle, dx, color) ->
                Box(
                    Modifier
                        .offset(x = dx.dp)
                        .size(96.dp)
                        .rotate(angle)
                        .clip(RoundedCornerShape(26.dp))
                        .background(color)
                )
            }
            Text("✨", style = MaterialTheme.typography.displaySmall)
        }
        Spacer(Modifier.height(28.dp))
        Text("Tu primer sticker", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PackCard(
    pack: Pack,
    added: Boolean,
    menuSticker: String?,
    fileOf: (Pack, String) -> File,
    canEdit: (String) -> Boolean,
    onEdit: (String) -> Unit,
    onPick: () -> Unit,
    onAdd: () -> Unit,
    onOpenMenu: (String) -> Unit,
    onDismissMenu: () -> Unit,
    onPlaySound: (File) -> Unit,
    onRename: () -> Unit,
    onRenameSticker: (String) -> Unit,
    onDeleteSticker: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(12.dp)) {
            PackHeader(pack, added, onAdd, onRename)
            Spacer(Modifier.height(10.dp))
            StickerGrid(
                pack = pack,
                menuSticker = menuSticker,
                fileOf = fileOf,
                canEdit = canEdit,
                onEdit = onEdit,
                onPick = onPick,
                onOpenMenu = onOpenMenu,
                onDismissMenu = onDismissMenu,
                onPlaySound = onPlaySound,
                onRenameSticker = onRenameSticker,
                onDeleteSticker = onDeleteSticker,
            )
        }
    }
}

private sealed interface GridCell {
    data class Sticker(val name: String) : GridCell
    data class Empty(val primary: Boolean) : GridCell
}

/** Cuadrícula que pone más o menos stickers por fila según el ancho disponible. */
@Composable
private fun StickerGrid(
    pack: Pack,
    menuSticker: String?,
    fileOf: (Pack, String) -> File,
    canEdit: (String) -> Boolean,
    onEdit: (String) -> Unit,
    onPick: () -> Unit,
    onOpenMenu: (String) -> Unit,
    onDismissMenu: () -> Unit,
    onPlaySound: (File) -> Unit,
    onRenameSticker: (String) -> Unit,
    onDeleteSticker: (String) -> Unit,
) {
    val missing = (StickerStore.MIN_PER_PACK - pack.stickers.size).coerceAtLeast(0)
    val cells = buildList<GridCell> {
        pack.stickers.asReversed().forEach { add(GridCell.Sticker(it)) }
        repeat(missing) { i -> add(GridCell.Empty(primary = i == 0)) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 7.dp
        val columns = columnsFor(maxWidth, gap)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            cells.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { cell ->
                        when (cell) {
                            is GridCell.Sticker -> {
                                val name = cell.name
                                StickerCell(
                                    file = fileOf(pack, name),
                                    version = pack.version,
                                    title = pack.titleOf(name),
                                    soundFile = pack.sounds[name]?.let { fileOf(pack, it) },
                                    menuOpen = menuSticker == name,
                                    onClick = { if (canEdit(name)) onEdit(name) else onOpenMenu(name) },
                                    onLongClick = { onOpenMenu(name) },
                                    onDismissMenu = onDismissMenu,
                                    onPlaySound = onPlaySound,
                                    onRename = { onRenameSticker(name) },
                                    onDelete = { onDeleteSticker(name) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            is GridCell.Empty -> EmptyStickerCell(
                                onClick = if (cell.primary) onPick else null,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private fun columnsFor(width: Dp, gap: Dp): Int =
    ((width + gap) / (CELL_TARGET + gap)).roundToInt().coerceIn(4, 8)

@Composable
private fun PackHeader(pack: Pack, added: Boolean, onAdd: () -> Unit, onRename: () -> Unit) {
    val n = pack.stickers.size
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onRename)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                pack.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Rounded.Edit,
                contentDescription = "Cambiar nombre",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        when {
            // WhatsApp exige mínimo 3 stickers por pack: el botón queda apagado con los puntos adentro.
            n < StickerStore.MIN_PER_PACK -> Button(onClick = {}, enabled = false) {
                ProgressDots(n, emptyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f))
            }
            added && pack.needsUpdate -> {
                // Pulso suave para que se note que hay cambios por mandar.
                val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
                    initialValue = 1f,
                    targetValue = 1.06f,
                    animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
                    label = "s",
                )
                Button(
                    onClick = onAdd,
                    modifier = Modifier.graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                    ),
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Actualizar")
                }
            }
            added -> FilledTonalButton(onClick = onAdd) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("En WhatsApp")
            }
            else -> Button(onClick = onAdd) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Agregar")
            }
        }
    }
}

@Composable
private fun ProgressDots(
    n: Int,
    modifier: Modifier = Modifier,
    emptyColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier) {
        repeat(StickerStore.MIN_PER_PACK) { i ->
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(if (i < n) MaterialTheme.colorScheme.primary else emptyColor)
            )
        }
    }
}

@Composable
private fun EmptyStickerCell(onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .drawBehind {
                val stroke = 1.5.dp.toPx()
                val half = stroke / 2f
                val radius = (18.dp.toPx() - half).coerceAtLeast(0f)
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(half, half),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(
                        width = stroke,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
                    ),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (onClick != null) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = "Elegir de la galería",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StickerCell(
    file: File,
    version: Int,
    title: String,
    soundFile: File?,
    menuOpen: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onPlaySound: (File) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
                )
                .padding(6.dp),
        ) {
            key(version) { StickerImage(file, Modifier.fillMaxSize()) }
            if (soundFile != null) SoundBadge(Modifier.align(Alignment.BottomEnd).offset(x = 3.dp, y = 3.dp))
        }
        StickerMenu(
            expanded = menuOpen,
            file = file,
            version = version,
            title = title,
            soundFile = soundFile,
            onDismiss = onDismissMenu,
            onPlaySound = onPlaySound,
            onRename = onRename,
            onDelete = onDelete,
        )
    }
}

@Composable
private fun StickerMenu(
    expanded: Boolean,
    file: File,
    version: Int,
    title: String,
    soundFile: File?,
    onDismiss: () -> Unit,
    onPlaySound: (File) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember(expanded) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = c.surfaceContainerLowest,
        shadowElevation = 12.dp,
    ) {
        Row(
            modifier = Modifier
                .widthIn(min = 188.dp, max = 240.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.surfaceContainerHigh)
                    .padding(3.dp),
            ) {
                key(version) { StickerImage(file, Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.6f))
        if (soundFile != null) {
            DropdownMenuItem(
                text = { Text("Escuchar") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null) },
                onClick = { onPlaySound(soundFile) },
            )
        }
        DropdownMenuItem(
            text = { Text("Renombrar") },
            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
            onClick = onRename,
        )
        DropdownMenuItem(
            text = {
                Text(
                    if (confirmDelete) "¿Borrar?" else "Borrar",
                    fontWeight = if (confirmDelete) FontWeight.SemiBold else FontWeight.Normal,
                )
            },
            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
            colors = MenuDefaults.itemColors(
                textColor = if (confirmDelete) c.onErrorContainer else c.error,
                leadingIconColor = if (confirmDelete) c.onErrorContainer else c.error,
            ),
            modifier = if (confirmDelete) Modifier.background(c.errorContainer) else Modifier,
            onClick = { if (confirmDelete) onDelete() else confirmDelete = true },
        )
    }
}

@Composable
private fun SoundBadge(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(18.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = "Con sonido",
            tint = MaterialTheme.colorScheme.surface,
            modifier = Modifier.size(11.dp),
        )
    }
}

/** Hoja para cambiar el nombre interno de un sticker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StickerNameSheet(
    initial: String,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember(initial) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun done() {
        val clean = StickerStore.cleanName(value.text)
        if (clean != null) onDone(clean) else onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NameInputRow(
                value = value,
                onValueChange = { if (it.text.length <= StickerStore.MAX_NAME) value = it },
                focus = focus,
                onDone = ::done,
            )
        }
    }
}

/**
 * Nombre del pack que se ve en WhatsApp. Sale al terminar un sticker (con el sticker arriba)
 * o al tocar el nombre de un pack.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NameSheet(
    pack: Pack,
    sticker: String?,
    fileOf: (Pack, String) -> File,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember(pack.id) {
        mutableStateOf(TextFieldValue(pack.name, TextRange(0, pack.name.length)))
    }
    val focus = remember { FocusRequester() }
    // Al renombrar a propósito se abre el teclado; al terminar un sticker no, para no tapar nada.
    if (sticker == null) LaunchedEffect(Unit) { focus.requestFocus() }
    fun done() = onDone(StickerStore.cleanName(value.text) ?: pack.name)

    ModalBottomSheet(
        onDismissRequest = { if (sticker != null) done() else onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val c = MaterialTheme.colorScheme
            if (sticker != null) {
                Box(
                    Modifier
                        .size(132.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .checkerboard(c.surfaceContainerHigh, c.surfaceContainerHighest)
                        .padding(10.dp)
                ) {
                    StickerImage(fileOf(pack, sticker), Modifier.fillMaxSize())
                    if (sticker in pack.sounds) SoundBadge(Modifier.align(Alignment.BottomEnd))
                }
                if (pack.stickers.size < StickerStore.MIN_PER_PACK) {
                    ProgressDots(pack.stickers.size, Modifier.padding(top = 14.dp))
                }
                Spacer(Modifier.height(18.dp))
            }
            NameInputRow(
                value = value,
                onValueChange = { if (it.text.length <= StickerStore.MAX_NAME) value = it },
                focus = focus,
                onDone = ::done,
            )
        }
    }
}

@Composable
private fun NameInputRow(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    focus: FocusRequester,
    onDone: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.widthIn(max = 480.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .height(52.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(c.surfaceContainerHigh)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Edit, contentDescription = null, tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
        }
        Spacer(Modifier.width(10.dp))
        FilledIconButton(onClick = onDone, modifier = Modifier.size(52.dp)) {
            Icon(Icons.Rounded.Check, contentDescription = "Listo")
        }
    }
}
