package com.neon16.gx.net

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Games from a share link, no sign-in needed: Google Drive (file or folder), Dropbox (file or
 * folder), MEGA (file or folder) or any direct http(s) link. Every call blocks: run on Dispatchers.IO.
 */
sealed class LinkEntry {
    abstract val name: String

    /** A downloadable file. [size] < 0 when unknown. */
    data class FileItem(
        override val name: String,
        val size: Long,
        internal val fetch: Fetch,
    ) : LinkEntry()

    /** A sub-folder that can be opened. */
    data class FolderItem(override val name: String, internal val open: () -> List<LinkEntry>) : LinkEntry()
}

/** How to download one file. */
sealed class Fetch {
    data class Http(val url: String) : Fetch()
    data class GoogleDrive(val id: String) : Fetch()
    data class Mega(val handle: String, val key: ByteArray, val folder: String?) : Fetch()
}

object LinkSources {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36 Neon16-GX"

    /** Which service a link belongs to, for the label next to a saved link. */
    fun serviceName(link: String): String = when {
        "drive.google" in link || "docs.google" in link -> "Google Drive"
        "dropbox" in link -> "Dropbox"
        "mega.nz" in link || "mega.co.nz" in link -> "MEGA"
        else -> "رابط مباشر"
    }

    /** Opens a link: a folder gives its content, a file gives one entry. */
    fun open(raw: String): List<LinkEntry> {
        val link = raw.trim()
        require(link.startsWith("http://") || link.startsWith("https://")) { "الرابط لازم يبدي بـ https://" }
        return when {
            "mega.nz" in link || "mega.co.nz" in link -> Mega.open(link)
            "drive.google" in link || "docs.google" in link -> GDrive.open(link)
            "dropbox.com" in link -> Dropbox.open(link)
            else -> listOf(LinkEntry.FileItem(fileNameFromUrl(link), -1, Fetch.Http(link)))
        }
    }

