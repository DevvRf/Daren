package com.gamespace.app

import androidx.annotation.Keep
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/** Dedicated app_process entry point for the independent Nexus engine. */
@Keep
object NexusShellMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val engine = NexusShellEngine()
        val inputStream = java.lang.System::class.java.getField("in").get(null) as java.io.InputStream
        val input = BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8))
        val output = BufferedWriter(OutputStreamWriter(java.lang.System.out, StandardCharsets.UTF_8))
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
            try { input.close() } catch (_: Exception) { }
            try { output.flush() } catch (_: Exception) { }
        }
    }
}
