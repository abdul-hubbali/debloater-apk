package com.debloater.app

/**
 * Safety rules and review-plan construction.
 * Ported from the desktop debloater's catalog.py (UAD-ng based, review-first).
 * Unknown packages are never offered. Protected packages are never offered.
 */
object Catalog {

    data class PkgInfo(val pkg: String, val path: String, val system: Boolean, val downloaded: Boolean, val disabled: Boolean)

    data class Item(
        val id: String,
        val pkg: String,
        val name: String,
        val summary: String,
        val why: String,
        val risk: String,    // safe | use | data
        val action: String,  // uninstall | disable | hide | mute | restrict | setting
        val level: Int,      // 0=not preselected, 1=preselected, 2=opt-in
        val group: String,
        val downloaded: Boolean,
        val restorable: Boolean,
        val refuse: Boolean = false
    )

    data class Plan(
        val sections: List<Section>,
        val warnings: List<String>,
        val done: List<String>,
        val counts: Map<String, Int>
    )
    data class Section(val key: String, val title: String, val note: String, val groups: List<Group>)
    data class Group(val title: String, val items: List<Item>)

    private val PROTECTED_EXACT = setOf(
        "com.android.vending","com.google.android.gms","com.google.android.gsf",
        "com.android.webview","com.google.android.webview","com.android.settings",
        "com.android.systemui","com.android.phone","com.android.server.telecom",
        "com.android.incallui","com.android.dialer","com.google.android.dialer",
        "com.android.mms","com.android.messaging","com.google.android.apps.messaging",
        "com.android.launcher3","com.google.android.apps.nexuslauncher",
        "com.samsung.android.app.launcher","com.miui.home","com.bbk.launcher2",
        "com.oppo.launcher","com.coloros.launcher","com.motorola.launcher3",
        "com.motorola.launcherconfig","com.android.camera","com.android.camera2",
        "com.google.android.GoogleCamera","com.android.gallery3d","com.android.keyguard",
        "com.google.android.setupwizard","com.android.provision",
        "com.android.packageinstaller","com.google.android.packageinstaller",
        "com.android.permissioncontroller","com.google.android.permissioncontroller",
        "com.android.shell","com.android.emergency",
        "com.android.cellbroadcastreceiver","com.android.cellbroadcastservice",
        "com.android.stk","com.android.bluetooth","com.android.nfc",
        "com.android.wifi.resources","com.android.wallpaper","com.android.wallpaperbackup",
        "com.android.wallpapercropper","com.google.android.apps.wallpaper",
        "com.android.providers.settings","com.android.providers.contacts",
        "com.android.providers.telephony","com.android.providers.media",
        "com.android.providers.downloads","com.android.providers.calendar",
        "com.android.providers.userdictionary","com.android.inputmethod.latin",
        "com.google.android.inputmethod.latin","com.samsung.android.honeyboard",
        "com.android.chrome","com.android.documentsui","com.android.contacts",
        "com.google.android.contacts","com.android.calllogbackup",
        "com.android.managedprovisioning","com.android.DeviceAsWebcam"
    )

