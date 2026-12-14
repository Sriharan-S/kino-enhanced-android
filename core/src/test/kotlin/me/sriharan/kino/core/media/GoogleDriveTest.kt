package me.sriharan.kino.core.media

import kotlinx.coroutines.runBlocking
import me.sriharan.kino.core.net.Stub
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Collections

/** Google Drive share links (Windows 0.6.0/0.6.1 `GoogleDriveTests`, `DriveConfirmFormTests`, ported; C-14.12). */
class GoogleDriveTest {
    private val id = "1AbCdEfGhIjKlMnOpQrStUvWxYz"
    private val direct = "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"

    @Test fun everyShareLinkBecomesTheDirectDownloadLink() {
        listOf(
            "https://drive.google.com/file/d/$id/view?usp=sharing",
            "https://drive.google.com/file/d/$id/view",
            "https://drive.google.com/file/d/$id/preview",
            "https://drive.google.com/file/d/$id",
            "https://drive.google.com/file/d/$id/edit?usp=drive_link",
            "https://drive.google.com/file/u/0/d/$id/view",
            "https://drive.google.com/open?id=$id",
            "https://drive.google.com/uc?id=$id&export=download",
            "https://drive.google.com/uc?export=download&id=$id",
            "https://docs.google.com/uc?id=$id&export=download",
            "https://docs.google.com/file/d/$id/edit",
            "  https://drive.google.com/file/d/$id/view  ",
        ).forEach { assertEquals(it, direct, GoogleDrive.directLink(it)) }
    }

    @Test fun theResourceKeyIsKept() {
        assertEquals("$direct&resourcekey=0-AbC_d", GoogleDrive.directLink("https://drive.google.com/file/d/$id/view?usp=sharing&resourcekey=0-AbC_d"))
        assertEquals("$direct&resourcekey=0-xyz", GoogleDrive.directLink("https://drive.google.com/open?id=$id&resourcekey=0-xyz"))
    }

    @Test fun otherLinksAreLeftAlone() {
        listOf(
            "https://example.com/file/d/abcdefghijklmnop/view",
            "https://drive.google.com/drive/folders/$id",
            "https://docs.google.com/document/d/$id/edit",
            "https://drive.google.com/open",
            "https://drive.google.com/file/d/short/view",
            direct,
            "not a link",
            "ftp://drive.google.com/file/d/$id/view",
        ).forEach { assertNull(it, GoogleDrive.directLink(it)) }
    }

    @Test fun aFolderIsNamedAsOne() {
        assertTrue(GoogleDrive.isFolder("https://drive.google.com/drive/folders/$id"))
        assertFalse(GoogleDrive.isFolder("https://drive.google.com/file/d/$id/view"))
        assertTrue(GoogleDrive.isDrive(direct))
        assertFalse(GoogleDrive.isDrive("https://example.com/video.mp4"))
    }

    @Test fun googlesHostsGetABrowsersUserAgent() {
        assertEquals(LinkProbe.BROWSER_USER_AGENT, LinkProbe.userAgentFor("https://drive.usercontent.google.com/download?id=1"))
        assertEquals(LinkProbe.BROWSER_USER_AGENT, LinkProbe.userAgentFor("https://drive.google.com/file/d/1/view"))
        assertEquals(LinkProbe.BROWSER_USER_AGENT, LinkProbe.userAgentFor("https://doc-0s-1c-docs.googleusercontent.com/docs/x"))
        assertEquals(LinkProbe.USER_AGENT, LinkProbe.userAgentFor("https://example.com/v.mp4"))
        assertEquals(LinkProbe.USER_AGENT, LinkProbe.userAgentFor("https://notgoogleusercontent.com/v.mp4"))
        assertEquals(LinkProbe.USER_AGENT, LinkProbe.userAgentFor(null))
    }

    // ---- What Drive's answer means -------------------------------------------------------------------

    private fun Interceptor.Chain.page(html: String, status: Int = 200, finalUrl: String? = null): Response {
        val req = if (finalUrl == null) request() else request().newBuilder().url(finalUrl).build()
        return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(status).message("")
            .header("Content-Type", "text/html; charset=utf-8").body(html.toResponseBody(null)).build()
    }

