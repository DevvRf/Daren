package com.gamespace.app

import android.content.Context
import android.util.Log
import java.util.Locale

/**
 * Thermal-style false-colour grading for the live game display.
 *
 * This is deliberately NOT described as a real thermal camera or enemy detector:
 * Android's accessibility display matrix is a global linear colour transform.
 * It maps screen luminance into a blue -> violet -> orange -> yellow palette.
 * It cannot identify players, infer heat, or reveal anything hidden behind geometry.
 *
 * Safety gates (all must pass before enabling):
 * 1) Shizuku binder + Game Suite permission are ready (no root fallback).
 * 2) A current Game Suite profile and valid game package are present.
 * 3) Shizuku `dumpsys activity` confirms that exact game is foreground.
 * 4) The pre-existing display matrix is readable and valid; it is backed up.
 * 5) The new matrix is written and read back successfully; failure rolls back.
 *
 * Disable uses compare-before-restore so it never overwrites a matrix changed by
 * another feature/user after Thermal Filter was enabled.
 */
object ThermalFilterManager {
    private const val TAG = "GameSuiteThermalFilter"
    private const val SETTING_KEY = "accessibility_display_color_matrix"
    private const val PREFS = "gamesuite_thermal_filter"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_ORIGINAL = "original_matrix"
    private const val KEY_PROFILE = "profile_id"
    private const val UNSET = "__GS_UNSET__"

    // Column-major matrix, matching the convention used by ColorFilterManager.
    // Output luminance bands: dark blue -> violet -> orange -> yellow.
    private val thermalMatrix = floatArrayOf(
        0.3189f, 0.2976f, -0.3189f, 0f,
        1.0728f, 1.0013f, -1.0728f, 0f,
        0.1083f, 0.1011f, -0.1083f, 0f,
        0f, -0.30f, 0.75f, 1f
    ).joinToString(",") { String.format(Locale.US, "%.4f", it) }

