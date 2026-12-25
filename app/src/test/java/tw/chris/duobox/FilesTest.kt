// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FilesTest {
    @Test fun names() {
        for (name in listOf(".","..","","a/b","a:b","fake\u202etxt","a\\b","x\n")) {
            assertFalse(runCatching{checkedName(name)}.isSuccess && name == name.trim())
        }
        assertEquals("實拍🎞.mp4",safeName("實拍🎞.mp4"))
        val huge = safeName("🎞".repeat(300) + ".mp4")
        assertTrue(huge.endsWith(".mp4") && huge.toByteArray().size <= 220 && !huge.contains("�"))
        assertFalse(safeName("../etc/passwd").contains('/'))
    }
    @Test fun copiesDoNotOverwrite() {
        val temp = Files.createTempDirectory("duobox").toFile()
        try {
            File(temp,"a.b.zip").writeText("keep")
            File(temp,"a.b (1).zip").writeText("keep")
            assertEquals("a.b (2).zip", unique(temp,"a.b.zip").name)
            File(temp,"v.1").mkdir()
            assertEquals("v.1 (1)",unique(temp,"v.1",true).name)
        } finally { temp.deleteRecursively() }
    }
    @Test fun profileNeedsConsentAndPeer() {
        val p=Spaces(false,null,true,true)
        assertFalse(p.ready)
        assertEquals("工作空間",p.there)
        assertEquals("個人空間",p.copy(work=true).there)
    }
}
