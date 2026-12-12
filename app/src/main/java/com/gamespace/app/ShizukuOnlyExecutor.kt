package com.gamespace.app

/** Performance tuner execution path. Deliberately never falls back to root/libsu. */
object ShizukuOnlyExecutor {
    data class Result(val ok: Boolean, val output: String, val reason: String? = null)

    fun execute(command: String): Result {
        if (!ShizukuManager.hasBinder()) return Result(false, "", "Shizuku tidak berjalan.")
        if (!ShizukuManager.hasPermission()) return Result(false, "", "Izin Shizuku untuk Game Suite belum diberikan.")
        if (!ShizukuManager.areRuntimeProcessesReady()) {
            return Result(false, "", ShizukuManager.runtimePrewarmErrorDetail()
                ?: "Shizuku belum READY. Tunggu proses Macro dan Sensitivity selesai disiapkan dari Home > Core & Support.")
        }
        val uid = ShizukuManager.exec("id -u")?.trim()
        if (uid != "2000") {
            return Result(false, uid.orEmpty(), if (uid == "0") "Sesi Shizuku berjalan sebagai root. Tuner ini hanya menerima UID shell (2000), bukan root." else "Tidak dapat memastikan UID shell Shizuku (hasil: ${uid ?: "tidak tersedia"}).")
        }
        val output = ShizukuManager.exec(command)
            ?: return Result(false, "", ShizukuManager.lastError() ?: "Perintah Shizuku gagal dijalankan.")
        val failed = output.startsWith("ERROR:") || output.contains("Exception", true) || output.contains("not allowed", true)
        return Result(!failed, output.trim(), if (failed) output.trim().take(350) else null)
    }
}
