package com.debloater.app

import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var summaryText: TextView
    private lateinit var logText: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var adapter: ItemAdapter

    private var plan: Catalog.Plan? = null
    private val selected = linkedSetOf<String>()
    private var busy = false

    private val permListener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == REQ_SHIZUKU) {
            runOnUiThread {
                if (result == PackageManager.PERMISSION_GRANTED) {
                    log("Shizuku permission granted.")
                    detectBackend()
                } else {
                    log("Shizuku permission denied.")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        summaryText = findViewById(R.id.summaryText)
        logText = findViewById(R.id.logText)
        recycler = findViewById(R.id.recycler)
        adapter = ItemAdapter(emptyList(), selected) { updateSummary() }
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        findViewById<Button>(R.id.btnDetect).setOnClickListener { detectBackend() }
        findViewById<Button>(R.id.btnShizuku).setOnClickListener { requestShizuku() }
        findViewById<Button>(R.id.btnScan).setOnClickListener { scan() }
        findViewById<Button>(R.id.btnRefreshUad).setOnClickListener { refreshUad() }
        findViewById<Button>(R.id.btnSelectSafe).setOnClickListener { selectSafe() }
        findViewById<Button>(R.id.btnClear).setOnClickListener { clearSelection() }
        findViewById<Button>(R.id.btnApply).setOnClickListener { confirmApply() }
        findViewById<Button>(R.id.btnUndo).setOnClickListener { confirmUndo() }

        try { Shizuku.addRequestPermissionResultListener(permListener) } catch (_: Throwable) {}

        // load UAD list (bundled/cache) off main thread
        lifecycleScope.launch(Dispatchers.IO) {
            val n = UadRepo.load(this@MainActivity)
            withContext(Dispatchers.Main) { log("UAD list: ${UadRepo.source} ($n entries).") }
        }
        detectBackend()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { Shizuku.removeRequestPermissionResultListener(permListener) } catch (_: Throwable) {}
    }

    private fun detectBackend() {
        lifecycleScope.launch {
            val backend = withContext(Dispatchers.IO) { Shell.detect() }
            val info = Shell.deviceInfo()
            val msg = "Backend: $backend | ${info["brand"]} ${info["model"]} Android ${info["android"]} (SDK ${info["sdk"]})"
            statusText.text = msg
            log(msg)
            if (backend == Backend.NONE) {
                log("No root and no Shizuku permission. Root your device, or install Shizuku and grant permission.")
            }
        }
    }

    private fun requestShizuku() {
        try {
            if (!Shizuku.pingBinder()) {
                log("Shizuku is not running. Install & start Shizuku, then try again.")
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                log("Shizuku already granted.")
                detectBackend()
            } else if (Shizuku.shouldShowRequestPermissionRationale()) {
                log("Shizuku permission was denied previously. Allow it from the Shizuku app.")
            } else {
                Shizuku.requestPermission(REQ_SHIZUKU)
                log("Requested Shizuku permission...")
            }
        } catch (t: Throwable) {
            log("Shizuku error: ${t.message}")
        }
    }

    private fun scan() {
        if (busy) return
        if (Shell.backend == Backend.NONE) { log("Detect a backend (root/Shizuku) first."); detectBackend(); return }
        busy = true
        log("Scanning installed packages...")
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val (pkgs, protected) = Engine.scan()
                    val p = Catalog.buildPlan(pkgs, UadRepo.entries, protected, android.os.Build.VERSION.SDK_INT)
                    p
                }
                plan = result
                selected.clear()
                // preselect level 1 items
                result.sections.flatMap { it.groups }.flatMap { it.items }.forEach { if (it.level == 1) selected.add(it.id) }
                adapter.submit(result.sections.flatMap { it.groups }.flatMap { it.items })
                val w = if (result.warnings.isNotEmpty()) "\nWarnings:\n- " + result.warnings.joinToString("\n- ") else ""
                summaryText.text = "Installed: ${result.counts["installed"]} | Candidates: ${result.counts["candidates"]} | Selected: ${selected.size}$w"
                log("Scan complete. Candidates: ${result.counts["candidates"]}. Review before applying.")
            } catch (t: Throwable) {
                log("Scan failed: ${t.message}")
            } finally {
                busy = false
            }
        }
    }

    private fun refreshUad() {
        if (busy) return
        busy = true
        log("Refreshing UAD-ng list from GitHub...")
        lifecycleScope.launch {
            val msg = withContext(Dispatchers.IO) { UadRepo.refreshFromNetwork(this@MainActivity) }
            log(msg)
            busy = false
        }
    }

    private fun selectSafe() {
        val p = plan ?: return
        selected.clear()
        p.sections.flatMap { it.groups }.flatMap { it.items }.forEach { if (it.level >= 1) selected.add(it.id) }
        adapter.notifyDataSetChanged()
        updateSummary()
    }

    private fun clearSelection() {
        selected.clear()
        adapter.notifyDataSetChanged()
        updateSummary()
    }

    private fun updateSummary() {
        val p = plan
        if (p != null) {
            summaryText.text = "Installed: ${p.counts["installed"]} | Candidates: ${p.counts["candidates"]} | Selected: ${selected.size}"
        }
    }

    private fun confirmApply() {
        val p = plan ?: run { log("Scan first."); return }
        if (selected.isEmpty()) { log("Nothing selected."); return }
        if (Shell.backend == Backend.NONE) { log("No backend."); return }
        val names = p.sections.flatMap { it.groups }.flatMap { it.items }.filter { it.id in selected }.take(12).joinToString("\n") { "• ${it.name} (${it.pkg})" }
        val more = (selected.size - 12).coerceAtLeast(0)
        val msg = "Apply ${selected.size} change(s)?\n\n$names${if (more>0) "\n… and $more more" else ""}\n\nAn undo file is saved before each change. Downloaded apps cannot be restored by undo."
        AlertDialog.Builder(this)
            .setTitle("Confirm changes")
            .setMessage(msg)
            .setPositiveButton("Apply") { _, _ -> apply() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun apply() {
        val p = plan ?: return
        if (busy) return
        busy = true
        log("Applying ${selected.size} selected item(s)...")
        lifecycleScope.launch {
            val summary = withContext(Dispatchers.IO) {
                Engine.apply(this@MainActivity, p, selected.toSet()) { msg ->
                    runOnUiThread { log(msg) }
                }
            }
            val counts = summary.counts.entries.joinToString(", ") { "${it.key}=${it.value}" }
            log("APPLY RESULT: $counts")
            log("Log/undo folder: ${summary.logFile}")
            log("Tip: reboot if needed. Use 'Undo last' to restore restorable changes.")
            busy = false
            // rescan to refresh state
            scan()
        }
    }

    private fun confirmUndo() {
        if (Shell.backend == Backend.NONE) { log("No backend."); return }
        AlertDialog.Builder(this)
            .setTitle("Undo last session")
            .setMessage("This runs the saved rollback commands from the latest session in reverse order. Downloaded apps cannot be restored automatically.")
            .setPositiveButton("Undo") { _, _ -> undo() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun undo() {
        if (busy) return
        busy = true
        log("Undoing last session...")
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                Engine.undoLast(this@MainActivity) { msg -> runOnUiThread { log(msg) } }
            }
            log(result)
            busy = false
            scan()
        }
    }

    private fun log(msg: String) {
        val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        val line = "[$ts] $msg"
        val current = logText.text.toString()
        val lines = (current.split("\n") + line).takeLast(250)
        logText.text = lines.joinToString("\n")
    }

    companion object {
        private const val REQ_SHIZUKU = 1001
    }
}
