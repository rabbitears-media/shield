package enterprises.legitimate.rabbitears.server

import java.io.File
import java.nio.file.Files

/** The server's port, its default; the app advertises and checks the server on it. */
const val PORT = 8477

/** The tools the server runs by name, each packed as lib<name>.so when the build has it. */
private val TOOLS = listOf("ffmpeg", "ffprobe")

/** The server's command line and the environment it adds to the app's. */
data class ServerLaunch(val command: List<String>, val environment: Map<String, String>)

/**
 * The server packed in [libDir], keeping its database and data in [filesDir]. Android runs an app's
 * executables only from [libDir] and under lib*.so names, while the server runs ffmpeg and ffprobe
 * by name from PATH, so PATH leads with links by those names. Go's default temporary folder on
 * Android, /data/local/tmp, is not the app's. TZ is the zone the server reports.
 *
 * The command's first line of output is the server's pid: a shell prints its own and execs the
 * server in its place, because Process.pid() needs API 37.2.
 */
fun serverLaunch(libDir: File, filesDir: File, cacheDir: File, zone: String): ServerLaunch {
    val bin = File(filesDir, "bin")
    linkTools(libDir, bin)
    return ServerLaunch(
        listOf(
            "/system/bin/sh",
            "-c",
            "echo \$\$; exec \"\$0\"",
            File(libDir, "librabbitears.so").path,
        ),
        mapOf(
            "RABBIT_EARS_PORT" to PORT.toString(),
            "RABBIT_EARS_DB" to File(filesDir, "rabbit-ears.db").path,
            "HOME" to filesDir.path,
            "TMPDIR" to cacheDir.path,
            "TZ" to zone,
            "PATH" to "${bin.path}:/system/bin",
        ),
    )
}

/**
 * Links each tool packed in [libDir] into [bin] under its own name, and removes the others. The
 * library folder moves with every update of the app, so links are made again at each start.
 */
fun linkTools(libDir: File, bin: File) {
    bin.mkdirs()
    for (tool in TOOLS) {
        val link = File(bin, tool).toPath()
        Files.deleteIfExists(link)
        val target = File(libDir, "lib$tool.so")
        if (target.exists()) Files.createSymbolicLink(link, target.toPath())
    }
}
