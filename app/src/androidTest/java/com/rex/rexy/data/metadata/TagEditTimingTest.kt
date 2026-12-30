package com.rex.rexy.data.metadata

import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test

class TagEditTimingTest {
    @Test fun timeStagedTagEdits() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val edit = AudioTagEdit("Timing title", "Timing artist", "Timing album", "2021", null)
        for (extension in listOf("mp3", "flac", "m4a")) {
            val samples = List(30) {
                val file = MetadataCorrectionTest.fixture(app, extension)
                try {
                    val digest = audioDigest(app, Uri.fromFile(file))
                    val started = System.nanoTime()
                    stageAudioTags(app, file, edit, digest)
                    System.nanoTime() - started
                } finally {
                    file.delete()
                }
            }.drop(5).sorted()
            Log.i("RexyTagTiming", "$extension median=${samples[12] / 1_000.0}us p95=${samples[23] / 1_000.0}us")
        }
    }
}
