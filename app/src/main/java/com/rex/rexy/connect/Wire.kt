package com.rex.rexy.connect

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import org.json.JSONObject

internal object Wire {
    const val VERSION = 1
    const val MAX_REQUEST = 4096
    const val MAX_RESPONSE = 262_144
    const val ALPN = "rexy-connect/1"

    fun read(input: DataInputStream): JSONObject {
        val size = input.readInt()
        if (size !in 1..MAX_REQUEST) throw IOException("Invalid request size")
        val bytes = ByteArray(size)
        input.readFully(bytes)
        return JSONObject(bytes.toString(Charsets.UTF_8))
    }

    fun write(output: DataOutputStream, message: JSONObject) {
        val bytes = message.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_RESPONSE) throw IOException("Response too large")
        output.writeInt(bytes.size)
        output.write(bytes)
        output.flush()
    }

    fun response(id: String): JSONObject = JSONObject().put("v", VERSION).put("id", id)
}
