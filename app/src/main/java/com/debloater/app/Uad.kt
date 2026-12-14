package com.debloater.app

import android.content.Context
import org.json.JSONObject

data class UadEntry(
    val id: String,
    val list: String,        // Recommended, Advanced, Expert, Unsafe, ...
    val description: String,
    val removal: String,     // Recommended, Advanced, Expert, Unsafe
    val dependencies: List<String> = emptyList(),
    val neededBy: List<String> = emptyList()
)

object UadRepo {
    @Volatile var entries: Map<String, UadEntry> = emptyMap()
        private set
    @Volatile var source: String = "none"
        private set

    fun load(context: Context): Int {
        // Load bundled list first.
        val bundled = readAsset(context, "uad_lists.json")
        if (bundled != null) {
            parse(bundled)
            source = "bundled"
        }
        // Try a fresh cached/remote copy in background-friendly way: caller may refresh.
        val cached = context.filesDir.resolve("uad_lists.json")
        if (cached.exists()) {
            try {
                val text = cached.readText()
                if (parse(text) > 1000) source = "cache"
            } catch (_: Throwable) {}
        }
        return entries.size
    }

    fun refreshFromNetwork(context: Context): String {
        return try {
            val url = java.net.URL(
                "https://raw.githubusercontent.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/main/resources/assets/uad_lists.json"
            )
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 15000; readTimeout = 30000
                setRequestProperty("User-Agent", "Debloater-Android/1.0")
            }
            conn.inputStream.bufferedReader().use { br ->
                val text = br.readText()
                val n = parse(text)
                if (n > 1000) {
                    context.filesDir.resolve("uad_lists.json").writeText(text)
                    source = "downloaded"
                    "Updated UAD-ng list ($n packages)."
                } else "Downloaded list looked invalid; kept previous."
            }
        } catch (t: Throwable) {
            "Could not refresh list (${t.message}). Using ${source} list (${entries.size})."
        }
    }

    private fun readAsset(context: Context, name: String): String? = try {
        context.assets.open(name).bufferedReader().use { it.readText() }
    } catch (_: Throwable) { null }

    private fun parse(text: String): Int {
        return try {
            val root = JSONObject(text)
            val map = HashMap<String, UadEntry>(root.length())
            val keys = root.keys()
            while (keys.hasNext()) {
                val pkg = keys.next()
                val o = root.optJSONObject(pkg) ?: continue
                map[pkg] = UadEntry(
                    id = pkg,
                    list = o.optString("list", ""),
                    description = o.optString("description", ""),
                    removal = o.optString("removal", ""),
                    dependencies = jsonStringList(o.opt("dependencies")),
                    neededBy = jsonStringList(o.opt("neededBy"))
                )
            }
            entries = map
            map.size
        } catch (_: Throwable) { 0 }
    }

    private fun jsonStringList(v: Any?): List<String> {
        if (v == null || v == JSONObject.NULL) return emptyList()
        if (v is org.json.JSONArray) {
            val out = ArrayList<String>(v.length())
            for (i in 0 until v.length()) {
                val s = v.optString(i, "")
                if (s.isNotBlank()) out.add(s)
            }
            return out
        }
        return emptyList()
    }
}
