package com.throwingwood.desktop

import com.throwingwood.app.desktopNotices
import com.throwingwood.app.licensesFolder
import com.throwingwood.app.noticeParagraphs
import com.throwingwood.app.noticeTitle
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/**
 * Settings' Open-source licenses page finds the depot's licenses/ from the folder holding
 * the jars, in each OS's image (docs/STEAM.md's layout). The packaged image's --self-check
 * finds it for real on all three.
 */
class NoticesTest {
    private fun depot(jars:String):Pair<File,File> {
        val root=createTempDirectory("depot").toFile()
        File(root,"licenses").mkdirs()
        File(root,"licenses/third-party-notices.txt").writeText("== Libraries ===\n\nA library\n\n== Bundled sources and fonts ===\n\nLua")
        File(root,"licenses/SDL3.txt").writeText("zlib")
        return root to File(root,jars).apply { mkdirs() }
    }

    @Test fun eachImageFindsItsLicenses() {
        for(jars in listOf("Throwing Wood.app/Contents/app","app","lib/app")) {
            val (root,from)=depot(jars)
            assertEquals(File(root,"licenses").canonicalFile,licensesFolder(from)?.canonicalFile,jars)
            root.deleteRecursively()
        }
        val bare=createTempDirectory("bare").toFile()
        assertNull(licensesFolder(File(bare,"app").apply { mkdirs() }),"a development run has none")
        bare.deleteRecursively()
    }

    @Test fun thePageListsTheNoticesThenSdl() {
        val (root,from)=depot("app")
        val text=assertNotNull(desktopNotices(licensesFolder(from)))
        val paragraphs=noticeParagraphs(text)
        assertEquals(listOf("Libraries","Bundled sources and fonts","SDL3"),paragraphs.mapNotNull(::noticeTitle))
        assertEquals("zlib",paragraphs.last())
        root.deleteRecursively()
        assertNull(desktopNotices(null))
    }
}
