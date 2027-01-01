// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.CancellationException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    private val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val valid = """{
        "tag_name":"v1.10.0", "draft":false, "prerelease":false,
        "html_url":"https://github.com/Chrisyin1019/Rooftop/releases/tag/v1.10.0",
        "body":"[Download](https://example.org)\n## **新增**\n傳檔\nAPK SHA-256: ...",
        "assets":[{"name":"other.txt"},{"name":"TianTai-1.10.0.apk","state":"uploaded",
        "size":3,"digest":"sha256:$digest",
        "browser_download_url":"https://github.com/Chrisyin1019/Rooftop/releases/download/v1.10.0/TianTai-1.10.0.apk"}]
    }"""

    @Test fun compareNumericStableVersionsAndShowPlainNotes() {
        val release = parseRelease(valid)
        assertTrue(release.newerThan("1.9.9"))
        assertFalse(release.newerThan("1.10.0"))
        assertFalse(release.newerThan("2.0.0"))
        assertEquals("新增\n傳檔", release.notes)
        assertEquals(digest, release.sha256)
        listOf("1.0", "01.0.1", "v1.0.0", "1.0.0-beta", "1000000.0.0", "../1.0.0").forEach {
            assertThrows(UpdateError::class.java) { versionNumber(it) }
        }
    }

    @Test fun onlyAcceptTheOfficialReleaseAndOneMatchingAsset() {
        fun reject(change: (JSONObject) -> Unit) {
            val response = JSONObject(valid).apply(change).toString()
            assertThrows(UpdateError::class.java) { parseRelease(response) }
        }
        reject { it.put("prerelease",true) }
        reject { it.put("draft",true) }
        reject { it.put("tag_name","1.10.0") }
        reject { it.put("html_url","https://github.com/other/project/releases/tag/v1.10.0") }
        reject { it.getJSONArray("assets").apply { put(getJSONObject(1)) } }
        reject { it.getJSONArray("assets").getJSONObject(1).remove("digest") }
        for ((key,value) in listOf("state" to "new","name" to "TianTai-1.10.1.apk",
            "size" to MAX_APK_BYTES+1,"size" to 0,"digest" to "sha256:123",
            "browser_download_url" to "https://example.org/TianTai-1.10.0.apk")) {
            reject { it.getJSONArray("assets").getJSONObject(1).put(key,value) }
        }
    }

    @Test fun onlyHttpsGitHubAssetHostsCanReceiveRedirects() {
        val host = "release-assets.githubusercontent.com"
        assertTrue(allowedAssetRedirect(URI("https://$host/example.apk?x=1")))
        listOf("http://$host/", "https://$host:8000/", "https://user@$host/",
            "https://$host.example.org/", "https://$host@example.org/", "/other").forEach {
            assertFalse(allowedAssetRedirect(URI(it)))
        }
    }

    @Test fun requireExactSizeAndDigestAndAllowCancellation() {
        val release = parseRelease(valid)
        val output = ByteArrayOutputStream()
        var bytes = 0L
        copyVerifiedApk(release, "abc".byteInputStream(), output) { bytes = it }
        assertEquals(3L, bytes)
        assertEquals("abc", output.toString("UTF-8"))
        listOf("ab", "abcd", "bad").forEach { body ->
            assertThrows(UpdateError::class.java) {
                copyVerifiedApk(release, body.byteInputStream(), ByteArrayOutputStream()) {}
            }
        }
        assertThrows(CancellationException::class.java) {
            copyVerifiedApk(release, "abc".byteInputStream(), output) { throw CancellationException() }
        }
    }

    @Test fun requireSameIdentityAndStrictUpgrade() {
        val installed = InstallIdentity("tw.chris.duobox", "1.9.0", 9, setOf("release"))
        val newer = installed.copy(version = "1.10.0", code = 10)
        verifyUpgrade(installed, newer, "1.10.0")
        for (bad in listOf(newer.copy(code = 9),newer.copy(code = 8),newer.copy(id = "other"),
            newer.copy(signers = emptySet()),newer.copy(signers = setOf("other")),
            newer.copy(version = "1.11.0"))) {
            assertThrows(UpdateError::class.java) { verifyUpgrade(installed, bad, "1.10.0") }
        }
        assertThrows(UpdateError::class.java) { verifyUpgrade(installed, newer.copy(version = "1.8.0"), "1.8.0") }
    }
}