    private val PROTECTED_PATTERNS = listOf(
        Regex("\\.(telephony|telecom|incallui|dialer|mms|messaging|contacts|sim|ims|cellbroadcast|emergency|sos|radio)(\\.|$)", RegexOption.IGNORE_CASE),
        Regex("(^|\\.)ims($|\\.)", RegexOption.IGNORE_CASE),
        Regex("updater|ota|fota", RegexOption.IGNORE_CASE),
        Regex("launcher|(^|\\.)home($|\\.)", RegexOption.IGNORE_CASE),
        Regex("keyguard|lockscreen|lock_screen", RegexOption.IGNORE_CASE),
        Regex("camera|gallery", RegexOption.IGNORE_CASE),
        Regex("fingerprint|biometric|faceunlock|face_unlock|iris", RegexOption.IGNORE_CASE),
        Regex("setupwizard|provision|managedprovisioning", RegexOption.IGNORE_CASE),
        Regex("vending|(^|\\.)gms($|\\.)|(^|\\.)gsf($|\\.)", RegexOption.IGNORE_CASE),
        Regex("webview|permissioncontroller|packageinstaller|mainline|adservices|ondevicepersonalization|federatedcompute", RegexOption.IGNORE_CASE),
        Regex("(^|\\.)knox($|\\.)|devicehealth|findmy|find_my", RegexOption.IGNORE_CASE),
        Regex("accessibility|(^|\\.)a11y($|\\.)", RegexOption.IGNORE_CASE),
        Regex("(^|\\.)print($|\\.)|printspooler", RegexOption.IGNORE_CASE),
        Regex("overlay|rro", RegexOption.IGNORE_CASE),
        Regex("(^|\\.)framework($|\\.)", RegexOption.IGNORE_CASE),
        Regex("settingsui|systemui|(^|\\.)shell($|\\.)", RegexOption.IGNORE_CASE),
        Regex("simapp|simtoolkit|(^|\\.)stk($|\\.)", RegexOption.IGNORE_CASE),
        Regex("(^|\\.)wallpaper($|\\.)", RegexOption.IGNORE_CASE),
        Regex("(^|\\.)bluetooth($|\\.)", RegexOption.IGNORE_CASE),
        Regex("(^|\\.)nfc($|\\.)", RegexOption.IGNORE_CASE),
        Regex("wifi.*(service|resource|framework)", RegexOption.IGNORE_CASE),
        Regex("calllog|call_log|callrecorder|call_recorder", RegexOption.IGNORE_CASE),
        Regex("(^|\\.)settings($|\\.)", RegexOption.IGNORE_CASE),
        Regex("providers\\.(settings|telephony|contacts|media|downloads|calendar)", RegexOption.IGNORE_CASE)
    )

    private val FEED_EXACT = mapOf(
        "com.samsung.android.dynamiclock" to "Samsung wallpaper services (Glance on Samsung)",
        "com.miui.msa.global" to "Xiaomi MSA advertising service",
        "com.miui.systemadsolution" to "Xiaomi system ad service",
        "com.heytap.pictorial" to "OPPO / realme lock-screen magazine",
        "com.vivo.magazine" to "vivo lock-screen magazine",
        "com.huawei.magazine" to "Huawei lock-screen magazine",
        "com.hihonor.magazine" to "Honor lock-screen magazine",
        "com.motorola.smartfeed" to "Moto Smart Feed",
        "com.transsion.magazineservice" to "Transsion lock-screen magazine",
        "com.transsion.magazineservice.hios" to "Transsion lock-screen magazine",
        "com.samsung.android.mapsagent" to "Samsung promotional content agent",
        "com.samsung.android.omcagent" to "Samsung promotional content agent",
        "com.samsung.android.stplatform" to "Samsung promotional content platform"
    )
    private val FEED_PREFIXES = listOf("com.glance.", "com.inmobi.", "com.taboola.", "com.aura.oobe.",
        "com.ironsource.appcloud.", "com.dti.", "com.transsion.magazineservice.", "com.samsung.android.dynamiclock", "com.transsnet.magazine")
    private val EXCLUDED_FEED_MATCHES = setOf("com.google.android.apps.magazines", "com.oplus.keyguard.clock.magazine")

    private val META_PREFIXES = listOf("com.facebook.", "com.meta.")
    private val SAMSUNG_PAY = setOf("com.samsung.android.spay", "com.samsung.android.spaymini")
    private val GALAXY_STORE = "com.sec.android.app.samsungapps"

