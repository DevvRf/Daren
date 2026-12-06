package com.gamespace.app

import android.net.LocalServerSocket
import android.net.LocalSocket
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** Shizuku app_process RPC host. Local abstract socket is token- and peer-UID-checked. */
object SensitivityShellMain {
    private const val CONFIG = "/data/local/tmp/com.gamespace.app/sens.json"
    private val running = AtomicBoolean(false)
    private var engineThread: Thread? = null

    private fun stopEngine() {
        val thread = engineThread
        if (thread != null && thread.isAlive) {
            try { Thread.sleep(25) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            SensitivityNative.nativeStop()
            try { thread.join(1800) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        running.set(false)
    }

    @JvmStatic fun main(args: Array<String>) {
        if (args.size < 4) return
        val libraryPath: String
        try {
            val lib = File(args[0]).canonicalFile
            libraryPath = lib.path
            require((libraryPath.startsWith("/data/app/") || libraryPath.startsWith("/mnt/expand/")) && !libraryPath.contains("..") && libraryPath.contains("com.gamespace.app")) { "Path native library ditolak" }
            System.load(libraryPath)
        } catch (t: Throwable) {
            System.err.println("SENS_INIT_ERROR:${t.message ?: t.javaClass.simpleName}")
            return
        }

        val socketName = args[1]
        val sessionToken = args[2]
        val expectedAppUid = args[3].toIntOrNull() ?: return
        try {
            LocalServerSocket(socketName).use { server ->
                server.accept().use { client ->
                    val peerUid = client.peerCredentials.uid
                    require(peerUid == expectedAppUid) { "Peer UID ditolak: $peerUid" }
                    val input = BufferedReader(InputStreamReader(client.inputStream, Charsets.UTF_8))
                    val output = PrintWriter(client.outputStream, true)
                    val receivedToken = input.readLine() ?: throw IllegalStateException("Handshake kosong")
                    require(MessageDigest.isEqual(sessionToken.toByteArray(Charsets.UTF_8), receivedToken.toByteArray(Charsets.UTF_8))) { "Token sesi tidak cocok" }
                    while (true) {
                        val line = input.readLine() ?: break
                        val id: Long
                        try {
                            val request = JSONObject(line)
                            id = request.optLong("id", -1)
                            val action = request.optString("action")
                            val result = when (action) {
                                "ping" -> JSONObject().put("running", running.get()).put("native", SensitivityNative.nativeStatus())
                                "configure" -> {
                                    val raw = request.optJSONObject("config") ?: throw IllegalArgumentException("Config kosong")
                                    require(raw.toString().toByteArray(Charsets.UTF_8).size <= 4096) { "Config terlalu besar" }
                                    val tmp = File("$CONFIG.tmp")
                                    tmp.parentFile?.mkdirs()
                                    tmp.writeText(raw.toString(), Charsets.UTF_8)
                                    if (!tmp.renameTo(File(CONFIG))) { tmp.delete(); throw IllegalStateException("Gagal mengganti config atomik") }
                                    JSONObject().put("saved", true)
                                }
                                "start" -> {
                                    if (!running.get()) {
                                        running.set(true)
                                        engineThread = Thread({
                                            try { SensitivityNative.nativeRun(CONFIG) }
                                            catch (t: Throwable) { System.err.println("SENS_ENGINE_ERROR:${t.message}") }
                                            finally { running.set(false) }
                                        }, "GameSuite-SensitivityEngine").apply { isDaemon = true; start() }
                                    }
                                    JSONObject().put("started", true)
                                }
                                "stop" -> { stopEngine(); JSONObject().put("stopped", true) }
                                "shutdown" -> {
                                    stopEngine()
                                    output.println(JSONObject().put("id", id).put("ok", true).put("value", JSONObject().put("stopped", true)))
                                    return
                                }
                                else -> throw IllegalArgumentException("Action tidak dikenal")
                            }
                            output.println(JSONObject().put("id", id).put("ok", true).put("value", result))
                        } catch (t: Throwable) {
                            output.println(JSONObject().put("id", -1).put("ok", false).put("error", t.message ?: t.javaClass.simpleName))
                        }
                    }
                    stopEngine()
                }
            }
        } catch (t: Throwable) {
            System.err.println("SENS_RPC_ERROR:${t.message ?: t.javaClass.simpleName}")
            stopEngine()
        }
    }
}
