package com.flabuis.tgmusic.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.system.exitProcess

/**
 * Updates the PC app from GitHub releases (tags "pc-v1.0.N"), downloading only what changed.
 *
 * Every release carries:
 *  - manifest.json: every file of the app with its SHA-256, plus "patch" — the files that changed
 *    compared with the release before it;
 *  - patch.zip: just those changed files;
 *  - the full portable zip, used only if the patches can't cover the gap.
 *
 * The app hashes its own files, works out which ones differ from the newest manifest, and for each
 * of them downloads the patch of the release where that file last changed. Usually that's one small
 * zip with the app jar. Files are checked against their hashes, staged, and a small PowerShell
 * script swaps them in once the app has closed (Windows locks files of a running program), then
 * starts it again. Login and settings live in %APPDATA%\TgMusic and are not touched.
 */
object Updater {
    private const val TAG = "Updater"
    private const val RELEASES = "https://api.github.com/repos/Flabuis/TgMusic/releases?per_page=40"
    private const val CHECK_EVERY_MS = 20L * 60 * 1000

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val version: String, val notes: String, val bytes: Long, val full: Boolean) : State
        data class Downloading(val version: String, val done: Long, val total: Long) : State
        data object Restarting : State
        data class Failed(val message: String) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** Folder with TgMusic.exe; null when not running from a packaged build (e.g. gradle run). */
    private val root: File? = System.getProperty("jpackage.app-path")?.let { File(it).parentFile }
    val supported get() = root != null

    private var plan: Plan? = null
    private var job: Job? = null

    private class Asset(val name: String, val url: String, val size: Long)
    private class Release(val version: String, val number: Int, val notes: String, val assets: Map<String, Asset>)
    private class Entry(val sha: String, val size: Long)
    private class Manifest(val files: Map<String, Entry>, val patch: Set<String>)
    private class Plan(
        val target: Release,
        val manifest: Manifest,
        /** release -> files to take from its patch.zip */
        val fromPatches: Map<Release, List<String>>,
        /** null = patches are enough */
        val full: Asset?,
        val needed: List<String>,
        val delete: List<String>,
        val bytes: Long,
    )

    fun start() {
        if (root == null) return
        scope.launch {
            delay(5000)
            while (true) {
                if (_state.value !is State.Downloading && _state.value !is State.Restarting) check()
                delay(CHECK_EVERY_MS)
            }
        }
    }

    fun checkNow() {
        if (root == null) return
        if (job?.isActive == true) return
        job = scope.launch { check() }
    }

    fun install() {
        val p = plan ?: return
        if (job?.isActive == true && _state.value is State.Downloading) return
        job = scope.launch {
            try {
                apply(p)
            } catch (e: Exception) {
                Log.w(TAG, "update failed", e)
                _state.value = State.Failed("Не получилось обновить: ${e.message}")
            }
        }
    }

    private fun number(version: String): Int = version.substringAfterLast('.').toIntOrNull() ?: 0

    private suspend fun check() {
        val r = root ?: return
        val shown = _state.value
        if (shown !is State.Available) _state.value = State.Checking
        try {
            val current = number(BuildInfo.VERSION)
            val newer = releases().filter { it.number > current }.sortedByDescending { it.number }
            if (newer.isEmpty()) {
                plan = null
                _state.value = State.UpToDate
                return
            }
            val target = newer.first()
            // Same newest version as last time: the plan is still good, don't hash everything again.
            if (shown is State.Available && plan?.target?.version == target.version) return
            val p = makePlan(r, newer)
            plan = p
            if (p.needed.isEmpty() && p.delete.isEmpty()) {
                _state.value = State.UpToDate
                return
            }
            _state.value = State.Available(target.version, target.notes, p.bytes, p.full != null)
        } catch (e: Exception) {
            Log.w(TAG, "check failed", e)
            if (shown !is State.Available) _state.value = State.Failed("Не проверилось обновление: ${e.message}")
            else _state.value = shown
        }
    }

    private fun releases(): List<Release> {
        val arr = JSONArray(httpText(RELEASES))
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("tag_name").startsWith("pc-v") && !it.optBoolean("draft") }
            .map { o ->
                val version = o.getString("tag_name").removePrefix("pc-v")
                val assets = o.getJSONArray("assets").let { a ->
                    (0 until a.length()).map { a.getJSONObject(it) }.associate {
                        it.getString("name") to Asset(it.getString("name"), it.getString("browser_download_url"), it.optLong("size"))
                    }
                }
                Release(version, number(version), o.optString("body").trim(), assets)
            }
    }

    private fun manifest(rel: Release): Manifest? {
        val a = rel.assets["manifest.json"] ?: return null
        val o = JSONObject(httpText(a.url))
        val files = o.getJSONObject("files").let { f ->
            f.keySet().associateWith { k -> f.getJSONObject(k).let { Entry(it.getString("sha256"), it.optLong("size")) } }
        }
        val patch = o.optJSONArray("patch")?.let { arr -> (0 until arr.length()).map { arr.getString(it) }.toSet() } ?: emptySet()
        return Manifest(files, patch)
    }

    private fun makePlan(r: File, newer: List<Release>): Plan {
        val target = newer.first()
        val manifests = newer.associateWith { manifest(it) }
        val tm = manifests[target] ?: throw IllegalStateException("у версии ${target.version} нет manifest.json")
        val local = hashLocal(r)
        val needed = tm.files.filter { (path, e) -> local[path] != e.sha }.keys.sorted()
        // Only leftovers of the app itself are removed, never anything else in the folder.
        val delete = (local.keys - tm.files.keys).filter { it.startsWith("app/") || it.startsWith("runtime/") }.sorted()

        // For each file: the newest release whose patch has exactly the version we need.
        val fromPatches = mutableMapOf<Release, MutableList<String>>()
        var coverable = true
        for (path in needed) {
            val sha = tm.files.getValue(path).sha
            val rel = newer.firstOrNull { rel ->
                val m = manifests[rel]
                m != null && path in m.patch && m.files[path]?.sha == sha && rel.assets.containsKey("patch.zip")
            }
            if (rel == null) {
                coverable = false
                break
            }
            fromPatches.getOrPut(rel) { mutableListOf() } += path
        }
        val fullAsset = target.assets.values.firstOrNull { it.name.endsWith("-portable.zip") }
        val patchBytes = fromPatches.keys.sumOf { it.assets.getValue("patch.zip").size }
        val useFull = !coverable || (fullAsset != null && patchBytes > fullAsset.size * 0.8)
        if (useFull && fullAsset == null) throw IllegalStateException("нет полного архива версии ${target.version}")
        return Plan(
            target = target,
            manifest = tm,
            fromPatches = if (useFull) emptyMap() else fromPatches,
            full = if (useFull) fullAsset else null,
            needed = needed,
            delete = delete,
            bytes = if (useFull) fullAsset!!.size else patchBytes,
        )
    }

    private fun hashLocal(r: File): Map<String, String> =
        r.walkTopDown().filter { it.isFile }.associate { f ->
            f.relativeTo(r).invariantSeparatorsPath to sha256(f.inputStream())
        }

    private fun sha256(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        input.use {
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun apply(p: Plan) {
        val r = root ?: return
        val work = AppDirs.dir("update").apply { deleteRecursively(); mkdirs() }
        val staging = File(work, "files").apply { mkdirs() }
        val total = p.bytes
        var done = 0L
        _state.value = State.Downloading(p.target.version, 0, total)
        val wanted = p.needed.toSet()

        fun extract(asset: Asset, take: Set<String>, stripFirst: Boolean) {
            val zip = File(work, asset.name)
            download(asset.url, zip) { n ->
                _state.value = State.Downloading(p.target.version, done + n, total)
            }
            done += asset.size
            ZipInputStream(zip.inputStream().buffered()).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name.replace('\\', '/').let { if (stripFirst) it.substringAfter('/', "") else it }
                    if (name.isEmpty() || name !in take) continue
                    val out = File(staging, name)
                    require(out.canonicalPath.startsWith(staging.canonicalPath)) { "плохой путь в архиве" }
                    out.parentFile.mkdirs()
                    out.outputStream().use { zin.copyTo(it) }
                }
            }
            zip.delete()
        }

        if (p.full != null) {
            extract(p.full, wanted, stripFirst = true)
        } else {
            for ((rel, files) in p.fromPatches) extract(rel.assets.getValue("patch.zip"), files.toSet(), stripFirst = false)
        }

        // Every file has to match the manifest, or nothing is replaced.
        for (path in p.needed) {
            val f = File(staging, path)
            if (!f.exists()) throw IllegalStateException("в обновлении нет $path")
            if (sha256(f.inputStream()) != p.manifest.files.getValue(path).sha) throw IllegalStateException("$path повреждён")
        }

        val deleteList = File(work, "delete.txt").apply { writeText(p.delete.joinToString("\n")) }
        val script = File(work, "apply.ps1").apply { writeText(APPLY_PS1) }
        val exe = File(System.getProperty("jpackage.app-path"))
        _state.value = State.Restarting
        Log.w(TAG, "applying ${p.target.version}: ${p.needed.size} files, ${p.delete.size} removed, ${p.bytes} bytes")

        ProcessBuilder(
            "powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden",
            "-File", script.absolutePath,
            "-ProcId", ProcessHandle.current().pid().toString(),
            "-Root", r.absolutePath,
            "-Staging", staging.absolutePath,
            "-DeleteList", deleteList.absolutePath,
            "-Exe", exe.absolutePath,
        ).redirectErrorStream(true)
            .redirectOutput(File(work, "apply.log"))
            .start()

        Hotkeys.shutdown()
        Player.shutdown()
        Thread.sleep(400)
        exitProcess(0)
    }

    private fun httpText(url: String): String {
        val c = open(url)
        return try {
            if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
            c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }

    private fun download(url: String, to: File, onBytes: (Long) -> Unit) {
        val c = open(url)
        try {
            if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
            c.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var n = 0L
                    var last = 0L
                    while (true) {
                        val k = input.read(buf)
                        if (k < 0) break
                        out.write(buf, 0, k)
                        n += k
                        if (n - last > 256 * 1024) {
                            onBytes(n)
                            last = n
                        }
                    }
                    onBytes(n)
                }
            }
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        var u = url
        repeat(5) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "TgMusic-Desktop/${BuildInfo.VERSION}")
            c.setRequestProperty("Accept", if ("api.github.com" in u) "application/vnd.github+json" else "*/*")
            val code = c.responseCode
            if (code in 300..399) {
                u = c.getHeaderField("Location") ?: return c
                c.disconnect()
            } else return c
        }
        throw IllegalStateException("слишком много перенаправлений")
    }

    /**
     * Waits for the app to close, copies the new files in, removes old ones, starts the app. ASCII only.
     * Has to work in PowerShell 2.0 (Windows 7): there is no `Get-ChildItem -File` there, and
     * `foreach` over an empty result runs once with null, so both lists are always arrays.
     */
    private val APPLY_PS1 = """
        param([int]${'$'}ProcId, [string]${'$'}Root, [string]${'$'}Staging, [string]${'$'}DeleteList, [string]${'$'}Exe)
        ${'$'}ErrorActionPreference = 'Continue'
        try { Wait-Process -Id ${'$'}ProcId -Timeout 30 -ErrorAction SilentlyContinue } catch {}
        Start-Sleep -Milliseconds 700
        ${'$'}files = @(Get-ChildItem -LiteralPath ${'$'}Staging -Recurse | Where-Object { -not ${'$'}_.PSIsContainer })
        foreach (${'$'}f in ${'$'}files) {
            ${'$'}rel = ${'$'}f.FullName.Substring(${'$'}Staging.Length).TrimStart('\', '/')
            ${'$'}dst = Join-Path ${'$'}Root ${'$'}rel
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent ${'$'}dst) | Out-Null
            for (${'$'}i = 0; ${'$'}i -lt 40; ${'$'}i++) {
                try { Copy-Item -LiteralPath ${'$'}f.FullName -Destination ${'$'}dst -Force -ErrorAction Stop; break }
                catch { Start-Sleep -Milliseconds 500 }
            }
            Write-Output "copied ${'$'}rel"
        }
        if (Test-Path -LiteralPath ${'$'}DeleteList) {
            foreach (${'$'}line in [System.IO.File]::ReadAllLines(${'$'}DeleteList)) {
                if (${'$'}line.Trim() -eq '') { continue }
                ${'$'}p = Join-Path ${'$'}Root ${'$'}line
                if (Test-Path -LiteralPath ${'$'}p) { Remove-Item -LiteralPath ${'$'}p -Force -ErrorAction SilentlyContinue; Write-Output "removed ${'$'}line" }
            }
        }
        Remove-Item -LiteralPath ${'$'}Staging -Recurse -Force -ErrorAction SilentlyContinue
        Start-Process -FilePath ${'$'}Exe
    """.trimIndent()
}
