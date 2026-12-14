package com.debloater.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ApplyResult(val id: String, val pkg: String, val name: String, val action: String, val status: String, val detail: String)
data class ApplySummary(val results: List<ApplyResult>, val counts: Map<String, Int>, val logFile: String)

object Engine {

    fun scan(): Pair<Map<String, Catalog.PkgInfo>, Set<String>> {
        val pkgs = mutableMapOf<String, Catalog.PkgInfo>()
        val all = parsePkgList(Shell.sh("pm list packages -f -u --user 0"))
        val plain = parsePkgNames(Shell.sh("pm list packages --user 0"))
        val system = parsePkgNames(Shell.sh("pm list packages -s --user 0")).toSet()
        val third = parsePkgNames(Shell.sh("pm list packages -3 --user 0")).toSet()
        val disabled = parsePkgNames(Shell.sh("pm list packages -d --user 0")).toSet()
        val names = if (plain.isNotEmpty()) plain.toSet() else all.keys
        for (pkg in names) {
            val path = all[pkg] ?: ""
            val isSystem = pkg in system || path.startsWith("/system") || path.startsWith("/product") || path.startsWith("/vendor") || path.startsWith("/apex") || path.startsWith("/oem")
            pkgs[pkg] = Catalog.PkgInfo(pkg, path, isSystem, pkg in third, pkg in disabled)
        }
        // protected roles (best effort)
        val protected = mutableSetOf<String>()
        fun addProtected(out: String) {
            // resolve-activity / role holders output: look for package names
            Regex("([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)/").findAll(out).forEach { protected.add(it.groupValues[1]) }
            Regex("name=([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)").findAll(out).forEach { protected.add(it.groupValues[1]) }
            // role holders lines like: com.foo.bar
            out.lines().map { it.trim() }.forEach { line ->
                if (Regex("^[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+$").matches(line)) protected.add(line)
            }
        }
        val home = Shell.sh("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
        addProtected(home.out)
        val dialer = Shell.sh("cmd role get-role-holders android.app.role.DIALER")
        if (dialer.out.isNotBlank() && !dialer.out.lowercase().contains("error")) addProtected(dialer.out)
        val sms = Shell.sh("cmd role get-role-holders android.app.role.SMS")
        if (sms.out.isNotBlank() && !sms.out.lowercase().contains("error")) addProtected(sms.out)
        val browser = Shell.sh("cmd role get-role-holders android.app.role.BROWSER")
        if (browser.out.isNotBlank() && !browser.out.lowercase().contains("error")) addProtected(browser.out)
        // ime
        val ime = Shell.sh("settings get secure default_input_method")
        Regex("^([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)/").find(ime.out.trim())?.let { protected.add(it.groupValues[1]) }
        // webview
        val wv = Shell.sh("dumpsys webviewupdate")
        Regex("packageName\\s*=\\s*([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)").findAll(wv.out).forEach { protected.add(it.groupValues[1]) }
        return pkgs to protected
    }

    private fun parsePkgNames(r: CmdResult): List<String> {
        if (r.out.isBlank()) return emptyList()
        val out = mutableListOf<String>()
        for (line in r.out.lines()) {
            val t = line.trim()
            if (t.startsWith("package:")) out.add(t.removePrefix("package:").substringAfterLast('=').trim())
        }
        return out
    }

    private fun parsePkgList(r: CmdResult): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (line in r.out.lines()) {
            val t = line.trim()
            if (!t.startsWith("package:")) continue
            val body = t.removePrefix("package:")
            if ('=' in body) {
                val path = body.substringBeforeLast('=')
                val pkg = body.substringAfterLast('=').trim()
                if (pkg.isNotEmpty()) out[pkg] = path
            } else {
                val pkg = body.trim(); if (pkg.isNotEmpty()) out[pkg] = ""
            }
        }
        return out
    }

    private fun disconnected(text: String): Boolean {
        val l = text.lowercase()
        return listOf("device offline", "not found", "closed", "connection reset").any { it in l }
    }

