package com.gamespace.app

import androidx.annotation.Keep
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/** Dedicated Shizuku app_process entry point; stdout is reserved for JSON-RPC replies. */
@Keep
object DragRuntimeMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val engine = DragRuntimeEngine()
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
            try { engine.handle(JSONObject().put("action", "releaseAll")) } catch (_: Throwable) { }
            try { input.close() } catch (_: Exception) { }
            try { output.flush() } catch (_: Exception) { }
        }
    }
}
