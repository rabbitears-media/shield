package enterprises.legitimate.rabbitears.server

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ServerLaunchTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun runsThePackedServerWithItsFoldersPortAndZone() {
        val lib = tmp.newFolder("lib")
        val files = tmp.newFolder("files")
        val cache = tmp.newFolder("cache")

        val launch = serverLaunch(lib, files, cache, "America/New_York")

        assertEquals(
            listOf(
                "/system/bin/sh",
                "-c",
                "echo \$\$; exec \"\$0\"",
                File(lib, "librabbitears.so").path,
            ),
            launch.command,
        )
        assertEquals(
            mapOf(
                "RABBIT_EARS_PORT" to "8477",
                "RABBIT_EARS_DB" to File(files, "rabbit-ears.db").path,
                "HOME" to files.path,
                "TMPDIR" to cache.path,
                "TZ" to "America/New_York",
                "PATH" to "${File(files, "bin").path}:/system/bin",
            ),
            launch.environment,
        )
    }

    @Test
    fun linksEachPackedToolByItsName() {
        val lib = tmp.newFolder("lib")
        File(lib, "libffmpeg.so").writeText("ffmpeg")
        File(lib, "libffprobe.so").writeText("ffprobe")
        val bin = File(tmp.root, "bin")

        linkTools(lib, bin)

        assertEquals("ffmpeg", File(bin, "ffmpeg").readText())
        assertEquals("ffprobe", File(bin, "ffprobe").readText())
        assertEquals(
            File(lib, "libffmpeg.so").toPath(),
            Files.readSymbolicLink(File(bin, "ffmpeg").toPath()),
        )
    }

    @Test
    fun relinksToolsIntoTheLibraryFolderOfThisInstall() {
        val old = tmp.newFolder("old")
        File(old, "libffmpeg.so").writeText("old")
        val bin = File(tmp.root, "bin")
        linkTools(old, bin)
        old.deleteRecursively()
        val new = tmp.newFolder("new")
        File(new, "libffmpeg.so").writeText("new")

        linkTools(new, bin)

        assertEquals("new", File(bin, "ffmpeg").readText())
    }

    @Test
    fun linksNoToolTheBuildLacks() {
        val lib = tmp.newFolder("lib")
        File(lib, "libffmpeg.so").writeText("ffmpeg")
        val bin = File(tmp.root, "bin")
        linkTools(lib, bin)
        File(lib, "libffmpeg.so").delete()

        linkTools(lib, bin)

        assertFalse(
            Files.exists(File(bin, "ffmpeg").toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS),
        )
        assertFalse(
            Files.exists(File(bin, "ffprobe").toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS),
        )
    }
}
