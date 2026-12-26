// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HubTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun moveAndReclaimPreserveOtherFiles() {
        val dest=tmp.newFolder()
        val disk=HubDisk(tmp.newFolder())
        val file=File(dest,"檔案.txt").apply { writeText("one") }
        disk.put(file)
        assertFalse(file.exists())
        val obj=disk.list().single()
        assertEquals("one",disk.find(obj.id).readText())
        file.writeText("other")
        assertTrue(disk.take(obj.id,dest))
        assertEquals("other",file.readText())
        assertEquals(setOf("one","other"),dest.listFiles()!!.map { it.readText() }.toSet())
        assertTrue(disk.list().isEmpty())
    }

    @Test fun staleIdCannotDeleteNewFile() {
        val disk=HubDisk(tmp.newFolder())
        val file=tmp.newFile()
        disk.put(file)
        val id=disk.list().single().id
        assertTrue(disk.take(id))
        file.writeText("new")
        disk.put(file)
        assertFalse(disk.take(id))
        assertEquals("new",disk.find(disk.list().single().id).readText())
        assertThrows(IllegalArgumentException::class.java) { disk.take("../private") }
    }

    @Test fun metadataKeepsOriginSeparate() {
        val item=SharedItem("abc","黑:白.jpg",42,123,false)
        val decoded=SharedItem.decode(item.encode())
        assertEquals(item.copy(remote=true),decoded)
        assertNotEquals(item.key,decoded.key)
    }

    @Test fun changedSourceIsKept() {
        val f=tmp.newFile().apply { writeText("hello") }
        val export=privateExport(tmp.root,f)
        f.appendText("!")
        assertFalse(export.consume())
        assertTrue(f.exists())
        assertTrue(privateExport(tmp.root,f).consume())
        assertFalse(f.exists())
    }

    @Test fun compareSizeAndContents()=runBlocking {
        val f=tmp.newFile().apply { writeText("cat") }
        val export=privateExport(tmp.root,f)
        val expected=fingerprint(export.read())
        assertFalse(checkDownload(export,expected,"dog".byteInputStream()))
        assertFalse(checkDownload(export.copy(size=4),expected,"cat".byteInputStream()))
        assertTrue(checkDownload(export,expected,"cat".byteInputStream()))
    }

    @Test fun collisionNames() {
        assertTrue(sameFamily("a+b.txt","a+b (12).txt"))
        assertTrue(sameFamily("檔案","檔案 (1)"))
        assertFalse(sameFamily("a.txt","a.txt.bak"))
        assertFalse(sameFamily("a.txt","a (1).png"))
    }
}