    /**
     * Downloads [file] into [dir]. Returns the saved file (named as on the service).
     * [progress] gets 0..1, or -1 while the size is unknown.
     */
    fun download(file: LinkEntry.FileItem, dir: File, progress: (Float) -> Unit): File {
        dir.mkdirs()
        val (stream, size, serverName) = when (val f = file.fetch) {
            is Fetch.Http -> httpStream(f.url)
            is Fetch.GoogleDrive -> GDrive.stream(f.id)
            is Fetch.Mega -> Mega.stream(f)
        }
        val name = safeName(file.name.takeIf { it.isNotBlank() && it.contains('.') } ?: serverName ?: file.name)
        val target = File(dir, name)
        val tmp = File(dir, "$name.part")
        val total = if (size > 0) size else file.size
        stream.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(128 * 1024)
                var read = 0L
                var lastReport = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    read += n
                    if (read - lastReport > 256 * 1024) {
                        lastReport = read
                        progress(if (total > 0) (read.toFloat() / total).coerceAtMost(1f) else -1f)
                    }
                }
            }
        }
        if (tmp.length() == 0L) { tmp.delete(); throw IOException("الملف فارغ") }
        target.delete()
        if (!tmp.renameTo(target)) throw IOException("تعذر حفظ الملف")
        progress(1f)
        return target
    }

    // ------------------------------------------------------------------ helpers

    internal fun connect(url: String, method: String = "GET", body: String? = null): HttpURLConnection {
        var current = url
        repeat(8) {
            val c = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", UA)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            }
            if (body != null) c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IOException("HTTP $code")
                current = URL(URL(current), loc).toString()
                c.disconnect()
                return@repeat
            }
            if (code == 404) throw IOException("الرابط غير موجود أو محذوف")
            if (code == 403 || code == 401) throw IOException("الرابط خاص — خلّي المشاركة «أي شخص لديه الرابط»")
            if (code !in 200..299) throw IOException("HTTP $code")
            return c
        }
        throw IOException("تحويلات كثيرة")
    }

    private fun httpStream(url: String): Triple<InputStream, Long, String?> {
        val c = connect(url)
        return Triple(c.inputStream, c.contentLengthLong, dispositionName(c) ?: fileNameFromUrl(c.url.toString()))
    }

    internal fun readText(c: HttpURLConnection): String = c.inputStream.bufferedReader().use { it.readText() }

    internal fun dispositionName(c: HttpURLConnection): String? {
        val d = c.getHeaderField("Content-Disposition") ?: return null
        Regex("""filename\*=UTF-8''([^;]+)""", RegexOption.IGNORE_CASE).find(d)?.let {
            return URLDecoder.decode(it.groupValues[1].trim('"'), "UTF-8")
        }
        return Regex("""filename="?([^";]+)"?""", RegexOption.IGNORE_CASE).find(d)?.groupValues?.get(1)
    }

    fun fileNameFromUrl(url: String): String =
        runCatching { URLDecoder.decode(url.substringBefore('?').substringBefore('#').substringAfterLast('/'), "UTF-8") }
            .getOrDefault("game").ifBlank { "game" }

    private fun safeName(name: String) = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim().ifBlank { "game" }

    internal fun unescapeHtml(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }

    internal fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // ------------------------------------------------------------------ Google Drive

    private object GDrive {
        fun open(link: String): List<LinkEntry> {
            folderId(link)?.let { return listFolder(it) }
            val id = fileId(link) ?: throw IOException("ما عرفنا رابط Google Drive")
            val name = runCatching { fileName(id) }.getOrNull() ?: "game"
            return listOf(LinkEntry.FileItem(name, -1, Fetch.GoogleDrive(id)))
        }

        private fun folderId(link: String) = Regex("""/folders/([A-Za-z0-9_-]{10,})""").find(link)?.groupValues?.get(1)
            ?: Regex("""[?&]id=([A-Za-z0-9_-]{10,})""").find(link)?.takeIf { "folderview" in link }?.groupValues?.get(1)

        private fun fileId(link: String) = Regex("""/d/([A-Za-z0-9_-]{10,})""").find(link)?.groupValues?.get(1)
            ?: Regex("""[?&]id=([A-Za-z0-9_-]{10,})""").find(link)?.groupValues?.get(1)

        /** Public folders are listed through Drive's embeddable folder view (no API key needed). */
        fun listFolder(id: String): List<LinkEntry> {
            val html = readText(connect("https://drive.google.com/embeddedfolderview?id=$id#list"))
            val entry = Regex(
                """<div class="flip-entry" id="entry-([A-Za-z0-9_-]+)"[\s\S]*?<a href="([^"]+)"[\s\S]*?<div class="flip-entry-title">([^<]*)</div>""",
            )
            val items = entry.findAll(html).map { m ->
                val entryId = m.groupValues[1]
                val href = m.groupValues[2]
                val name = unescapeHtml(m.groupValues[3]).trim()
                if ("/folders/" in href) LinkEntry.FolderItem(name) { listFolder(entryId) }
                else LinkEntry.FileItem(name, -1, Fetch.GoogleDrive(entryId))
            }.toList()
            if (items.isEmpty() && "flip-entry" !in html) throw IOException("المجلد خاص أو فارغ — خلّي المشاركة «أي شخص لديه الرابط»")
            return items
        }

        private fun fileName(id: String): String? {
            val html = readText(connect("https://drive.google.com/file/d/$id/view"))
            val t = Regex("""<title>([^<]*)</title>""").find(html)?.groupValues?.get(1) ?: return null
            return unescapeHtml(t).removeSuffix(" - Google Drive").trim().takeIf { it.isNotEmpty() && it != "Google Drive" }
        }

        /** Big files get a "can't scan for viruses" page; its form gives the real download link. */
        fun stream(id: String): Triple<InputStream, Long, String?> {
            var c = connect("https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t")
            if (c.contentType?.startsWith("text/html") == true) {
                val html = readText(c)
                val action = Regex("""<form[^>]+action="([^"]+)"""").find(html)?.groupValues?.get(1)
                    ?: throw IOException("Google Drive رفض التنزيل (حد التنزيلات أو ملف خاص)")
                val inputs = Regex("""<input[^>]+name="([^"]+)"[^>]+value="([^"]*)"""").findAll(html)
                    .joinToString("&") { "${enc(it.groupValues[1])}=${enc(unescapeHtml(it.groupValues[2]))}" }
                c = connect(unescapeHtml(action) + (if ('?' in action) "&" else "?") + inputs)
                if (c.contentType?.startsWith("text/html") == true) throw IOException("Google Drive رفض التنزيل (حد التنزيلات أو ملف خاص)")
            }
            return Triple(c.inputStream, c.contentLengthLong, dispositionName(c))
        }
    }

    // ------------------------------------------------------------------ Dropbox

    private object Dropbox {
        fun open(link: String): List<LinkEntry> {
            val direct = when {
                Regex("""[?&]dl=0""").containsMatchIn(link) -> link.replace(Regex("""([?&])dl=0"""), "$1dl=1")
                Regex("""[?&]dl=1""").containsMatchIn(link) -> link
                '?' in link -> "$link&dl=1"
                else -> "$link?dl=1"
            }
            // A shared folder downloads as one zip that holds all its games.
            val isFolder = "/scl/fo/" in link || "/sh/" in link
            val name = if (isFolder) "dropbox-folder.zip" else fileNameFromUrl(link)
            return listOf(LinkEntry.FileItem(name, -1, Fetch.Http(direct)))
        }
    }

    // ------------------------------------------------------------------ MEGA

    /** MEGA public links: files are AES-128-CTR encrypted, the key is the part after '#'. */
    private object Mega {
        private const val API = "https://g.api.mega.co.nz/cs"
        private var seq = (Math.random() * 1_000_000).toInt()

        fun open(link: String): List<LinkEntry> {
            Regex("""/folder/([A-Za-z0-9_-]+)#([A-Za-z0-9_-]+)""").find(link)?.let { return folder(it.groupValues[1], it.groupValues[2]) }
            Regex("""#F!([A-Za-z0-9_-]+)!([A-Za-z0-9_-]+)""").find(link)?.let { return folder(it.groupValues[1], it.groupValues[2]) }
            val m = Regex("""/file/([A-Za-z0-9_-]+)#([A-Za-z0-9_-]+)""").find(link)
                ?: Regex("""#!([A-Za-z0-9_-]+)!([A-Za-z0-9_-]+)""").find(link)
                ?: throw IOException("رابط MEGA ناقص — لازم يحتوي المفتاح بعد علامة #")
            val handle = m.groupValues[1]
            val key = b64(m.groupValues[2])
            if (key.size != 32) throw IOException("مفتاح MEGA غير صحيح")
            val res = api(JSONObject().put("a", "g").put("p", handle), null) as JSONObject
            val name = attrName(res.optString("at"), fileAesKey(key)) ?: "game"
            return listOf(LinkEntry.FileItem(name, res.optLong("s", -1), Fetch.Mega(handle, key, null)))
        }

        private fun folder(folderHandle: String, keyB64: String): List<LinkEntry> {
            val folderKey = b64(keyB64)
            if (folderKey.size != 16) throw IOException("مفتاح مجلد MEGA غير صحيح")
            val res = api(JSONObject().put("a", "f").put("c", 1).put("ca", 1).put("r", 1), folderHandle) as JSONObject
            val nodes = res.getJSONArray("f")
            data class Node(val h: String, val p: String, val type: Int, val name: String, val size: Long, val key: ByteArray?)
            val all = (0 until nodes.length()).mapNotNull { i ->
                val n = nodes.getJSONObject(i)
                val enc = n.optString("k").split('/').firstOrNull()?.substringAfter(':', "")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val raw = runCatching { aesEcbDecrypt(folderKey, b64(enc)) }.getOrNull() ?: return@mapNotNull null
                val type = n.optInt("t")
                val aes = if (type == 0 && raw.size >= 32) fileAesKey(raw) else raw.copyOf(16)
                val name = attrName(n.optString("a"), aes) ?: n.optString("h")
                Node(n.getString("h"), n.optString("p"), type, name, n.optLong("s", -1), if (type == 0) raw else null)
            }
            val handles = all.map { it.h }.toSet()
            fun children(parent: String): List<LinkEntry> = all.filter { it.p == parent }.sortedWith(compareBy({ it.type == 0 }, { it.name.lowercase() })).map { n ->
                if (n.type == 1) LinkEntry.FolderItem(n.name) { children(n.h) }
                else LinkEntry.FileItem(n.name, n.size, Fetch.Mega(n.h, n.key!!, folderHandle))
            }
            // The shared folder itself is the node whose parent is not in the listing.
            val root = all.firstOrNull { it.type == 1 && it.p !in handles } ?: throw IOException("مجلد MEGA فارغ")
            return children(root.h)
        }

        fun stream(f: Fetch.Mega): Triple<InputStream, Long, String?> {
            val req = JSONObject().put("a", "g").put("g", 1).put(if (f.folder == null) "p" else "n", f.handle)
            val res = api(req, f.folder) as JSONObject
            val url = res.optString("g").ifEmpty { throw IOException("MEGA ما أعطى رابط تنزيل (ممكن تجاوزت حد التنزيل)") }
            val k = fileAesKey(f.key)
            val iv = f.key.copyOfRange(16, 24) + ByteArray(8)
            val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(iv))
            }
            val c = connect(url)
            return Triple(CipherInputStream(c.inputStream, cipher), res.optLong("s", c.contentLengthLong), null)
        }

        private fun api(cmd: JSONObject, folder: String?): Any {
            repeat(4) { attempt ->
                val url = "$API?id=${seq++}" + (folder?.let { "&n=$it" } ?: "")
                val text = readText(connect(url, "POST", JSONArray().put(cmd).toString()))
                val trimmed = text.trim()
                if (trimmed.startsWith("-") || trimmed.matches(Regex("""-?\d+"""))) {
                    val code = trimmed.toIntOrNull() ?: -1
                    if (code == -3 && attempt < 3) { Thread.sleep(800L * (attempt + 1)); return@repeat }
                    throw megaError(code)
                }
                val arr = JSONArray(trimmed)
                val first = arr.get(0)
                if (first is Int) {
                    if (first == -3 && attempt < 3) { Thread.sleep(800L * (attempt + 1)); return@repeat }
                    throw megaError(first)
                }
                return first
            }
            throw IOException("MEGA مشغول، حاول بعد شوية")
        }

        private fun megaError(code: Int) = IOException(
            when (code) {
                -9 -> "الملف غير موجود على MEGA"
                -11, -18 -> "الرابط غير متاح حالياً"
                -16 -> "الحساب محظور أو الملف محذوف"
                -17 -> "تجاوزت حد التنزيل المجاني من MEGA"
                else -> "خطأ من MEGA ($code)"
            }
        )

        /** 256-bit file key -> 128-bit AES key (the two halves XORed). */
        private fun fileAesKey(k: ByteArray) = ByteArray(16) { (k[it].toInt() xor k[it + 16].toInt()).toByte() }

        private fun attrName(at: String, aesKey: ByteArray): String? = runCatching {
            if (at.isEmpty()) return null
            val c = Cipher.getInstance("AES/CBC/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(ByteArray(16)))
            }
            val plain = String(c.doFinal(pad16(b64(at))), Charsets.UTF_8).trimEnd('\u0000')
            if (!plain.startsWith("MEGA")) return null
            JSONObject(plain.removePrefix("MEGA").substringBeforeLast('}') + "}").optString("n").ifEmpty { null }
        }.getOrNull()

        private fun aesEcbDecrypt(key: ByteArray, data: ByteArray): ByteArray =
            Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES")) }.doFinal(pad16(data))

        private fun pad16(b: ByteArray) = if (b.size % 16 == 0) b else b.copyOf((b.size / 16 + 1) * 16)

        private fun b64(s: String): ByteArray = Base64.decode(s.trim(), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }
}
