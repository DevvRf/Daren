package com.gamespace.app

import androidx.annotation.Keep
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/** app_process entry point. Stdout is reserved for the one-line JSON RPC protocol. */
@Keep
object MacroShellMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val engine = MacroShellEngine()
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
            try { engine.handle(JSONObject().put("action", "stopAll")) } catch (_: Exception) { }
            try { input.close() } catch (_: Exception) { }
            try { output.flush() } catch (_: Exception) { }
        }
    }
}
