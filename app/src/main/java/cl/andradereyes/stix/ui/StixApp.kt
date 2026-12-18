package cl.andradereyes.stix.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.andradereyes.stix.MainViewModel
import cl.andradereyes.stix.data.Pack

@Composable
fun StixApp(vm: MainViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()

    // Al volver a la app (por ejemplo desde WhatsApp) se revisa qué packs ya están agregados.
    LifecycleResumeEffect(Unit) {
        vm.refreshAdded()
        onPauseOrDispose { }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(vm::openUri)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(vm::soundFromUri)
    }

    var pendingPack by remember { mutableStateOf<String?>(null) }
    var launchAdd: (Pack) -> Unit = {}
    val whatsapp = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val packId = pendingPack
        pendingPack = null
        val error = r.data?.getStringExtra("validation_error")
        when {
            r.resultCode == Activity.RESULT_OK -> packId?.let(vm::markSent)
            r.resultCode == Activity.RESULT_CANCELED && error != null && packId != null -> {
                // Si iba con sonidos, se reintenta altiro sin ellos para no perder el pack.
                val retry = vm.onRejected(packId)
                if (retry != null) {
                    vm.showMessage("Probando sin sonido")
                    launchAdd(retry)
                } else {
                    vm.showMessage("WhatsApp: $error")
                }
            }
        }
        vm.refreshAdded()
    }
    launchAdd = { pack ->
        val intent = vm.addIntent(pack)
        if (intent == null) {
            vm.showMessage("No encontré WhatsApp")
        } else {
            try {
                pendingPack = pack.id
                whatsapp.launch(intent)
            } catch (e: ActivityNotFoundException) {
                pendingPack = null
                vm.showMessage("Tu WhatsApp no acepta packs externos")
            }
        }
    }

    BackHandler(enabled = s.editor != null) { vm.closeEditor() }

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = s.editor,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                contentKey = { it != null },
                label = "screen",
            ) { editor ->
                if (editor != null) {
                    EditorScreen(
                        ed = editor,
                        onAnimated = vm::setAnimated,
                        onRange = vm::setRange,
                        onFrame = vm::previewAt,
                        onPreparePlay = vm::preparePlayback,
                        onLoop = vm::setLoop,
                        onMotion = vm::setMotion,
                        onTransform = vm::setTransform,
                        onSoundOff = vm::soundOff,
                        onSoundVideo = vm::soundFromVideo,
                        onPickSound = { audioPicker.launch("audio/*") },
                        onSoundOffset = vm::setSoundOffset,
                        onClose = vm::closeEditor,
                        onSave = vm::save,
                    )
                } else {
                    HomeScreen(
                        packs = s.packs,
                        added = s.added,
                        saved = s.saved,
                        fileOf = vm::stickerFile,
                        onLink = vm::openLink,
                        onPick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                        },
                        onAdd = { launchAdd(it) },
                        onEmptyClipboard = { vm.showMessage("No hay nada copiado") },
                        onDelete = vm::delete,
                        onRename = { pack, name -> vm.rename(pack.id, name) },
                        onDismissSaved = vm::dismissSaved,
                    )
                }
            }

            s.busy?.let { BusyOverlay(it, onCancel = vm::cancelWork) }

            // Los avisos salen abajo, sobre la barra, y se cierran al tocarlos.
            NoticeHost(
                vm.messages,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(start = 24.dp, end = 24.dp, bottom = 96.dp),
            )
        }
    }
}