    private data class StoreRule(val name: String, val mode: String, val why: String)
    private val STORES = mapOf(
        "com.sec.android.app.samsungapps" to StoreRule("Galaxy Store","mute","Samsung Pay needs Galaxy Store, so it is muted. (Disabled instead when Samsung Pay is not installed.)"),
        "com.heytap.market" to StoreRule("OPPO App Market","disable","Disabled for your user (not uninstalled). Google Play stays. Muted instead if ColorOS refuses."),
        "com.oppo.market" to StoreRule("OPPO App Market","disable","Disabled for your user (not uninstalled). Google Play stays."),
        "com.vivo.appstore" to StoreRule("V-Appstore","disable","Disabled for your user (not uninstalled). Google Play stays."),
        "com.bbk.appstore" to StoreRule("vivo App Store","disable","Disabled for your user (not uninstalled). Google Play stays."),
        "com.xiaomi.mipicks" to StoreRule("GetApps","uninstall","Xiaomi's second app store. Google Play stays."),
        "com.xiaomi.market" to StoreRule("GetApps","uninstall","Xiaomi's second app store. Google Play stays."),
        "com.huawei.appmarket" to StoreRule("AppGallery","uninstall","Huawei's app store."),
        "com.hihonor.appmarket" to StoreRule("Honor App Market","uninstall","Honor's app store."),
        "com.indus.appstore" to StoreRule("Indus Appstore","uninstall","A second app store. Google Play stays."),
        "com.indus.appstore.app" to StoreRule("Indus Appstore","uninstall","A second app store. Google Play stays."),
        "com.transsnet.store" to StoreRule("Palm Store","disable","Disabled for your user. Google Play stays."),
        "com.amazon.venezia" to StoreRule("Amazon Appstore","uninstall","A second app store."),
        "com.android.ld.appstore" to StoreRule("LD Gaming Appstore","uninstall","A second app store."),
        "com.lenovo.leos.appstore" to StoreRule("Lenovo App Center","uninstall","A second app store."),
        "com.meizu.mstore" to StoreRule("Meizu App Store","uninstall","A second app store."),
        "cn.nubia.neostore" to StoreRule("Nubia App Store","uninstall","A second app store."),
        "ru.vk.store" to StoreRule("RuStore","uninstall","A second app store."),
        "com.rogers.npd.appzone" to StoreRule("Rogers App Zone","uninstall","A second app store.")
    )

    private val PARTNER_EXACT = mapOf(
        "com.facebook.katana" to "Facebook", "com.facebook.appmanager" to "Facebook App Manager",
        "com.facebook.services" to "Facebook Services", "com.facebook.system" to "Facebook System",
        "com.instagram.android" to "Instagram", "com.facebook.orca" to "Messenger",
        "com.amazon.mShop.android.shopping" to "Amazon Shopping", "in.amazon.mShop.android.shopping" to "Amazon Shopping",
        "com.amazon.appmanager" to "Amazon App Manager", "com.amazon.avod.thirdpartyclient" to "Prime Video",
        "com.spotify.music" to "Spotify", "com.netflix.mediaclient" to "Netflix",
        "com.linkedin.android" to "LinkedIn", "com.snapchat.android" to "Snapchat",
        "com.openai.chatgpt" to "ChatGPT", "com.flipkart.android" to "Flipkart",
        "com.meesho.supply" to "Meesho", "com.myntra.android" to "Myntra",
        "com.dailyhunt" to "Dailyhunt", "com.josh" to "Josh", "com.sharechat.app" to "ShareChat",
        "com.moj" to "Moj", "com.eterno" to "Josh",
        "com.zhiliaoapp.musically" to "TikTok", "com.ss.android.ugc.trill" to "TikTok",
        "in.startv.hotstar" to "JioHotstar", "com.jiohotstar" to "JioHotstar",
        "com.mi.global.shop" to "Mi Store", "com.xiaomi.shop" to "Xiaomi Store",
        "com.motorola.brapps" to "Motorola App Box", "com.motorola.playautoinstallext" to "Play Auto Installs",
        "com.dti.motorola" to "Digital Turbine", "com.aura.oobe.motorola" to "AppCloud"
    )
    private val PARTNER_PREFIXES = listOf("com.facebook.", "com.instagram.", "com.amazon.mShop", "in.amazon.mShop",
        "com.dailyhunt.", "com.sharechat.", "com.moj.", "com.josh.", "com.zhiliaoapp.", "com.ss.android.ugc.",
        "com.gameloft.", "com.ea.game.", "com.rovio.", "com.king.", "com.zynga.", "com.supercell.", "com.playrix.",
        "com.outfit7.", "com.miniclip.", "com.katanlabs.", "com.oakever.", "com.aura.oobe.", "com.ironsource.appcloud.",
        "com.dti.", "com.taboola.", "com.glance.", "android.autoinstalls.config.", "com.transsion.magazineservice.",
        "com.motorola.brapps", "com.motorola.paks")