    data class Result(val success: Boolean, val enabled: Boolean, val message: String)

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    /** Enable only for the exact game profile currently in front. Call from a worker thread. */
    fun enable(context: Context): Result {
        val app = context.applicationContext
        if (!ShizukuManager.hasPermission()) {
            return Result(false, isEnabled(app), "Thermal Filter ditolak: Shizuku belum aktif atau izin Game Suite belum diberikan.")
        }

        val profileId = GameSessionManager.currentProfileId
            ?: return Result(false, false, "Thermal Filter hanya bisa dipakai saat sesi game Game Suite aktif.")
        val profile = GameProfileStore(app).loadAll().firstOrNull { it.id == profileId }
            ?: return Result(false, false, "Profil game aktif tidak ditemukan. Filter tidak diterapkan.")
        val gamePackage = profile.packageName?.takeIf {
            it.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))
        } ?: return Result(false, false, "Paket game tidak valid atau belum dipilih. Filter ditolak.")
        if (gamePackage == app.packageName) {
            return Result(false, false, "Game Suite bukan target game. Filter ditolak.")
        }

        val foregroundDump = ShizukuManager.exec("dumpsys activity activities")
            ?: return Result(false, false, "Gagal memeriksa aplikasi aktif melalui Shizuku.")
        if (foregroundDump.startsWith("ERROR:", ignoreCase = true)) {
            return Result(false, false, "Pemeriksaan foreground gagal: ${foregroundDump.take(180)}")
        }
        val resumedLines = foregroundDump.lineSequence()
            .filter { it.contains("mResumedActivity") }
            .toList()
        // Multiple/no resumed-activity records are ambiguous (multi-window/OEM dump).
        // Fail closed instead of guessing which app owns the foreground.
        if (resumedLines.size != 1) {
            return Result(false, false, "Pemeriksaan aplikasi aktif ambigu. Tutup mode multi-window lalu coba lagi.")
        }
        val foreground = extractForegroundPackage(resumedLines.single())
        if (foreground != gamePackage) {
            return Result(false, false, "Filter ditolak: aplikasi aktif tidak cocok dengan profil game (${foreground ?: "tidak terbaca"}).")
        }

        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ENABLED, false)) {
            val current = readMatrix()
                ?: return Result(false, true, "Filter tercatat aktif, tetapi status matrix tidak dapat diverifikasi. Matikan Shizuku lalu coba pulihkan.")
            return if (sameMatrix(current, thermalMatrix)) {
                Result(true, true, "THERMAL FILTER sudah aktif dan matrix terverifikasi.")
            } else {
                Result(false, true, "Konflik terdeteksi: matrix layar berubah di luar Thermal Filter. Tidak ada penimpaan otomatis.")
            }
        }

        val original = readMatrix()
            ?: return Result(false, false, "Matrix layar tidak bisa dibaca. Filter tidak diterapkan demi keamanan.")
        if (original != "null" && !isValidMatrix(original)) {
            return Result(false, false, "Format matrix layar tidak dikenal. Filter ditolak agar pengaturan lain tidak rusak.")
        }

        val saved = prefs.edit()
            .putString(KEY_ORIGINAL, if (original == "null") UNSET else original)
            .putString(KEY_PROFILE, profileId)
            .putBoolean(KEY_ENABLED, true)
            .commit()
        if (!saved) return Result(false, false, "Backup matrix gagal disimpan. Filter tidak diterapkan.")

        val write = writeMatrix(thermalMatrix)
        val verified = write && readMatrix()?.let { sameMatrix(it, thermalMatrix) } == true
        if (!verified) {
            val rollback = restoreRaw(original)
            // Never discard the recovery backup unless restoration is positively verified.
            if (rollback) {
                prefs.edit().clear().commit()
            } else {
                Log.e(TAG, "Enable verification failed and rollback is unverified; recovery backup retained")
            }
            Log.w(TAG, "Enable verification failed; rollback=$rollback")
            return Result(false, !rollback, if (rollback) {
                "Verifikasi Thermal Filter gagal. Pengaturan layar lama berhasil dipulihkan."
            } else {
                "Verifikasi gagal dan pemulihan belum terkonfirmasi. Backup tetap disimpan; aktifkan Shizuku lalu tekan DISABLE untuk mencoba pemulihan."
            })
        }

        Log.i(TAG, "Thermal false-colour matrix enabled for profile=$profileId package=$gamePackage")
        return Result(true, true, "THERMAL FILTER AKTIF · matrix Shizuku berhasil diverifikasi untuk game ini.")
    }

    /** Restore the exact pre-filter matrix, but only if our matrix is still installed. */
    fun disable(context: Context): Result {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false)) {
            return Result(true, false, "Thermal Filter sudah OFF.")
        }
        if (!ShizukuManager.hasPermission()) {
            return Result(false, true, "Tidak bisa memulihkan matrix: Shizuku harus aktif dan memiliki izin Game Suite.")
        }

        val current = readMatrix()
            ?: return Result(false, true, "Matrix layar tidak bisa dibaca. Status pemulihan dipertahankan untuk dicoba lagi.")
        if (!sameMatrix(current, thermalMatrix)) {
            // Another feature/user owns the current matrix now. Do not overwrite it.
            prefs.edit().clear().commit()
            Log.w(TAG, "Thermal matrix ownership changed externally; preserving current display matrix")
            return Result(true, false, "Matrix layar sudah diubah pihak lain. Perubahan terbaru dipertahankan; Thermal Filter OFF.")
        }

        val original = prefs.getString(KEY_ORIGINAL, null)
            ?: return Result(false, true, "Backup matrix tidak ditemukan. Filter tetap ditandai aktif agar tidak menimpa layar sembarangan.")
        val restored = restoreRaw(if (original == UNSET) "null" else original)
        if (!restored) {
            return Result(false, true, "Pemulihan matrix gagal diverifikasi. Backup tetap disimpan untuk percobaan berikutnya.")
        }

        prefs.edit().clear().commit()
        Log.i(TAG, "Thermal display matrix restored")
        return Result(true, false, "THERMAL FILTER OFF · warna layar sebelumnya berhasil dipulihkan.")
    }

    /** Reapply is intentionally strict and only used by recovery when the same game remains active. */
    fun reapplyForActiveGame(context: Context): Result {
        if (!isEnabled(context)) return Result(false, false, "Thermal Filter tidak aktif.")
        if (!ShizukuManager.hasPermission()) return Result(false, true, "Shizuku belum siap; Thermal Filter menunggu pemulihan.")
        val profileId = GameSessionManager.currentProfileId
        val savedProfile = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PROFILE, null)
        if (profileId == null || savedProfile != profileId) {
            return Result(false, true, "Profil game berubah. Filter tidak diterapkan ulang.")
        }
        val profile = GameProfileStore(context).loadAll().firstOrNull { it.id == profileId }
            ?: return Result(false, true, "Profil game tidak ditemukan.")
        val expected = profile.packageName ?: return Result(false, true, "Paket game tidak ditemukan.")
        val dump = ShizukuManager.exec("dumpsys activity activities") ?: return Result(false, true, "Foreground tidak dapat diverifikasi.")
        val resumedLines = dump.lineSequence().filter { it.contains("mResumedActivity") }.toList()
        if (resumedLines.size != 1 || extractForegroundPackage(resumedLines.single()) != expected) {
            return Result(false, true, "Aplikasi aktif berubah. Filter tidak diterapkan ulang.")
        }
        val current = readMatrix() ?: return Result(false, true, "Matrix layar tidak dapat dibaca.")
        if (sameMatrix(current, thermalMatrix)) return Result(true, true, "Thermal Filter masih aktif.")
        val written = writeMatrix(thermalMatrix) && readMatrix()?.let { sameMatrix(it, thermalMatrix) } == true
        return Result(written, written, if (written) "Thermal Filter berhasil dipulihkan." else "Pemulihan Thermal Filter gagal diverifikasi.")
    }

    private fun readMatrix(): String? {
        val output = ShizukuManager.exec("settings get secure $SETTING_KEY") ?: return null
        if (output.startsWith("ERROR:", ignoreCase = true)) return null
        return output.trim().ifBlank { "null" }
    }

    private fun writeMatrix(value: String): Boolean {
        if (!isValidMatrix(value)) return false
        val output = ShizukuManager.exec("settings put secure $SETTING_KEY '$value'") ?: return false
        return !output.startsWith("ERROR:", ignoreCase = true)
    }

    private fun restoreRaw(value: String): Boolean {
        val commandOk = if (value == "null") {
            val output = ShizukuManager.exec("settings delete secure $SETTING_KEY") ?: return false
            !output.startsWith("ERROR:", ignoreCase = true)
        } else {
            if (!isValidMatrix(value)) return false
            val output = ShizukuManager.exec("settings put secure $SETTING_KEY '$value'") ?: return false
            !output.startsWith("ERROR:", ignoreCase = true)
        }
        if (!commandOk) return false
        val after = readMatrix() ?: return false
        return if (value == "null") after == "null" else sameMatrix(after, value)
    }

    private fun isValidMatrix(value: String): Boolean {
        val parts = value.split(',')
        if (parts.size != 16) return false
        return parts.all { raw ->
            val n = raw.trim().toFloatOrNull()
            n != null && n.isFinite() && n in -4f..4f
        }
    }

    private fun sameMatrix(a: String, b: String): Boolean {
        if (a == "null" || b == "null") return a == b
        val aa = a.split(',').mapNotNull { it.trim().toFloatOrNull() }
        val bb = b.split(',').mapNotNull { it.trim().toFloatOrNull() }
        return aa.size == 16 && bb.size == 16 && aa.indices.all { kotlin.math.abs(aa[it] - bb[it]) < 0.002f }
    }
}