    private fun Interceptor.Chain.file(name: String): Response =
        Response.Builder().request(request()).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
            .header("Content-Type", "application/octet-stream").header("Content-Disposition", "attachment; filename=\"$name\"")
            .body(byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte()).toResponseBody(null)).build()

    private fun resolve(respond: (Interceptor.Chain) -> Response) =
        runBlocking { GoogleDrive.resolve(Stub.client(respond), "https://drive.google.com/file/d/$id/view?usp=sharing", 5000) }

    @Test fun aPublicFileIsTheConvertedLinkNamedByTheServer() {
        val seen = Collections.synchronizedList(mutableListOf<String>())
        val r = resolve { c ->
            seen += "${c.request().method} ${c.request().url} ${c.request().header("User-Agent")}"
            if (c.request().method == "HEAD") c.page("") else c.file("Film (2004).mkv")
        }
        assertNotNull(r)
        assertEquals(direct, r!!.url)
        assertEquals(DriveOutcome.FILE, r.outcome)
        assertNull(r.problem)
        assertEquals("Film (2004).mkv", r.answer.fileName)
        assertTrue(seen.toString(), seen.all { it.contains(direct) && it.endsWith(LinkProbe.BROWSER_USER_AGENT) })
    }

    @Test fun aPrivateFileSaysItIsntPublic() {
        val bySignIn = resolve { it.page("<!DOCTYPE html><html><head><title>Sign in - Google Accounts</title>", finalUrl = "https://accounts.google.com/v3/signin/identifier?continue=x") }
        assertEquals(DriveOutcome.NOT_PUBLIC, bySignIn!!.outcome)
        assertEquals(GoogleDrive.NOT_PUBLIC_TEXT, bySignIn.problem)
        val byPage = resolve { it.page("<!DOCTYPE html><html><head><title>Google Drive</title></head><body>You need access. Request access") }
        assertEquals(DriveOutcome.NOT_PUBLIC, byPage!!.outcome)
        assertEquals(DriveOutcome.NOT_PUBLIC, resolve { it.page("<html>forbidden", 403) }!!.outcome)
    }

    @Test fun aDownloadLimitSaysSo() {
        val r = resolve { it.page("<!DOCTYPE html><html><head><title>Google Drive - Quota exceeded</title></head><body>Too many users have viewed or downloaded this file recently.") }
        assertEquals(DriveOutcome.DOWNLOAD_LIMIT, r!!.outcome)
        assertTrue(r.problem!!.startsWith("Google Drive won't serve this file right now (download limit)"))
        assertEquals(DriveOutcome.DOWNLOAD_LIMIT, resolve { it.page("<html><title>Google Drive - Quota exceeded</title>", 403) }!!.outcome)
    }

    @Test fun thePageIsReadPastItsFirstKilobyteButAFileNeverIs() {
        val padding = " ".repeat(4000)
        assertEquals(DriveOutcome.DOWNLOAD_LIMIT, resolve { it.page("<!DOCTYPE html><html><head>$padding<title>Google Drive - Quota exceeded</title>") }!!.outcome)
        val file = runBlocking { LinkProbe.probe(Stub.client { it.file("x.mkv") }, direct, 5000, GoogleDrive.PAGE_BYTES) }
        assertNull(file.page)
    }

    private val virusPage = """
        <!DOCTYPE html><html><head><title>Google Drive - Virus scan warning</title></head><body>
        <p>Google Drive can't scan this file for viruses.</p>
        <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
        <input type="submit" value="Download anyway"/>
        <input type="hidden" name="id" value="$id"><input type="hidden" name="export" value="download">
        <input type="hidden" name="confirm" value="t"><input type="hidden" name="uuid" value="5f1e-22aa"></form></body></html>
    """.trimIndent()

    @Test fun aVirusScanPageWithAFormIsConfirmedOnce() {
        val r = resolve { c -> if (c.request().url.queryParameter("uuid") != null) c.file("Big.mkv") else c.page(virusPage) }
        assertEquals(DriveOutcome.FILE, r!!.outcome)
        assertEquals("https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t&uuid=5f1e-22aa", r.url)
        assertEquals("Big.mkv", r.answer.fileName)
    }

    @Test fun aVirusScanPageThatCantBeConfirmedSaysSo() {
        val noForm = resolve { it.page("<html><title>Google Drive - Virus scan warning</title><p>Google Drive can't scan this file for viruses.") }
        assertEquals(DriveOutcome.VIRUS_SCAN, noForm!!.outcome)
        assertEquals(GoogleDrive.VIRUS_SCAN_TEXT, noForm.problem)
        val stillAPage = resolve { it.page(virusPage) }
        assertEquals(DriveOutcome.VIRUS_SCAN, stillAPage!!.outcome)
        assertEquals(direct, stillAPage.url)
    }

    @Test fun aMissingFileOrAnotherPage() {
        assertEquals(DriveOutcome.NOT_FOUND, resolve { it.page("<html>Not found", 404) }!!.outcome)
        assertEquals(DriveOutcome.WEB_PAGE, resolve { it.page("<!doctype html><html><body>Something else") }!!.outcome)
        assertEquals(GoogleDrive.WEB_PAGE_TEXT, GoogleDrive.explain(DriveOutcome.WEB_PAGE))
    }

    @Test fun noAnswerNeverRefusesTheLink() {
        assertEquals(DriveOutcome.FILE, resolve { throw IOException("offline") }!!.outcome)
        assertNull(runBlocking { GoogleDrive.resolve(Stub.client { it.file("x") }, "https://example.com/v.mp4", 1000) })
    }

    @Test fun theFormIsReadInAnyAttributeOrder() {
        val page = """
            <html><title>Google Drive - Virus scan warning</title><form id='download-form' method="get" action='https://drive.usercontent.google.com/download'>
            <input type="submit" id="uc-download-link" value="Download anyway"/>
            <input value="1AbCdEfGhIjKlMnOpQrStUv" name="id" type="hidden">
            <input name=export type=hidden value=download>
            <input type='hidden' value='t' name='confirm'>
            <input type="hidden" name="uuid" value="5f3e&amp;11aa"></form>
        """.trimIndent()
        assertEquals(
            "https://drive.usercontent.google.com/download?id=1AbCdEfGhIjKlMnOpQrStUv&export=download&confirm=t&uuid=5f3e%2611aa",
            GoogleDrive.confirmLink(page),
        )
        assertEquals(DriveOutcome.VIRUS_SCAN, GoogleDrive.classify(LinkAnswer(LinkKind.WEB_PAGE, page = page)))
        assertNull(GoogleDrive.confirmLink("<form action=\"https://evil.example/download\"><input type=\"hidden\" name=\"id\" value=\"1AbCdEfGhIjKlMnOpQrStUv\"></form>"))
        assertNull(GoogleDrive.confirmLink("<form action=\"https://drive.usercontent.google.com/download\"><input type=\"hidden\" name=\"x\" value=\"1\"></form>"))
    }
}
