package com.rex.rexy.data.backup

import android.util.JsonWriter
import com.rex.rexy.data.local.ListeningBehavior

internal fun JsonWriter.writeListeningBehavior(behavior: ListeningBehavior?) {
    if (behavior == null) return
    name("behavior").beginObject()
    behavior.depth?.let { name("depth").value(it.name) }
    behavior.uniqueHeardMs?.let { name("uniqueHeardMs").value(it) }
    behavior.lastPositionMs?.let { name("lastPositionMs").value(it) }
    behavior.startReason?.let { name("startReason").value(it.name) }
    behavior.endReason?.let { name("endReason").value(it.name) }
    behavior.interruptionCount?.let { name("interruptionCount").value(it.toLong()) }
    behavior.lastMeaningfulAtMs?.let { name("lastMeaningfulAtMs").value(it) }
    endObject()
}
