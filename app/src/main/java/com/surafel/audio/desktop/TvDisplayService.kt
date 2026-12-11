package com.surafel.audio.desktop

import android.os.IBinder
import androidx.annotation.Keep
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/** Bound by an explicitly authorized Shizuku client. This service only changes display zero's size. */
@Keep
class TvDisplayService : ITvDisplay.Stub() {
    private var previous: String? = null
    private var applied: String? = null
    private var owner: IBinder? = null
    private val death = IBinder.DeathRecipient { synchronized(this) { release(); exitProcess(0) } }

    private fun wmSize(value: String? = null): String {
        val args = mutableListOf("/system/bin/wm", "size")
        if (value != null) args.add(value)
        val process = ProcessBuilder(args).redirectErrorStream(true).start()
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS)) throw IOException("Display service timed out")
            val output = process.inputStream.bufferedReader().use { it.readText() }
            if (process.exitValue() != 0 || output.contains("Exception") || output.contains("Error:"))
                throw IOException("Android rejected the display change")
            return output
        } finally { process.destroy() }
    }

    private fun sizes(): Pair<DisplayPixels, String> {
        val output = wmSize()
        val physical = Regex("""(?m)^Physical size:\s*(\d+x\d+)""").find(output)?.groupValues?.get(1)?.let(DisplayPixels::parse)
            ?: throw IOException("Android did not report a display size")
        val override = Regex("""(?m)^Override size:\s*(\d+x\d+)""").find(output)?.groupValues?.get(1) ?: "reset"
        return physical to override
    }

    @Synchronized override fun readSizes(): String = runCatching {
        val (physical, override) = sizes()
        "$physical|$override"
    }.getOrDefault("")

    @Synchronized override fun applyProfile(expected: String, owner: IBinder): Boolean = runCatching {
        val (physical, override) = sizes()
        if (override != expected || this.owner != null) return false
        val target = (DisplayPixels.parse(override) ?: physical).forTv()
        if (target == (DisplayPixels.parse(override) ?: physical)) return true
        this.owner = owner
        previous = override
        applied = target.toString()
        owner.linkToDeath(death, 0)
        wmSize(applied)
        sizes().second == applied
    }.getOrDefault(false)

    @Synchronized override fun restoreProfile(expected: String, previous: String): Boolean = runCatching {
        if (DisplayPixels.parse(expected) == null || (previous != "reset" && DisplayPixels.parse(previous) == null)) return false
        val current = sizes().second
        if (current == expected) {
            wmSize(previous)
            if (sizes().second != previous) return false
        }
        // A later user choice has priority over this session.
        clearOwner()
        true
    }.getOrDefault(false)

    private fun clearOwner() {
        runCatching { owner?.unlinkToDeath(death, 0) }
        owner = null
        previous = null
        applied = null
    }

    private fun release() {
        val restore = previous
        val expected = applied
        if (restore != null && expected != null) restoreProfile(expected, restore)
    }

    @Synchronized override fun destroy() { release(); exitProcess(0) }
}
