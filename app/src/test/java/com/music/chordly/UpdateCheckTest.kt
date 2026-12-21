package com.music.chordly

import com.music.chordly.data.AppUpdateChecker
import com.music.chordly.data.AppUpdateChecker.CheckResult
import org.junit.Assert.*
import org.junit.Test

class UpdateCheckTest {
    private val repo = "izalmakestuff/Chordly"
    private val hash = "b".repeat(64)
    private fun release(tag: String, name: String = "Chordly-$tag.apk") = """
        {"tag_name":"$tag","html_url":"https://github.com/$repo/releases/tag/$tag",
         "assets":[{"name":"$name","state":"uploaded","size":300,
         "digest":"sha256:$hash","browser_download_url":"https://github.com/$repo/releases/download/$tag/$name"}]}
    """.trimIndent()

    private fun check(body: String) =
        AppUpdateChecker.evaluate(repo, "1.12.4", "Chordly-", emptyList()) { 200 to body }

    @Test fun noStableReleaseIsDifferentFromAnInaccessibleRepository() {
        fun missing(listStatus: Int, list: String) =
            AppUpdateChecker.evaluate(repo, "1.12.4", "Chordly-", emptyList()) { url ->
                if (url.endsWith("/latest")) 404 to "{}" else listStatus to list
            }.status
        assertEquals(CheckResult.UNPUBLISHED, missing(200, "[]"))
        assertEquals(CheckResult.UNPUBLISHED, missing(200, """[{"prerelease":true}]"""))
        assertEquals(CheckResult.FAILED, missing(404, "{}"))
        assertEquals(CheckResult.FAILED, missing(403, "{}"))
    }

    @Test fun comparesStableVersionsNumerically() {
        for (tag in listOf("v1.12.3", "v1.12.4", "v1.9.11")) {
            assertEquals(CheckResult.CURRENT, check(release(tag)).status)
        }
        for (tag in listOf("v1.12.5", "v1.12.10", "v2.0.0")) {
            val result = check(release(tag))
            assertEquals(CheckResult.AVAILABLE, result.status)
            assertEquals(hash, result.update?.apkSha256)
            assertTrue(result.update!!.apkUrl!!.endsWith("/Chordly-$tag.apk"))
        }
    }

    @Test fun rejectsMismatchedAndIncompleteReleases() {
        val valid = release("v1.12.5")
        for (body in listOf(release("v1.12.5", "Chordly-v1.12.4.apk"), release("v1.12.5-beta"),
            valid.replace(hash, "bad"), valid.replace("github.com", "example.org"),
            valid.replace("uploaded", "new"), valid.replace("300", "0"))) {
            assertEquals(CheckResult.FAILED, check(body).status)
        }
    }
}