    private fun isPresent(pkg: String): Boolean {
        val r = Shell.sh("pm list packages --user 0 $pkg")
        return "package:$pkg" in r.out
    }
    private fun isDisabled(pkg: String): Boolean {
        val r = Shell.sh("pm list packages -d --user 0 $pkg")
        return "package:$pkg" in r.out
    }
    private fun appopsGet(pkg: String, op: String): String? {
        val r = Shell.sh("cmd appops get $pkg $op")
        val m = Regex("$op:\\s*([A-Za-z_]+)").find(r.out + "\n" + r.err) ?: return null
        return m.groupValues[1]
    }
    private fun standbyBucket(pkg: String): String {
        val r = Shell.sh("am get-standby-bucket $pkg")
        return r.out.trim().lines().lastOrNull()?.trim() ?: ""
    }

    data class UndoEntry(val pkg: String, val name: String, val action: String, val undo: List<String>, val restorable: Boolean, val note: String = "")

    private fun sessionDir(context: Context): File {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dir = File(context.filesDir, "sessions/$stamp")
        dir.mkdirs()
        return dir
    }

    fun apply(context: Context, plan: Catalog.Plan, selectedIds: Set<String>, onProgress: (String) -> Unit): ApplySummary {
        val items = plan.sections.flatMap { it.groups }.flatMap { it.items }.filter { it.id in selectedIds && it.action != "manual" }
        val dir = sessionDir(context)
        val undo = mutableListOf<UndoEntry>()
        val log = mutableListOf<ApplyResult>()
        val counts = mutableMapOf<String, Int>()

        fun count(k: String) { counts[k] = (counts[k] ?: 0) + 1 }
        fun record(id: String, pkg: String, name: String, action: String, status: String, detail: String) {
            log.add(ApplyResult(id, pkg, name, action, status, detail))
        }
        fun saveUndo() {
            val arr = JSONArray()
            for (e in undo) {
                val o = JSONObject()
                o.put("pkg", e.pkg); o.put("name", e.name); o.put("action", e.action); o.put("restorable", e.restorable); o.put("note", e.note)
                val a = JSONArray(); e.undo.forEach { a.put(it) }; o.put("undo", a)
                arr.put(o)
            }
            File(dir, "undo.json").writeText(arr.toString(2))
            // also write a shell rollback script
            val sh = buildString {
                appendLine("#!/system/bin/sh")
                appendLine("# Debloater rollback - generated ${Date()}")
                appendLine("# Run as root or via: sh rollback.sh (with adb/shizuku shell)")
                for (e in undo.asReversed()) {
                    if (!e.restorable) { appendLine("# NOT RESTORABLE: ${e.pkg} (${e.note})"); continue }
                    for (cmd in e.undo) appendLine(cmd)
                }
            }
            File(dir, "rollback.sh").writeText(sh)
        }

        val total = items.size.coerceAtLeast(1)
        items.forEachIndexed { idx, item ->
            onProgress("[${idx + 1}/$total] ${item.action}: ${item.name} (${item.pkg})")
            try {
                val (status, detail) = applyOne(item, undo, onProgress)
                count(status)
                record(item.id, item.pkg, item.name, item.action, status, detail)
                saveUndo() // persist undo after each change
            } catch (t: Throwable) {
                count("failed")
                record(item.id, item.pkg, item.name, item.action, "failed", t.message ?: "error")
                saveUndo()
            }
        }

        // write log
        val logArr = JSONArray()
        for (r in log) {
            val o = JSONObject(); o.put("id", r.id); o.put("pkg", r.pkg); o.put("name", r.name); o.put("action", r.action); o.put("status", r.status); o.put("detail", r.detail); logArr.put(o)
        }
        File(dir, "apply_log.json").writeText(logArr.toString(2))
        onProgress("Done. Undo/log saved to: ${dir.absolutePath}")
        return ApplySummary(log, counts, dir.absolutePath)
    }

    private fun applyOne(item: Catalog.Item, undo: MutableList<UndoEntry>, onProgress: (String) -> Unit): Pair<String, String> {
        return when (item.action) {
            "setting" -> applySetting(item, undo)
            "restrict" -> applyRestrict(item, undo)
            "mute" -> applyMute(item, undo)
            "disable", "hide", "uninstall" -> applyRemove(item, undo, onProgress)
            else -> "skipped" to "Unsupported action"
        }
    }

    private fun applySetting(item: Catalog.Item, undo: MutableList<UndoEntry>): Pair<String, String> {
        val key = item.pkg
        val old = Shell.sh("settings get global $key").out.trim().ifEmpty { "null" }
        undo.add(UndoEntry(key, item.name, "setting", if (old != "null") listOf("settings put global $key $old") else emptyList(), old != "null", if (old=="null") "Previous value unknown" else ""))
        val r = Shell.sh("settings put global $key 0")
        val after = Shell.sh("settings get global $key").out.trim()
        return if (after == "0") "setting" to "$key: $old -> 0" else "failed" to (r.output.ifBlank { "read back $after" })
    }

