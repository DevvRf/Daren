package com.gamespace.app

import androidx.annotation.Keep
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/** Dedicated app_process entry point for Drag. Its stdin/stdout are reserved for JSON-RPC. */
@Keep
object DragShellMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val engine = DragShellEngine()
        val input = BufferedReader(InputStreamReader(System.`in`, StandardCharsets.UTF_8))
        val output = BufferedWriter(OutputStreamWriter(System.out, StandardCharsets.UTF_8))
        try {
            while (true) {
                val line = input.readLine() ?: break
                if (line.isBlank()) continue
                val result = try {
                    engine.handle(JSONObject(line))
                } catch (error: Throwable) {
                    JSONObject().put("id", -1).put("ok", false)
                        .put("error", error.message ?: error.javaClass.simpleName)
                }
                output.write(result.toString())
                output.newLine()
                output.flush()
                if (result.optBoolean("exit", false)) break
            }
        } finally {
            try { engine.stopAll() } catch (_: Exception) { }
            try { input.close() } catch (_: Exception) { }
            try { output.flush() } catch (_: Exception) { }
        }
    }
}
