package com.digipandai.dsumultiloader

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import org.json.JSONArray
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.UUID
import java.util.zip.ZipFile

enum class OsType(val label: String) {
    ANDROID("Android GSI"),
    LINUX("Linux ARM64"),
    WINDOWS("Windows ARM64"),
    CUSTOM("Custom OS")
}

enum class PrivilegeMode(val label: String) {
    ROOT("Root Aktif"),
    LOCAL_ADB("Wireless ADB Aktif"),
    SHIZUKU("Shizuku Aktif"),
    ADB_ONLY("Belum Terhubung")
}

data class OsSlot(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val osType: OsType,
    val filePath: String,
    val systemSizeBytes: Long,
    val partitionCount: Int = 2,
    val userdataGb: Int = 16,
    val stickyMode: Boolean = false
)

data class CommandResult(
    val success: Boolean,
    val output: String
)

object DsuEngine {
    private const val PREFS_NAME = "dsu_multi_loader_vault"
    private const val KEY_SLOTS = "os_slots_json"
    private const val KEY_INSTALLED_SLOT_ID = "installed_slot_id"
    const val SHIZUKU_REQ_CODE = 1001

    fun getFreeStorageGb(): Double {
        val stat = StatFs(Environment.getDataDirectory().path)
        return stat.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "Auto"
        val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) String.format("%.2f GB", gb)
        else String.format("%.0f MB", bytes.toDouble() / (1024.0 * 1024.0))
    }

    fun inspectSystemImageSize(filePath: String): Long {
        val file = File(filePath)
        if (!file.exists()) return 0L
        if (filePath.endsWith(".img", ignoreCase = true)) {
            return file.length()
        }
        if (filePath.endsWith(".zip", ignoreCase = true)) {
            return try {
                ZipFile(file).use { zf ->
                    val entry = zf.getEntry("system.img")
                        ?: zf.entries().asSequence().firstOrNull { it.name.endsWith(".img", ignoreCase = true) }
                    if (entry != null && entry.size > 0L) entry.size else file.length()
                }
            } catch (_: Exception) {
                file.length()
            }
        }
        return file.length()
    }

    fun resolvePathFromUri(context: Context, uri: Uri): String {
        val path = uri.path ?: return uri.toString()
        if (path.contains("primary:")) {
            val rel = path.substringAfter("primary:")
            return "/storage/emulated/0/$rel"
        }
        if (path.startsWith("/storage/")) return path
        return path
    }

    fun scanDownloadFolder(): List<File> {
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dl.exists() || !dl.isDirectory) return emptyList()
        return dl.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".zip", true) || it.name.endsWith(".img", true)) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun buildInstallShellCommand(slot: OsSlot): String {
        val fileUri = if (slot.filePath.startsWith("file://")) slot.filePath else "file://${slot.filePath}"
        val safeUri = fileUri.replace("'", "'\\''")
        val userdataBytes = slot.userdataGb.toLong() * 1024L * 1024L * 1024L
        val sysBytes = if (slot.systemSizeBytes > 0L) slot.systemSizeBytes else inspectSystemImageSize(slot.filePath)
        val sb = StringBuilder()
        sb.append("am start-activity -n com.android.dynsystem/com.android.dynsystem.VerificationActivity ")
        sb.append("-a android.os.image.action.START_INSTALL ")
        sb.append("-d '$safeUri' ")
        if (sysBytes > 0L) {
            sb.append("--el KEY_SYSTEM_SIZE $sysBytes ")
        }
        if (slot.partitionCount >= 2) {
            sb.append("--el KEY_USERDATA_SIZE $userdataBytes ")
        }
        sb.append("--ez KEY_ENABLE_WHEN_COMPLETED false")
        return sb.toString()
    }

    fun hasRootAccess(): Boolean {
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val out = BufferedReader(InputStreamReader(p.inputStream)).readText()
            p.waitFor() == 0 && out.contains("uid=0")
        } catch (_: Exception) {
            false
        }
    }

    fun isShizukuAlive(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    fun isShizukuGranted(): Boolean {
        return try {
            if (!Shizuku.pingBinder() || Shizuku.isPreV11()) false
            else Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun isLocalAdbConnected(context: Context): Boolean {
        return try {
            LocalAdbManager.getInstance(context).isConnected
        } catch (_: Throwable) {
            false
        }
    }

    fun detectPrivilegeMode(context: Context): PrivilegeMode {
        if (hasRootAccess()) return PrivilegeMode.ROOT
        if (isLocalAdbConnected(context)) return PrivilegeMode.LOCAL_ADB
        if (isShizukuGranted()) return PrivilegeMode.SHIZUKU
        return PrivilegeMode.ADB_ONLY
    }

    fun runViaShizuku(command: String): CommandResult {
        return try {
            val newProcessMethod = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            newProcessMethod.isAccessible = true
            val proc = newProcessMethod.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
            val stdout = BufferedReader(InputStreamReader(proc.inputStream)).readText()
            val stderr = BufferedReader(InputStreamReader(proc.errorStream)).readText()
            val code = proc.waitFor()
            val combined = (stdout + "\n" + stderr).trim()
            CommandResult(code == 0, combined.ifEmpty { if (code == 0) "OK" else "Exit code $code" })
        } catch (e: Throwable) {
            CommandResult(false, "Shizuku error: ${e.cause?.message ?: e.message}")
        }
    }

    fun runPrivileged(context: Context, command: String, mode: PrivilegeMode): CommandResult {
        return when (mode) {
            PrivilegeMode.LOCAL_ADB -> LocalAdbManager.getInstance(context).execShell(context, command)
            PrivilegeMode.SHIZUKU -> runViaShizuku(command)
            PrivilegeMode.ROOT -> try {
                val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
                val stdout = BufferedReader(InputStreamReader(proc.inputStream)).readText()
                val stderr = BufferedReader(InputStreamReader(proc.errorStream)).readText()
                val code = proc.waitFor()
                val combined = (stdout + "\n" + stderr).trim()
                CommandResult(code == 0, combined.ifEmpty { if (code == 0) "OK" else "Exit code $code" })
            } catch (e: Exception) {
                CommandResult(false, e.message ?: "Root exec failed")
            }
            PrivilegeMode.ADB_ONLY -> CommandResult(false, "Hubungkan Wireless ADB / Shizuku dulu")
        }
    }

    fun getGsiStatus(context: Context, mode: PrivilegeMode): String {
        if (mode == PrivilegeMode.ADB_ONLY) return "Belum terhubung — aktifkan Wireless ADB"
        val res = runPrivileged(context, "gsi_tool status", mode)
        return if (res.success) res.output.replace("\n", " • ") else "Error: ${res.output}"
    }

    fun loadSlots(context: Context): List<OsSlot> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SLOTS, null)
        if (raw.isNullOrBlank()) {
            return emptyList()
        }
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                OsSlot(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name", "Custom OS"),
                    osType = OsType.entries.firstOrNull { it.name == o.optString("osType") } ?: OsType.CUSTOM,
                    filePath = o.optString("filePath", ""),
                    systemSizeBytes = o.optLong("systemSizeBytes", 0L),
                    partitionCount = o.optInt("partitionCount", 2),
                    userdataGb = o.optInt("userdataGb", 16),
                    stickyMode = o.optBoolean("stickyMode", false)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getInstalledSlotId(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_INSTALLED_SLOT_ID, null)
    }

    fun setInstalledSlotId(context: Context, slotId: String?) {
        val ed = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        if (slotId == null) ed.remove(KEY_INSTALLED_SLOT_ID) else ed.putString(KEY_INSTALLED_SLOT_ID, slotId)
        ed.apply()
    }

    fun saveSlots(context: Context, slots: List<OsSlot>) {
        val arr = JSONArray()
        slots.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("osType", s.osType.name)
                    put("filePath", s.filePath)
                    put("systemSizeBytes", s.systemSizeBytes)
                    put("partitionCount", s.partitionCount)
                    put("userdataGb", s.userdataGb)
                    put("stickyMode", s.stickyMode)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SLOTS, arr.toString())
            .apply()
    }
}