    private fun applyRestrict(item: Catalog.Item, undo: MutableList<UndoEntry>): Pair<String, String> {
        val pkg = item.pkg
        val cmds = mutableListOf<String>()
        val details = mutableListOf<String>()
        var changed = 0
        val ops = listOf("RUN_ANY_IN_BACKGROUND", "RUN_IN_BACKGROUND")
        for (op in ops) {
            val old = appopsGet(pkg, op) ?: continue
            if (old == "ignore") { details.add("$op already ignored"); continue }
            cmds.add("cmd appops set $pkg $op $old")
        }
        val oldBucket = standbyBucket(pkg)
        val restrictBucket = oldBucket.isNotEmpty() && oldBucket !in setOf("5","10","restricted","never")
        if (restrictBucket) cmds.add("am set-standby-bucket $pkg $oldBucket")
        if (cmds.isNotEmpty()) undo.add(UndoEntry(pkg, item.name, "restrict", cmds, true))

        for (op in ops) {
            val old = appopsGet(pkg, op) ?: continue
            if (old == "ignore") continue
            Shell.sh("cmd appops set $pkg $op ignore")
            val after = appopsGet(pkg, op)
            if (after == "ignore") { changed++; details.add("$op ignored") } else details.add("$op failed")
        }
        if (restrictBucket) {
            Shell.sh("am set-standby-bucket $pkg restricted")
            if (standbyBucket(pkg) == "restricted") { changed++; details.add("standby restricted") }
        }
        return if (changed > 0) "restricted" to details.joinToString("; ") else "failed" to (details.joinToString("; ").ifBlank { "No background restriction could be applied" })
    }

    private fun applyMute(item: Catalog.Item, undo: MutableList<UndoEntry>): Pair<String, String> {
        // best-effort: restrict background + try to revoke POST_NOTIFICATIONS on API 33+
        val (s, d) = applyRestrict(item, undo)
        val pkg = item.pkg
        val extra = StringBuilder(d)
        val sdk = android.os.Build.VERSION.SDK_INT
        if (sdk >= 33) {
            val dump = Shell.sh("dumpsys package $pkg").out
            val granted = dump.contains("POST_NOTIFICATIONS: granted=true")
            val r = Shell.sh("pm revoke --user 0 $pkg android.permission.POST_NOTIFICATIONS")
            if (r.ok || r.output.contains("not granted") || r.output.isBlank()) {
                // record undo best-effort (grant back) by appending to last undo if same pkg
                if (granted) {
                    val last = undo.lastOrNull { it.pkg == pkg }
                    if (last != null) {
                        val newUndo = last.undo.toMutableList()
                        newUndo.add(0, "pm grant --user 0 $pkg android.permission.POST_NOTIFICATIONS")
                        undo[undo.indexOf(last)] = last.copy(undo = newUndo)
                    }
                }
                extra.append("; notifications revoked")
            }
        }
        return (if (s == "restricted") "muted" else s) to extra.toString()
    }

