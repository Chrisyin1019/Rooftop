// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MoveTest {
    @Test fun requiresTheRightAppInTheOtherProfile() {
        assertTrue(isPeer(1010570,10570,true))
        assertTrue(isPeer(10570,1010570,true))
        assertFalse(isPeer(1010571,10570,true))
        assertFalse(isPeer(10570,10570,true))
        assertFalse(isPeer(1010570,10570,false))
        assertFalse(isPeer(-1,10570,true))
    }

    private fun sample(test: suspend (List<File>,List<Original>,List<ByteArray>) -> Unit) = runBlocking {
        val dir=Files.createTempDirectory("duobox-move").toFile()
        val files=listOf("a.txt","b.txt","empty.bin").map { File(dir,it) }
        try {
            files.forEachIndexed { i,f -> f.writeText(if(i==2) "" else "test $i") }
            test(files,files.map { localOriginal(dir,it) }, files.map { fingerprint(it.inputStream()) })
        } finally { dir.deleteRecursively() }
    }

    @Test fun completeOnlyWhenAllInputsMatch() = sample { files, originals, proof ->
        assertEquals(3,finishMove(originals,proof,{_,_->},{true}).deleted)
        assertTrue(files.none { it.exists() })
    }

    @Test fun incompleteOrOutOfOrderProofKeepsAll() = sample { files, originals, proof ->
        assertEquals(0,finishMove(originals,proof.dropLast(1),{_,_->},{true}).deleted)
        assertEquals(0,finishMove(originals,proof.reversed(),{_,_->},{true}).deleted)
        assertTrue(files.all { it.exists() })
    }

    @Test fun rejectsRewrittenBytesEvenWithSameSizeAndTimestamp() = sample { files, originals, proof ->
        files[1].writeText("test x")
        assertTrue(files[1].setLastModified(originals[1].stamp.modified))
        assertEquals(originals[1].stamp,originals[1].inspect())
        assertEquals(0,finishMove(originals,proof,{_,_->},{true}).deleted)
        assertTrue(files.all { it.exists() })
    }

    @Test fun revokedDuringCheckKeepsAll() = sample { files, originals, proof ->
        var granted=true
        assertEquals(0,finishMove(originals,proof,{_,_->granted=false},{granted}).deleted)
        assertTrue(files.all { it.exists() })
    }

    @Test fun cancellationKeepsAll() = sample { files, originals, proof ->
        coroutineScope {
            val task=launch { finishMove(originals,proof,{_,_-> cancel() },{true}) }
            task.join()
            assertTrue(task.isCancelled)
        }
        assertTrue(files.all { it.exists() })
    }

    @Test fun stopsOnFirstDeniedDelete() = sample { files, originals, proof ->
        val copy=originals.toMutableList()
        copy[1]=originals[1].copy(erase={throw SecurityException()})
        val status=finishMove(copy,proof,{_,_->},{true})
        assertEquals(1,status.deleted)
        assertTrue(status.message.contains("2 個未刪除"))
        assertFalse(files.first().exists())
        assertTrue(files.drop(1).all { it.exists() })
    }

    @Test fun noPathsOutsideTheInbox() = sample { files, _, _ ->
        val root=File(files.first().parentFile,"child").apply { mkdir() }
        val link=File(root,"link")
        Files.createSymbolicLink(link.toPath(),files[0].toPath())
        assertTrue(runCatching { localOriginal(root,files[0]) }.isFailure)
        assertTrue(runCatching { localOriginal(root,link) }.isFailure)
        assertTrue(files[0].exists())
    }
}