    private val EVERYDAY_EXACT = setOf(
        "com.google.android.apps.maps","com.google.android.apps.photos","com.google.android.youtube","com.google.android.gm",
        "com.google.android.calendar","com.google.android.apps.docs","com.google.android.apps.docs.editors.docs",
        "com.google.android.apps.nbu.files","com.google.android.apps.wellbeing","com.google.android.apps.bard",
        "com.google.android.contacts","com.google.android.apps.youtube.music","com.google.android.apps.recorder",
        "com.google.android.apps.translate","com.google.android.apps.tachyon","com.android.chrome","com.android.camera",
        "com.android.gallery3d","com.android.deskclock","com.android.calculator2","com.google.android.calculator",
        "com.android.documentsui","com.android.contacts","com.android.music","com.whatsapp","org.telegram.messenger",
        "org.thoughtcrime.securesms","com.viber.voip","com.discord","com.slack","com.microsoft.teams","com.zoom.us",
        "com.google.android.apps.walletnfcrel","com.google.android.apps.nbu.paisa.user","com.phonepe.app","net.one97.paytm",
        "com.google.android.apps.authenticator2","com.microsoft.authenticator","com.samsung.android.app.shealth",
        "com.google.android.apps.fitness","com.samsung.android.spay","com.samsung.android.samsungpass",
        "com.android.alarmclock","com.android.calendar","com.android.email","com.microsoft.office.outlook",
        "com.google.android.apps.tasks","com.google.android.keep","com.miui.notes","com.miui.calculator",
        "com.miui.weather2","com.miui.player","com.miui.gallery","com.miui.camera",
        "com.coloros.gallery3d","com.coloros.calculator","com.coloros.weather2","com.coloros.alarmclock",
        "com.coloros.note","com.coloros.filemanager","com.oplus.gallery","com.oplus.calculator","com.oplus.weather",
        "com.oplus.alarmclock","com.oplus.note","com.oplus.filemanager","com.vivo.gallery","com.vivo.calculator",
        "com.vivo.weather","com.vivo.alarmclock","com.vivo.notes","com.vivo.filemanager","com.bbk.calendar","com.vivo.email"
    )
    private val EVERYDAY_PATTERNS = listOf(
        Regex("(^|[._-])(whatsapp|telegram|signal|viber|discord|slack|teams|zoom|wechat|line)($|[._-])", RegexOption.IGNORE_CASE),
        Regex("(^|[._-])(bank|banking|upi|bhim|wallet|paytm|phonepe|gpay|googlepay|cred|navi|slice)($|[._-])", RegexOption.IGNORE_CASE),
        Regex("(aadhaar|digilocker|umang|sanchar|mparivahan|(^|[._-])gov($|[._-]))", RegexOption.IGNORE_CASE),
        Regex("(^|[._-])(step|health|fitness|fitbit|wear|watch|sleep|buds)($|[._-])", RegexOption.IGNORE_CASE),
        Regex("(^|[._-])(calculator|calendar|clock|alarm|note|notes|recorder|weather|gallery|camera|filemanager|file.manager|music)($|[._-])", RegexOption.IGNORE_CASE),
        Regex("(^|[._-])(authenticator|password|keepass|bitwarden|1password)($|[._-])", RegexOption.IGNORE_CASE)
    )

    private fun feedMatch(pkg: String): String? {
        if (pkg in EXCLUDED_FEED_MATCHES) return null
        FEED_EXACT[pkg]?.let { return it }
        val lower = pkg.lowercase()
        FEED_PREFIXES.forEach { if (lower.startsWith(it.lowercase())) return "Advertising or lock-screen feed package" }
        for ((token, label) in mapOf("glance" to "Glance lock-screen stories","pictorial" to "Lock-screen magazine","magazine" to "Lock-screen magazine")) {
            if (token in lower) return label
        }
        return null
    }

    fun isProtected(pkg: String, extraProtected: Set<String>): String? {
        if (pkg in extraProtected) return "a protected role on this phone"
        if (pkg in PROTECTED_EXACT) return "core Android/Google/OEM system component"
        if (PROTECTED_PATTERNS.any { it.containsMatchIn(pkg) }) return "a core phone feature or system component"
        return null
    }

    private fun isEveryday(pkg: String): Boolean =
        pkg in EVERYDAY_EXACT || EVERYDAY_PATTERNS.any { it.containsMatchIn(pkg) }

    private fun isPartner(pkg: String): Boolean =
        pkg in PARTNER_EXACT || PARTNER_PREFIXES.any { pkg.startsWith(it) }