    private fun applyRemove(item: Catalog.Item, undo: MutableList<UndoEntry>, onProgress: (String) -> Unit): Pair<String, String> {
        val pkg = item.pkg
        val sdk = android.os.Build.VERSION.SDK_INT
        var action = item.action
        val downloaded = item.downloaded

        if (action == "disable" || (sdk < 26 && !downloaded && action == "uninstall")) {
            // prefer disable for old android or explicit disable
            action = "disable"
        }
        if (action == "hide" || (sdk <= 22 && !downloaded && action != "disable")) {
            // Android 5: pm hide
            undo.add(UndoEntry(pkg, item.name, "hide", listOf("pm unhide --user 0 $pkg"), true))
            val r = Shell.sh("pm hide --user 0 $pkg")
            val text = r.output
            return if (text.lowercase().contains("true") || text.lowercase().contains("hidden")) "hidden" to text
            else "failed" to text.ifBlank { "pm hide failed" }
        }

        if (action == "disable") {
            undo.add(UndoEntry(pkg, item.name, "disable", listOf("pm enable --user 0 $pkg"), true))
            val r = Shell.sh("pm disable-user --user 0 $pkg")
            val text = r.output
            if (("disabled" in text.lowercase() || r.ok) && isDisabled(pkg)) return "disabled" to text.ifBlank { "Disabled" }
            // fallback: try pm hide
            undo.add(UndoEntry(pkg, item.name, "hide", listOf("pm unhide --user 0 $pkg"), true))
            val h = Shell.sh("pm hide --user 0 $pkg")
            if (h.output.lowercase().contains("true")) return "hidden" to "Disable refused; hidden instead. ${h.output}"
            // fallback: mute/restrict for stores
            if (item.group == "App stores") {
                val (s, d) = applyMute(item, undo)
                if (s == "muted") return "muted" to "Disable refused ($text). $d"
            }
            val (s2, d2) = applyRestrict(item, undo)
            if (s2 == "restricted") return "restricted" to "Disable refused ($text). $d2"
            return "failed" to text.ifBlank { "pm disable-user failed" }
        }

        // uninstall (for user 0)
        val restorable = !downloaded
        val undoCmds = if (restorable) listOf("cmd package install-existing --user 0 $pkg") else emptyList()
        val note = if (downloaded) "Downloaded app: no system copy to restore. Reinstall from Play Store." else ""
        undo.add(UndoEntry(pkg, item.name, "uninstall", undoCmds, restorable, note))
        val r = Shell.sh("pm uninstall --user 0 $pkg")
        val text = r.output
        if (text.lowercase().contains("success")) {
            if (!isPresent(pkg)) return "removed" to (if (note.isNotEmpty()) note else text)
        }
        // Refusal ladder
        if (item.group == "App stores") {
            val (s, d) = applyMute(item, undo)
            if (s == "muted") return "muted" to "Removal refused ($text). Muted instead. $d"
        }
        if (sdk >= 23) {
            undo.add(UndoEntry(pkg, item.name, "disable", listOf("pm enable --user 0 $pkg"), true))
            val d = Shell.sh("pm disable-user --user 0 $pkg")
            if (("disabled" in d.output.lowercase() || d.ok) && isDisabled(pkg)) return "disabled" to "Removal refused ($text). Disabled instead."
        } else {
            val h = Shell.sh("pm hide --user 0 $pkg")
            if (h.output.lowercase().contains("true")) {
                undo.add(UndoEntry(pkg, item.name, "hide", listOf("pm unhide --user 0 $pkg"), true))
                return "hidden" to "Removal refused ($text). Hidden instead."
            }
        }
        val (s2, dd) = applyRestrict(item, undo)
        if (s2 == "restricted") return "restricted" to "Removal refused ($text). Restricted instead. $dd"
        return "failed" to text.ifBlank { "pm uninstall failed" }
    }

    fun undoLast(context: Context, onProgress: (String) -> Unit): String {
        val sessions = File(context.filesDir, "sessions").listFiles()?.sortedByDescending { it.name } ?: return "No session found."
        val dir = sessions.firstOrNull() ?: return "No session found."
        val f = File(dir, "undo.json")
        if (!f.exists()) return "No undo.json in latest session."
        val arr = JSONArray(f.readText())
        val results = StringBuilder()
        var ok = 0; var fail = 0; var skip = 0
        for (i in (arr.length() - 1) downTo 0) {
            val o = arr.getJSONObject(i)
            val name = o.optString("name", o.optString("pkg"))
            val restorable = o.optBoolean("restorable", true)
            val undoArr = o.optJSONArray("undo") ?: JSONArray()
            if (!restorable || undoArr.length() == 0) {
                skip++; results.appendLine("SKIP: $name (${o.optString("note")})"); onProgress("Skip: $name"); continue
            }
            var allOk = true
            for (j in 0 until undoArr.length()) {
                val cmd = undoArr.getString(j)
                onProgress("Undo: $name -> $cmd")
                val r = Shell.sh(cmd)
                val out = r.output.lowercase()
                if (!r.ok || listOf("failure","exception","error:","unknown command").any { it in out }) allOk = false
            }
            if (allOk) { ok++; results.appendLine("OK: $name") } else { fail++; results.appendLine("FAIL: $name") }
        }
        val summary = "Undo complete. restored=$ok failed=$fail skipped=$skip (session ${dir.name})\n$results"
        File(dir, "undo_result.txt").writeText(summary)
        return summary
    }
}
