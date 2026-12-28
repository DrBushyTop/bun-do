package fi.bundo

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.bundo.data.InboxDatabase
import fi.bundo.data.ModelFile
import fi.bundo.data.ModelInstaller
import fi.bundo.data.ModelManifest
import fi.bundo.data.RecordingStore
import fi.bundo.speech.VoiceController
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceControllerTest {
    @Test fun canceledNativeResultCannotCreateTaskOrRemoveAudio() = interrupted({ it.cancel() }) { database, store, id ->
        assertEquals("CANCELED", database.recordings().get(id)!!.reason)
        assertTrue(store.audio(id).exists())
        assertEquals(1, database.recordings().all().size)
    }

    @Test fun discardedRecordingIsDeletedEvenWhenRecordingsAreKept() = interrupted({ it.discard() }) { database, store, id ->
        assertNull(database.recordings().get(id))
        assertFalse(store.audio(id).exists())
    }

    private fun interrupted(interrupt: (VoiceController) -> Unit, check: suspend (InboxDatabase, RecordingStore, String) -> Unit) = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "voice-controller-${UUID.randomUUID()}.db"
        val root = File(context.cacheDir, name).apply { mkdirs() }
        val database = InboxDatabase.open(context, name)
        val store = RecordingStore(database, File(root, "audio"))
        val modelRoot = File(root, "models").apply { mkdirs() }
        val directory = File(modelRoot, "model-${UUID.randomUUID()}").apply { mkdirs() }
        val fakeFile = File(directory, "test").apply { writeText("test") }
        val manifest = ModelManifest("fixture", "https://example.invalid", 1, "", "",
            listOf(ModelFile("test", 4, ModelInstaller.digest(fakeFile))))
        File(directory, "manifest-id").writeText("fixture")
        File(modelRoot, "active").writeText(directory.name)
        val decoderStarted = CountDownLatch(1)
        val decoderRelease = CountDownLatch(1)
        lateinit var controller: VoiceController
        try {
            instrumentation.runOnMainSync {
                controller = VoiceController(context, store, ModelInstaller(modelRoot, manifest)) { _, _ ->
                    decoderStarted.countDown()
                    kotlin.check(decoderRelease.await(10, TimeUnit.SECONDS))
                    "Late transcript must not commit"
                }
            }
            await { controller.state.value.loaded }
            assertTrue(controller.state.value.modelReady)
            val recording = store.begin()
            store.audio(recording.id).writeBytes(byteArrayOf(0, 1))
            instrumentation.runOnMainSync { controller.retry(recording.id) }
            assertTrue(decoderStarted.await(10, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { interrupt(controller) }
            decoderRelease.countDown()
            await { !controller.state.value.busy }
            assertTrue(database.inbox().intents().isEmpty())
            check(database, store, recording.id)
            instrumentation.runOnMainSync { controller.permissionDenied() }
            assertEquals("PERMISSION", controller.state.value.message)
        } finally {
            decoderRelease.countDown()
            instrumentation.runOnMainSync { controller.close() }
            database.close()
            context.deleteDatabase(name)
            root.deleteRecursively()
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Controller did not reach expected state" }
            Thread.sleep(20)
        }
    }
}
