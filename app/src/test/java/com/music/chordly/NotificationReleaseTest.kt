package com.music.chordly

import com.music.chordly.data.AppUpdateChecker
import org.junit.Assert.*
import org.junit.Test

class NotificationReleaseTest {
    @Test fun artistBaselineAndReorderingAreQuiet() {
        assertNull(AlertPolicy.release(null, listOf("old")))
        assertNull(AlertPolicy.release(setOf("a", "b"), listOf("b", "a")))
        assertEquals("new", AlertPolicy.release(setOf("old"), listOf("new", "old")))
    }

    @Test fun recommendationsSkipHistoryAndPriorPicks() {
        val ids = listOf("invalid", "aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc")
        assertEquals(ids.last(), AlertPolicy.candidate(ids, setOf(ids[1]), setOf("pick:" + ids[2])))
    }

    private fun choose(vararg supported: String, broken: String = "none"): String? {
        val repo = "izalmakestuff/Chordly"
        val tag = "v1.13.0"
        val files = listOf("", "_armeabi-v7a", "_x86_64", "_arm64-v8a").joinToString(",") {
            val name = "Chordly-$tag$it.apk"
            val size = if (it == broken) 0 else 800
            """{"name":"$name","state":"uploaded","size":$size,"digest":"sha256:${"c".repeat(64)}",
            "browser_download_url":"https://github.com/$repo/releases/download/$tag/$name"}"""
        }
        return AppUpdateChecker.evaluate(repo, "1.12.5", "Chordly-", supported.toList()) {
            200 to """{"tag_name":"$tag","html_url":"https://github.com/$repo/releases/tag/$tag","assets":[$files]}"""
        }.update?.apkUrl?.substringAfterLast('/')
    }

    @Test fun deviceOrderWinsOverUploadOrder() {
        assertEquals("Chordly-v1.13.0_arm64-v8a.apk", choose("arm64-v8a", "armeabi-v7a"))
        assertEquals("Chordly-v1.13.0_armeabi-v7a.apk", choose("armeabi-v7a"))
        assertEquals("Chordly-v1.13.0_x86_64.apk", choose("x86_64"))
    }

    @Test fun fallbackWhenNoValidSpecificBuild() {
        assertEquals("Chordly-v1.13.0.apk", choose("other"))
        assertEquals("Chordly-v1.13.0.apk", choose("x86_64", broken = "_x86_64"))
        assertNull(choose("other", broken = ""))
    }
}