    private fun nameFor(pkg: String, meta: UadEntry?): String {
        PARTNER_EXACT[pkg]?.let { return it }
        val desc = meta?.description ?: ""
        val m = Regex("(?m)^([A-Z][A-Za-z0-9+ ._-]{1,40})\\s+is\\s+").find(desc)
        if (m != null) return m.groupValues[1].trim()
        val tail = pkg.substringAfterLast('.')
        return tail.replace('_', ' ').replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    private fun summaryFor(meta: UadEntry?): String {
        val d = (meta?.description ?: "").replace(Regex("https?://\\S+"), "").replace(Regex("(?im)^\\s*note\\s*:.*$"), "").replace(Regex("\\s+"), " ").trim()
        if (d.isEmpty()) return "Preinstalled package."
        val s = Regex("^(.+?[.!?])(?:\\s|$)").find(d)?.groupValues?.get(1) ?: d
        return if (s.length > 140) s.take(139) + "…" else s
    }

    fun buildPlan(
        installed: Map<String, PkgInfo>,
        uad: Map<String, UadEntry>,
        extraProtected: Set<String>,
        sdk: Int
    ): Plan {
        val pkgs = installed.keys
        val downloaded = installed.filterValues { it.downloaded }.keys
        val disabled = installed.filterValues { it.disabled }.keys
        val googlePlay = "com.android.vending" in pkgs

        data class Sec(val key: String, val title: String, val note: String, val groups: MutableMap<String, MutableList<Item>> = linkedMapOf())
        val remove = Sec("remove", "Remove apps", "Tick what should be removed. Nothing changes until you press Apply.")
        val restrict = Sec("restrict", "Restrict apps", "These stay installed and open normally; they just cannot run in the background.")
        val settings = Sec("settings", "Settings", "Safe system settings (scanning).")
        val manual = Sec("manual", "Do these yourself", "These need a tap on the phone.")

        val counters = mutableMapOf("A" to 0, "F" to 0, "R" to 0, "D" to 0, "E" to 0, "P" to 0, "Y" to 0, "B" to 0, "S" to 0)
        fun nextId(prefix: String): String { val n = (counters[prefix] ?: 0) + 1; counters[prefix] = n; return "$prefix$n" }
        fun add(sec: Sec, group: String, item: Item) { sec.groups.getOrPut(group) { mutableListOf() }.add(item) }

        val warnings = mutableListOf<String>()
        val done = mutableListOf<String>()
        val candidates = mutableListOf<Item>()
        val candidatePkgs = mutableSetOf<String>()
        val skippedDep = mutableListOf<String>()

        fun makeItem(pkg: String, action: String, group: String, level: Int, risk: String, prefix: String,
                     name: String? = null, summary: String? = null, lose: String? = null, affects: String? = null,
                     meta: UadEntry? = null, refuse: Boolean = false): Item {
            val info = installed[pkg]
            val isDownloaded = info?.downloaded == true
            val n = name ?: nameFor(pkg, meta)
            val s = summary ?: summaryFor(meta)
            val l = lose ?: when (action) {
                "mute" -> "Notifications and background activity. The app stays installed and still opens."
                "restrict" -> "Background activity only. The app stays installed and opens normally."
                "uninstall" -> if (isDownloaded) "The app and its local data. Reinstall from Play Store if needed (undo cannot restore downloaded apps)."
                               else "The app for this user. The system copy stays and can be restored."
                "disable", "hide" -> "The app is switched off for this user. It can be re-enabled."
                else -> "See details."
            }
            var a = affects ?: ""
            if (a.isBlank() && meta != null) {
                val needed = meta.neededBy.filter { it in pkgs && it != pkg }.take(4)
                val deps = meta.dependencies.filter { it in pkgs && it != pkg }.take(4)
                val parts = mutableListOf<String>()
                if (needed.isNotEmpty()) parts.add("Needed by: ${needed.joinToString(", ")}")
                if (deps.isNotEmpty()) parts.add("Needs: ${deps.joinToString(", ")}")
                a = parts.joinToString(". ")
            }
            if (isDownloaded && action == "uninstall") a = (if (a.isBlank()) "" else "$a. ") + "Undo file cannot restore a downloaded-type app."
            if (a.isBlank()) a = "No other effect was found."
            val restorable = !(action == "uninstall" && isDownloaded)
            return Item(nextId(prefix), pkg, n, s, a + "\nLose: " + l, risk, action, level, group, isDownloaded, restorable, refuse)
        }

        for (pkg in pkgs.sorted()) {
            if (pkg in disabled) continue
            val meta = uad[pkg]
            val feed = feedMatch(pkg)
            val store = STORES[pkg]
            val reason = isProtected(pkg, extraProtected)
            if (reason != null && feed == null && store == null) { done.add("${nameFor(pkg, meta)} (protected: $reason)"); continue }
            if (meta != null && meta.removal == "Unsafe" && feed == null) { done.add("${nameFor(pkg, meta)} (UAD-ng: Unsafe)"); continue }
            val isMeta = META_PREFIXES.any { pkg.startsWith(it) }
            if (meta == null && feed == null && store == null && !isMeta && pkg !in PARTNER_EXACT) continue

            if (feed != null) {
                val action = if (sdk >= 26 || pkg in downloaded) "uninstall" else if (sdk <= 22) "hide" else "disable"
                val item = makeItem(pkg, action, "Lock-screen stories and ads", 1, "safe", "A",
                    name = FEED_EXACT[pkg] ?: nameFor(pkg, meta), summary = "Lock-screen stories, magazine or sponsored content.", meta = meta, refuse = true)
                add(remove, "Lock-screen stories and ads", item); candidates.add(item); candidatePkgs.add(pkg); continue
            }
            if (store != null) {
                var action = store.mode
                var lose: String? = null
                var why = store.why
                if (pkg == GALAXY_STORE) {
                    if (pkgs.intersect(SAMSUNG_PAY).isNotEmpty()) { action = "mute" }
                    else { action = "disable"; lose = "The store is switched off for this user. Google Play keeps working."; why = "Samsung Pay not installed, so Galaxy Store is disabled (not uninstalled). Re-enable from undo if needed." }
                }
                val item = makeItem(pkg, action, "App stores", 1, "safe", "A",
                    name = store.name, summary = "A second app store. ${if (action=="mute") "Muted." else if (action=="disable") "Disabled, not removed." else "Google Play stays."}",
                    lose = lose, affects = why, meta = meta, refuse = true)
                add(remove, "App stores", item); candidates.add(item); candidatePkgs.add(pkg); continue
            }
            if (isEveryday(pkg)) {
                val item = makeItem(pkg, "uninstall", "Apps you may use", 0, "use", "Y", meta = meta, refuse = true)
                add(remove, "Apps you may use", item); candidates.add(item); candidatePkgs.add(pkg); continue
            }
            if (isMeta) {
                val mine = pkg in downloaded
                val item = makeItem(pkg, "disable", "Facebook and Meta", if (mine) 0 else 1, if (mine) "use" else "safe",
                    if (mine) "F" else "A", summary = "Facebook or Meta app. Disabled, not uninstalled.",
                    lose = "Switched off for this user: won't open, run in background or notify. Data stays. Re-enable from undo.",
                    affects = if (mine) "You installed this one yourself, so it is not pre-selected." else null, meta = meta, refuse = true)
                add(remove, "Facebook and Meta", item); candidates.add(item); candidatePkgs.add(pkg); continue
            }
            if (isPartner(pkg)) {
                val item = makeItem(pkg, "uninstall", "Partner preloads", 0, "data", "P", meta = meta, refuse = true)
                add(remove, "Partner preloads", item); candidates.add(item); candidatePkgs.add(pkg); continue
            }
            if (meta != null && meta.removal == "Expert") {
                val item = makeItem(pkg, "disable", "Expert (disable only)", 0, "use", "E", meta = meta, refuse = true)
                add(remove, "Expert (disable only)", item); candidates.add(item); candidatePkgs.add(pkg); continue
            }
            if (pkg in downloaded) {
                val item = makeItem(pkg, "uninstall", "Apps you may use", 0, "data", "Y", meta = meta, refuse = true)
                add(remove, "Apps you may use", item); candidates.add(item); candidatePkgs.add(pkg); continue
            }
            if (meta != null && (meta.removal == "Advanced" || meta.removal == "Recommended")) {
                val level = if (meta.removal == "Recommended") 2 else 0
                val group = if (meta.removal == "Recommended") "Recommended" else "Advanced"
                val risk = if (meta.removal == "Recommended") "safe" else "use"
                val prefix = if (meta.removal == "Recommended") "R" else "D"
                val item = makeItem(pkg, "uninstall", group, level, risk, prefix, meta = meta)
                add(remove, group, item); candidates.add(item); candidatePkgs.add(pkg); continue
            }
            // Unknown/Pending: not offered
        }

        // dependency guard: drop candidates that a staying app depends on
        val staying = pkgs - candidatePkgs
        val toDrop = candidates.filter { item ->
            val meta = uad[item.pkg]
            val neededByStaying = meta?.neededBy?.filter { it in staying } ?: emptyList()
            if (neededByStaying.isNotEmpty()) { skippedDep.add("${item.name} (needed by ${neededByStaying.take(3).joinToString(", ")})"); true } else false
        }.toSet()
        if (toDrop.isNotEmpty()) {
            candidates.removeAll(toDrop); candidatePkgs.removeAll(toDrop.map { it.pkg }.toSet())
            for (g in remove.groups.values) g.removeAll(toDrop)
        }

        // restrict suggestions (downloaded rarely-used) - conservative: only offer a few known ad/partner-y types not already handled
        // (skip to keep safe/simple)

        // settings: background scanning
        for ((key, label, summary) in listOf(
            Triple("wifi_scan_always_enabled", "Background Wi-Fi scanning off", "Stops scanning for Wi-Fi while Wi-Fi is off."),
            Triple("ble_scan_always_enabled", "Background Bluetooth scanning off", "Stops Bluetooth scanning while Bluetooth is off.")
        )) {
            val r = Shell.sh("settings get global $key")
            val old = r.out.trim()
            if (old.isNotEmpty() && old != "0" && old != "null") {
                add(settings, "Background scanning", Item(nextId("S"), key, label, summary, "Lose: a small amount of location accuracy when radio is off.", "safe", "setting", 2, "Background scanning", false, true))
            }
        }

        // manual
        add(manual, "Manual", Item("M1", "manual:anim", "Remove animations", "Settings > Accessibility > Remove animations", "Makes the phone feel snappier.", "safe", "manual", 0, "Manual", false, false))
        add(manual, "Manual", Item("M2", "manual:dev", "Turn off USB debugging when done", "Settings > Developer options > turn off USB debugging", "Banking apps may refuse to open while Developer options is on.", "safe", "manual", 0, "Manual", false, false))

        if (uad.isEmpty()) warnings.add("UAD-ng list not loaded (no network?). Only built-in rules are shown. Tap 'Refresh list' when online.")
        if (!googlePlay) warnings.add("Google Play is not installed. Be careful removing the only app store.")
        if (sdk >= 34) warnings.add("On newer Android, some preinstalled apps may refuse to uninstall; the app will disable them instead (or report failure).")
        if (sdk in 23..25) warnings.add("Android 6-7: preinstalled apps are disabled (not uninstalled) so they can be restored.")
        if (sdk <= 22) warnings.add("Android 5: preinstalled apps are hidden/disabled where possible.")
        if (skippedDep.isNotEmpty()) warnings.add("Skipped (a staying app depends on them): ${skippedDep.take(5).joinToString("; ")}")

        fun secTo(s: Sec, order: List<String>): Section {
            val groups = mutableListOf<Group>()
            for (name in order) s.groups[name]?.let { if (it.isNotEmpty()) groups.add(Group(name, it.toList())) }
            for ((name, items) in s.groups) if (name !in order && items.isNotEmpty()) groups.add(Group(name, items.toList()))
            return Section(s.key, s.title, s.note, groups)
        }
        val removeOrder = listOf("Lock-screen stories and ads","Ad services and pop-ups","App stores","Facebook and Meta","Recommended","Advanced","Expert (disable only)","Partner preloads","Apps you may use")
        val sections = listOf(
            secTo(remove, removeOrder),
            secTo(restrict, listOf("Rarely used apps")),
            secTo(settings, listOf("Background scanning")),
            secTo(manual, listOf("Manual"))
        ).filter { it.groups.isNotEmpty() }

        val stats = mapOf(
            "installed" to pkgs.size,
            "candidates" to candidates.size,
            "protected" to done.size
        )
        return Plan(sections, warnings, done.take(60), stats)
    }
}
