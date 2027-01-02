package com.zizo.netsaver

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Client for the Zyxel VMG3625-T50B web API (stage 1: login + reads only).
 *
 * Protocol (per spec):
 *  1. GET  /getRSAPublickKey            -> RSAPublicKey PEM
 *  2. POST /UserLogin {content,key,iv}  -> encrypted response with sessionkey
 *  3. GET  /cgi-bin/DAL?oid=...&sessionkey=...
 *
 * Fixes applied: IV is exactly 16 bytes; sessionkey is sent with every
 * DAL read. Cookies are preserved. No credential, key or sessionkey is
 * ever logged. No writes to the router happen in this stage.
 *
 * All methods block; call from a background thread.
 */
class ZyxelClient(hostInput: String) {

    private val base: String = normalizeBase(hostInput)
    private val cookies = linkedMapOf<String, String>()

    private var aesKey: ByteArray? = null
    private var sessionKey: String? = null
    // Kept in memory only (never logged/persisted here) so an expired
    // session (HTTP 401, ui9 real-phone finding) can re-login once.
    private var username: String? = null
    private var password: String? = null

    val isLoggedIn: Boolean get() = sessionKey != null

    /** ui12 safe diagnostic trail: step names + HTTP codes only,
     *  never credentials, cookies, keys or sessionkey values. */
    val diagnostics = mutableListOf<String>()
    private fun diag(step: String) {
        diagnostics.add(step)
        if (diagnostics.size > 40) diagnostics.removeAt(0)
    }
    fun diagnosticReportAr(): String =
        "تشخيص آمن (بلا أسرار): " + diagnostics.joinToString(" ← ")

    /** Router base URL as entered by the user (for Learn Mode WebView). */
    val baseUrl: String get() = base

    @Synchronized fun login(usernameInput: String, passwordInput: String) {
        // 1) Router RSA public key.
        val keyResp = httpGet("$base/getRSAPublickKey")
        val pem = extractPublicKeyPem(keyResp)
            ?: throw ZyxelException("RSAPublicKey not found in router response")
        val publicKey = try {
            Crypto.parseRsaPublicKey(pem)
        } catch (e: Exception) {
            throw ZyxelException(
                "Could not parse router public key: " +
                    "${e.javaClass.simpleName}: ${e.message ?: ""}".trim(), e
            )
        }

        // 2) Fresh AES-256 key + exactly-16-byte IV.
        val key = Crypto.newAesKey()
        val iv = Crypto.newIv()

        // 3) Login payload, AES/CBC/PKCS5 encrypted.
        val loginJson = JSONObject()
            .put("Input_Account", usernameInput)
            .put("Input_Passwd", Crypto.b64(passwordInput.toByteArray(Charsets.UTF_8)))
            .put("RememberPassword", 0)
            .put("SHA512_password", false)
            .toString()
        val content = Crypto.b64(
            Crypto.aesCbcEncrypt(key, iv, loginJson.toByteArray(Charsets.UTF_8))
        )
        // AES key in base64 form, RSA/PKCS1 encrypted (known Zyxel protocol).
        val encryptedKey = Crypto.b64(
            Crypto.rsaEncrypt(publicKey, Crypto.b64(key).toByteArray(Charsets.UTF_8))
        )
        val body = JSONObject()
            .put("content", content)
            .put("key", encryptedKey)
            .put("iv", Crypto.b64(iv))
            .toString()

        val respText = httpPostJson("$base/UserLogin", body)
        val respJson = parseJson(respText, "login")
        val plain = decryptIfNeeded(respJson, key)
        val result = LanHostsParser.findString(plain, "result")
        if (result != null && result != "ZCFG_SUCCESS") {
            if (SessionRecoveryLogic.isBusyText(result)) {
                throw ZyxelException(SessionRecoveryLogic.BUSY_MESSAGE_AR)
            }
            throw ZyxelException("Login result: $result")
        }
        val sk = LanHostsParser.findString(plain, "sessionkey")
            ?: throw ZyxelException("sessionkey not found in login response")
        aesKey = key
        sessionKey = sk
        username = usernameInput
        password = passwordInput
    }

    /** Reads lanhosts and returns devices, connected first. */
    @Synchronized fun readLanHosts(): List<LanDevice> = withReloginOnce { readLanHostsOnce() }

    private fun readLanHostsOnce(): List<LanDevice> {
        val sk = sessionKey ?: throw ZyxelException("Not logged in")
        val key = aesKey ?: throw ZyxelException("Not logged in")
        val url = "$base/cgi-bin/DAL?oid=lanhosts&sessionkey=" +
            URLEncoder.encode(sk, "UTF-8")
        val respText = httpGet(url)
        val respJson = parseJson(respText, "lanhosts")
        val plain = adoptSessionKey(decryptIfNeeded(respJson, key))
        val devices = LanHostsParser.parse(plain)
        // ui16: sync blocked state from the router's actual
        // firewall_acl — our Drop rule does not change lanhosts
        // Internet_Blocking_Enable, so without this a blocked device
        // looked unblocked and no unblock button was offered.
        // Best-effort: if the ACL read fails, lanhosts state stands.
        return try {
            val acl = AutoDiscoveryLogic.entriesIn(readDalObjectOnce("firewall_acl"))
            FirewallAclLogic.applyAclState(devices, acl)
        } catch (e: Exception) {
            devices
        }
    }

    /** Reads cardpage_status (line / Wi-Fi / router info). */
    @Synchronized fun readCardPageStatus(): CardPageStatus =
        withReloginOnce { readCardPageStatusOnce() }

    private fun readCardPageStatusOnce(): CardPageStatus {
        val sk = sessionKey ?: throw ZyxelException("Not logged in")
        val key = aesKey ?: throw ZyxelException("Not logged in")
        val url = "$base/cgi-bin/DAL?oid=cardpage_status&sessionkey=" +
            URLEncoder.encode(sk, "UTF-8")
        val respText = httpGet(url)
        val respJson = parseJson(respText, "cardpage_status")
        val plain = adoptSessionKey(decryptIfNeeded(respJson, key))
        return CardPageParser.parse(plain)
    }

    /**
     * Stage 3: executes ONLY the user-approved Learn Mode template
     * (see BlockingLogic). No endpoint is invented here; the recorded
     * method/path/body are replayed with target-MAC, current-session
     * and blocking-state substitutions only. Caller MUST re-read
     * lanhosts and verify before claiming success.
     */
    @Synchronized fun executeApprovedBlock(
        template: ApprovedBlockTemplate,
        targetMac: String,
        blocked: Boolean
    ) = withReloginOnce { executeApprovedBlockOnce(template, targetMac, blocked) }

    private fun executeApprovedBlockOnce(
        template: ApprovedBlockTemplate,
        targetMac: String,
        blocked: Boolean
    ) {
        if (sessionKey == null) throw ZyxelException("Not logged in")
        val prepared = BlockingLogic.prepare(
            template, targetMac, blocked, sessionKey, base
        )
        http(prepared.url, prepared.method, prepared.body, prepared.contentType)
    }


    /** Reads one DAL object (decrypted). Throws on HTTP/result error. */
    @Synchronized fun readDalObject(oid: String): JSONObject =
        withReloginOnce { readDalObjectOnce(oid) }

    private fun readDalObjectOnce(oid: String): JSONObject {
        val sk = sessionKey ?: throw ZyxelException("Not logged in")
        val key = aesKey ?: throw ZyxelException("Not logged in")
        val url = "$base/cgi-bin/DAL?oid=$oid&sessionkey=" +
            URLEncoder.encode(sk, "UTF-8")
        val plain = adoptSessionKey(decryptIfNeeded(parseJson(httpGet(url), oid), key))
        val result = LanHostsParser.findString(plain, "result")
        if (result != null && result != "ZCFG_SUCCESS") {
            throw ZyxelException("$oid: $result")
        }
        return plain
    }

    /**
     * DAL write: PUT /cgi-bin/DAL?oid=...&sessionkey=... with only the
     * changed fields. This firmware encrypts DAL traffic, so the body
     * is sent as {content,iv} AES-CBC with the login key first; if the
     * router rejects that, the documented plain-JSON body is sent.
     * Both attempts carry the same idempotent desired state. A new
     * sessionkey in any response replaces the current one.
     */
    @Synchronized fun writeDalObject(oid: String, bodyJson: String, method: String = "PUT") {
        // ui13 hard guard: lanhosts is read-only (PUT 403); writes only
        // to firewall_acl/static_dhcp or a returned blocking-field oid.
        require(oid in AutoDiscoveryLogic.WRITABLE_OIDS) {
            "Refusing DAL write to non-writable oid: $oid"
        }
        withReloginOnce { writeDalObjectOnce(oid, bodyJson, method) }
    }

    private fun writeDalObjectOnce(oid: String, bodyJson: String, method: String = "PUT") {
        val key = aesKey ?: throw ZyxelException("Not logged in")
        if (sessionKey == null) throw ZyxelException("Not logged in")
        val iv = Crypto.newIv()
        val encrypted = JSONObject()
            .put("content", Crypto.b64(Crypto.aesCbcEncrypt(
                key, iv, bodyJson.toByteArray(Charsets.UTF_8))))
            .put("iv", Crypto.b64(iv))
            .put("key", "")
            .toString()
        // ui12: ONE encrypted attempt only. The old plain-JSON fallback
        // reused a possibly-rotated sessionkey and masked the real step.
        val url = "$base/cgi-bin/DAL?oid=$oid&sessionkey=" +
            URLEncoder.encode(sessionKey!!, "UTF-8")
        diag("write $oid (encrypted, json content-type)")
        // ui15: newer firmware (V5.50 build>=21, Ansible httpapi
        // detect_router_api_capabilities) requires sessionkey as
        // CSRFToken header on writes, not only query param. Send both.
        val resp = http(url, method, encrypted,
            "application/json; charset=UTF-8", csrfToken = sessionKey)
        val plain = adoptSessionKey(decryptIfNeeded(parseJson(resp, oid), key))
        val result = plain.optString("result")
            .ifEmpty { LanHostsParser.findString(plain, "result") ?: "" }
        diag("write $oid result=${result.ifEmpty { "none" }}")
        if (result.isNotEmpty() && result != "ZCFG_SUCCESS") {
            throw ZyxelException("$oid write result: $result. " + diagnosticReportAr())
        }
    }

    /**
     * ui17: real DAL delete (see DalDeleteLogic). [entry] is the rule
     * as the router returned it, for the PUT-neutralize fallback;
     * [stillPresent] re-reads the router and reports whether our rule
     * is still there — checked before every retry so a rule that
     * already disappeared (whatever the result code said) is never
     * re-deleted by a now-shifted Index.
     */
    @Synchronized fun deleteDalObject(
        oid: String, index: Int,
        entry: JSONObject? = null,
        stillPresent: (() -> Boolean)? = null
    ) {
        require(oid in AutoDiscoveryLogic.WRITABLE_OIDS)
        withReloginOnce {
            val key = aesKey ?: throw ZyxelException("Not logged in")
            val results = mutableListOf<String>()
            for ((n, attempt) in DalDeleteLogic.attempts().withIndex()) {
                if (n > 0 && stillPresent != null && !stillPresent()) {
                    diag("delete $oid index=$index verified gone by re-read")
                    return@withReloginOnce
                }
                val sk = sessionKey ?: throw ZyxelException("Not logged in")
                var url = base + DalDeleteLogic.path(oid, index)
                if (attempt.querySessionKey)
                    url += "&sessionkey=" + URLEncoder.encode(sk, "UTF-8")
                diag("delete $oid index=$index ${attempt.label}")
                try {
                    val resp = http(url, attempt.method, null,
                        "application/json",
                        csrfToken = if (attempt.csrfHeader) sk else null)
                    val plain = adoptSessionKey(
                        decryptIfNeeded(parseJson(resp, oid), key))
                    val result = plain.optString("result").ifEmpty {
                        LanHostsParser.findString(plain, "result") ?: ""
                    }
                    diag("delete $oid result=${result.ifEmpty { "none" }}")
                    if (result.isEmpty() || result == "ZCFG_SUCCESS")
                        return@withReloginOnce
                    results.add("${attempt.label}: $result")
                } catch (e: ZyxelException) {
                    if (e.httpCode == 401) throw e
                    results.add("${attempt.label}: ${e.message}")
                }
            }
            if (stillPresent != null && !stillPresent()) {
                diag("delete $oid index=$index verified gone by re-read")
                return@withReloginOnce
            }
            // Last resort, still documented: PUT edit of only the
            // changed field to neutralise our rule (Enable=false or
            // action=Accept, from fields the router returned).
            val body = entry?.let { FirewallAclLogic.neutralizeBody(it) }
            if (body != null) {
                diag("delete $oid fallback PUT neutralize")
                writeDalObject(oid, body, "PUT")
                return@withReloginOnce
            }
            throw ZyxelException(
                "$oid delete failed (${results.joinToString("; ")}). " +
                    diagnosticReportAr())
        }
    }

    data class AutoBlockOutcome(val reportAr: String, val verifiedByAcl: Boolean)

    /**
     * Automatic blocking without manual Learn Mode. Reads lanhosts,
     * paren_ctl, macfilter, firewall, firewall_acl and static_dhcp
     * from the router itself. Preferred route: firewall_acl Drop
     * LAN_TO_WAN on the device IP (pinned via static DHCP when field
     * names can be derived from existing reservations), verified by
     * re-reading firewall_acl. Fallback: toggle a blocking boolean
     * field actually returned for this device (paren_ctl/macfilter/
     * wifi_macfilter — never lanhosts, read-only); caller verifies.
     * Throws with the lock reason when nothing can be derived —
     * no field name is ever invented.
     */
    @Synchronized fun executeAutoBlock(mac: String, ip: String?, blocked: Boolean): AutoBlockOutcome {
        if (sessionKey == null) throw ZyxelException("Not logged in")
        val objects = mutableMapOf<String, JSONObject>()
        val errors = mutableMapOf<String, String>()
        for (oid in listOf("paren_ctl", "macfilter", "wifi_macfilter",
            "firewall_acl", "static_dhcp", "firewall")) {
            try {
                objects[oid] = readDalObject(oid)
            } catch (e: Exception) {
                errors[oid] = e.message ?: e.javaClass.simpleName
            }
        }
        val notes = mutableListOf<String>()
        // 1) firewall_acl route.
        val aclEntries = objects["firewall_acl"]
            ?.let { AutoDiscoveryLogic.entriesIn(it) } ?: emptyList()
        if (objects["firewall_acl"] == null) {
            notes.add("firewall_acl: تعذّرت قراءته (${errors["firewall_acl"] ?: "غير متاح"})")
        }
        val aclPlan = if (objects["firewall_acl"] != null)
            FirewallAclLogic.plan(aclEntries, mac, ip, blocked, notes) else null
        if (aclPlan != null && (ip != null || aclPlan.deleteIndex != null)) {
            var dhcpNote = ""
            if (blocked && ip != null) {
                val dhcpEntries = objects["static_dhcp"]
                    ?.let { AutoDiscoveryLogic.entriesIn(it) } ?: emptyList()
                when (val dhcp = StaticDhcpLogic.plan(dhcpEntries, mac, ip)) {
                    is StaticDhcpLogic.Result.AlreadyPinned ->
                        dhcpNote = " IP الجهاز مثبت بـDHCP ثابت أصلًا."
                    is StaticDhcpLogic.Result.Create -> {
                        try {
                            writeDalObject("static_dhcp", dhcp.bodyJson)
                            val after = AutoDiscoveryLogic.entriesIn(
                                readDalObject("static_dhcp"))
                            dhcpNote = if (StaticDhcpLogic.plan(after, mac, ip)
                                is StaticDhcpLogic.Result.AlreadyPinned)
                                " ثُبّت IP الجهاز بـDHCP ثابت وتأكد بإعادة القراءة."
                            else " تنبيه: كُتب حجز DHCP ثابت لكن إعادة القراءة لم تؤكده."
                        } catch (e: Exception) {
                            dhcpNote = " تنبيه: تعذّر تثبيت DHCP ثابت (${e.message})، فقد يتغير IP."
                        }
                    }
                    is StaticDhcpLogic.Result.Unavailable ->
                        dhcpNote = " تنبيه: ${dhcp.noteAr}."
                }
            }
            // ui18: ACL rules do nothing if firewall itself is off
            // (manual: IPv4/IPv6 Firewall enable + level). Read oid
            // firewall; enable only returned *_Enable fields that are
            // false, PUT only changed field, verify by re-read.
            var fwNote = ""
            if (blocked) {
                val fw = objects["firewall"]
                if (fw == null) fwNote = " تنبيه: تعذّرت قراءة حالة الفايروول العامة."
                else {
                    val entries = AutoDiscoveryLogic.entriesIn(fw)
                    val off = entries.flatMap { e -> e.keys().asSequence()
                        .filter { k -> k.contains("Enable", true) &&
                            e.opt(k) == false }.map { it } }.distinct()
                    val state = entries.flatMap { e -> e.keys().asSequence()
                        .filter { k -> k.contains("Enable", true) ||
                            k.contains("Level", true) }
                        .map { k -> "$k=${e.opt(k)}" } }.distinct()
                    fwNote = " حالة الفايروول: ${state.joinToString().ifEmpty{"غير متاح"}}."
                    for (f in off) try {
                        writeDalObject("firewall", JSONObject().put(f, true).toString())
                        fwNote += " فُعّل $f."
                    } catch (e: Exception) { fwNote += " تعذّر تفعيل $f (${e.message})." }
                }
            }
            try {
                if (!blocked && aclPlan.deleteIndex != null) {
                    // ui16: delete EVERY rule of ours for this device
                    // by name, re-reading after each delete (indexes
                    // may shift), until none remain — then verify.
                    var guard = 0
                    while (guard++ < 8) {
                        val entriesNow = AutoDiscoveryLogic.entriesIn(
                            readDalObject("firewall_acl"))
                        // ui17: only a still-dropping rule needs work;
                        // a neutralised leftover (PUT fallback) is
                        // already unblocked and must not loop.
                        val ownDrop = FirewallAclLogic.ownRules(entriesNow, mac)
                            .filter { FirewallAclLogic.isOwnDropRule(it, mac) }
                        if (ownDrop.isEmpty()) break
                        val idx = FirewallAclLogic.indexOf(ownDrop[0])
                            ?: throw ZyxelException(
                                "قاعدتنا ${FirewallAclLogic.ruleNameFor(mac)} " +
                                    "بلا Index راجع لحذفها")
                        deleteDalObject("firewall_acl", idx, ownDrop[0]) {
                            val now = AutoDiscoveryLogic.entriesIn(
                                readDalObject("firewall_acl"))
                            FirewallAclLogic.ownRules(now, mac).any {
                                FirewallAclLogic.indexOf(it) == idx &&
                                    FirewallAclLogic.isOwnDropRule(it, mac)
                            }
                        }
                    }
                } else if (aclPlan.bodyJson != "{}") {
                    writeDalObject("firewall_acl", aclPlan.bodyJson,
                        if (aclPlan.create) "POST" else "PUT")
                }
                val afterEntries = AutoDiscoveryLogic.entriesIn(
                    readDalObject("firewall_acl"))
                val own = FirewallAclLogic.ownRule(afterEntries, mac)
                val verified = if (blocked) {
                    own != null && FirewallAclLogic.isOwnDropRule(own, mac)
                } else {
                    // Deleted, or neutralised by the PUT fallback:
                    // either way no own Drop rule may remain.
                    FirewallAclLogic.ownRules(afterEntries, mac)
                        .none { FirewallAclLogic.isOwnDropRule(it, mac) }
                }
                if (verified) {
                    return AutoBlockOutcome(
                        aclPlan.reportAr + dhcpNote + fwNote +
                            " تأكدت القاعدة بإعادة قراءة firewall_acl.",
                        verifiedByAcl = true
                    )
                }
                notes.add("firewall_acl: كُتبت القاعدة لكن إعادة القراءة لم تؤكدها")
            } catch (e: Exception) {
                notes.add("firewall_acl: فشلت الكتابة (${e.message})")
            }
        }
        // 2) Returned blocking-field toggle (lanhosts etc.).
        when (val disc = AutoDiscoveryLogic.discover(objects, errors, mac, blocked)) {
            is AutoDiscovery.Ready -> {
                writeDalObject(disc.plan.oid, disc.plan.bodyJson)
                return AutoBlockOutcome(
                    disc.reportAr + " " + notes.joinToString("؛ "),
                    verifiedByAcl = false
                )
            }
            is AutoDiscovery.Locked -> throw ZyxelException(
                disc.reasonAr + " " + notes.joinToString("؛ ")
            )
        }
    }

    /**
     * Replays ONLY the user-approved recorded usage-counter GET (see
     * UsageLogic) and parses counters from the actual response.
     * Throws with an explicit message when the response carries no
     * parseable counters — success is never claimed without them.
     */
    fun readApprovedUsageCounters(
        template: ApprovedUsageTemplate
    ): List<CounterReading> = readApprovedUsage(template).first

    /**
     * Same approved replay, also returning per-device counters
     * (mac -> bytes) when the real response contains them. Empty map
     * means the router did not provide per-device counters.
     */
    fun readApprovedUsage(
        template: ApprovedUsageTemplate
    ): Pair<List<CounterReading>, Map<String, Long>> =
        withReloginOnce { readApprovedUsageOnce(template) }

    private fun readApprovedUsageOnce(
        template: ApprovedUsageTemplate
    ): Pair<List<CounterReading>, Map<String, Long>> {
        val key = aesKey ?: throw ZyxelException("Not logged in")
        if (sessionKey == null) throw ZyxelException("Not logged in")
        val url = UsageLogic.prepareUrl(template, sessionKey, base)
        val respText = httpGet(url)
        val plainText = try {
            adoptSessionKey(decryptIfNeeded(parseJson(respText, "usage counters"), key)).toString()
        } catch (e: ZyxelException) {
            respText
        }
        val counters = UsageLogic.countersIn(plainText)
        if (counters.isEmpty()) throw ZyxelException(
            "رد الراوتر لا يحتوي عدّادات بايتات/حزم قابلة للقراءة. الاستهلاك غير متاح من هذا الطلب."
        )
        return counters to QuotaLogic.perDeviceCountersIn(plainText)
    }

    /**
     * Executes ONLY the user-approved recorded QoS/rate-limit request
     * (see QosLogic) and returns the router response text. Caller
     * MUST verify the response echoes the requested rate before
     * claiming success.
     */
    fun executeApprovedQos(
        template: ApprovedQosTemplate,
        targetMac: String,
        mbps: Double
    ): String = withReloginOnce {
        executeApprovedQosOnce(template, targetMac, mbps)
    }

    private fun executeApprovedQosOnce(
        template: ApprovedQosTemplate,
        targetMac: String,
        mbps: Double
    ): String {
        if (sessionKey == null) throw ZyxelException("Not logged in")
        val prepared = QosLogic.prepare(
            template, targetMac, mbps, sessionKey, base
        )
        return http(prepared.url, prepared.method, prepared.body, prepared.contentType)
    }

    /**
     * Best-effort decrypt of a Learn Mode recorded response using the
     * app login session AES key (DAL responses are {content,iv}).
     * Returns null when not logged in or decryption fails — the
     * recorded snippet then stays encrypted and cannot be approved
     * as a counter request. Never logs key or plaintext secrets;
     * caller redacts before storing.
     */
    fun decryptRecordedResponse(text: String): String? {
        val key = aesKey ?: return null
        return try {
            val json = JSONObject(text.trim())
            if (json.optString("content").isEmpty() ||
                json.optString("iv").isEmpty()) null
            else decryptIfNeeded(json, key).toString()
        } catch (e: Exception) {
            null
        }
    }

    /** Reads candidate Wi-Fi DAL objects; returns networks + per-oid errors. */
    @Synchronized fun readWifiNetworks(): Pair<List<WifiNet>, Map<String, String>> {
        val objects = mutableMapOf<String, JSONObject>()
        val errors = mutableMapOf<String, String>()
        for (oid in RouterWifiLogic.CANDIDATE_OIDS) {
            try { objects[oid] = readDalObject(oid) }
            catch (e: Exception) { errors[oid] = e.message ?: "غير متاح" }
        }
        return RouterWifiLogic.discover(objects) to errors
    }

    /**
     * Changes a returned network's password and/or enable state, then
     * re-reads and verifies. Report is honest: confirmed, masked-password
     * limit, or failed with reason. Never claims unverified success.
     */
    @Synchronized fun executeWifiChange(net: WifiNet, newPassword: String?,
                          enabled: Boolean?): String {
        val body = RouterWifiLogic.changeBody(net, newPassword, enabled)
            ?: return "❌ مقفل: الراوتر ما رجّعش حقل ${if (newPassword != null) "كلمة سر" else "تشغيل"} لشبكة ${net.ssid}، فمش هخترع اسم حقل."
        writeDalObject(net.oid, body, "PUT")
        val objects = mutableMapOf<String, JSONObject>()
        try { objects[net.oid] = readDalObject(net.oid) } catch (e: Exception) {
            return "⚠️ الكتابة اتبعتت لكن إعادة القراءة فشلت (${e.message})، فالنتيجة غير مؤكدة."
        }
        val after = RouterWifiLogic.discover(objects)
        val rb = RouterWifiLogic.passwordValue(objects, net)
        return when (val v = RouterWifiLogic.verify(after, net, newPassword, enabled, rb)) {
            is RouterWifiLogic.Verify.Confirmed ->
                "✅ اتأكد بإعادة القراءة: شبكة ${net.ssid}" +
                    (if (newPassword != null) " كلمة سرها اتغيرت" else "") +
                    (if (enabled != null) " وبقت ${if (enabled) "شغالة" else "واقفة"}" else "") + "."
            is RouterWifiLogic.Verify.MaskedPassword ->
                "✅ الكتابة نجحت والشبكة ${net.ssid} ظاهرة في إعادة القراءة، " +
                    "بس الراوتر بيخفي كلمة السر في القراءة فمش قادر أقرأها للتأكيد حرفيًا. جرّب الاتصال بالكلمة الجديدة."
            is RouterWifiLogic.Verify.Failed ->
                "❌ ما اتأكدش: ${v.reasonAr}. ما تعتبرش التغيير تم."
        }
    }

    fun logout() {
        sessionKey = null
        aesKey = null
        username = null
        password = null
        cookies.clear()
    }

    /**
     * ui10: the router session can expire between login and a later
     * action (block attempt returned HTTP 401 on Zizo's phone).
     * On 401, re-login automatically with the in-memory credentials
     * and retry the operation exactly once. Writes retried this way
     * carry the same idempotent desired state and are still verified
     * by re-reading before any success is claimed. If re-login or
     * the retry is still rejected, a clear Arabic session-busy
     * message is shown instead of a raw HTTP 401.
     */
    private fun <T> withReloginOnce(block: () -> T): T {
        val user = username
        val pass = password
        if (user == null || pass == null) return block()
        return try { SessionRecoveryLogic.retryOnceOn401(
            relogin = {
                // Keep cookies: they identify OUR session to the router;
                // clearing them made re-login look like a second admin.
                sessionKey = null
                aesKey = null
                login(user, pass)
            },
            block = block
        ) } catch (e: ZyxelException) {
            throw ZyxelException((e.message ?: "") + " " + diagnosticReportAr(), e, e.httpCode)
        }
    }

    // ---- helpers -------------------------------------------------------

    /** ui11: every DAL response may rotate sessionkey; adopt it so the
     *  next request (especially the block write) uses the live key of
     *  the SAME session instead of a stale one -> 401 -> doomed re-login
     *  while our own session still holds the single admin slot. */
    private fun adoptSessionKey(plain: JSONObject): JSONObject {
        // Only a TOP-LEVEL sessionkey rotates ours; a nested field with
        // the same name inside Object data must never replace it (ui12).
        plain.optString("sessionkey").takeIf { it.isNotBlank() }
            ?.let { if (it != sessionKey) diag("sessionkey-rotated"); sessionKey = it }
        return plain
    }

    private fun decryptIfNeeded(json: JSONObject, key: ByteArray): JSONObject {
        val content = json.optString("content", "")
        val ivB64 = json.optString("iv", "")
        if (content.isEmpty() || ivB64.isEmpty()) return json
        val plainBytes = try {
            Crypto.aesCbcDecrypt(key, Crypto.unb64(ivB64), Crypto.unb64(content))
        } catch (e: Exception) {
            throw ZyxelException("Could not decrypt router response", e)
        }
        return parseJson(String(plainBytes, Charsets.UTF_8), "decrypted response")
    }

    fun extractPublicKeyPem(text: String): String? {
        val trimmed = text.trim()
        // Router returns JSON {"RSAPublicKey": "-----BEGIN..."}; parse JSON
        // first, otherwise the PEM markers inside the JSON string would
        // make the whole JSON body look like a raw PEM (emulator-found bug).
        val json = try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            null
        }
        if (json != null) {
            LanHostsParser.findString(json, "RSAPublicKey")?.let { return it }
        }
        if (trimmed.contains("BEGIN") && trimmed.contains("PUBLIC KEY")) return trimmed
        return null
    }

    private fun parseJson(text: String, what: String): JSONObject {
        return try {
            JSONObject(text.trim())
        } catch (e: Exception) {
            throw ZyxelException("Invalid JSON in $what response", e)
        }
    }

    private fun httpGet(url: String): String = http(url, "GET", null)

    private fun httpPostJson(url: String, body: String): String = http(url, "POST", body)

    private fun http(
        url: String, method: String, body: String?,
        contentType: String? = null, csrfToken: String? = null
    ): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept", "application/json, text/javascript, */*; q=0.01")
            conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
            conn.setRequestProperty("Origin", base)
            conn.setRequestProperty("Referer", "$base/")
            conn.setRequestProperty("If-Modified-Since", "Thu, 01 Jun 1970 00:00:00 GMT")
            if (csrfToken != null) conn.setRequestProperty("CSRFToken", csrfToken)
            if (cookies.isNotEmpty()) {
                conn.setRequestProperty(
                    "Cookie",
                    cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                )
            }
            // Ansible send_request always sets Content-Type:
            // application/json, including bodyless DELETE (ui17).
            if (contentType != null)
                conn.setRequestProperty("Content-Type", contentType)
            if (body != null) {
                conn.doOutput = true
                if (contentType == null)
                    conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            diag("$method ${url.substringBefore('?').substringAfter(base)} -> HTTP $code, cookies=${cookies.size}")
            captureCookies(conn)
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
            } ?: ""
            if (code !in 200..299) {
                // v21: a raw "HTTP 401 from router" told Zizo nothing.
                // 401 = the single admin session is expired/held; say
                // that in Arabic (httpCode kept so auto re-login fires).
                if (code == 401 || SessionRecoveryLogic.isBusyText(text)) {
                    throw ZyxelException(
                        SessionRecoveryLogic.BUSY_MESSAGE_AR, httpCode = code
                    )
                }
                throw ZyxelException("الراوتر رد بخطأ $code، ما اتنفذش أي تغيير.",
                    httpCode = code)
            }
            return text
        } catch (e: ZyxelException) {
            throw e
        } catch (e: Exception) {
            throw ZyxelException(
                "Network error: ${e.javaClass.simpleName}: ${e.message ?: ""}".trim(),
                e
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun captureCookies(conn: HttpURLConnection) {
        val headers = conn.headerFields ?: return
        for ((name, values) in headers) {
            if (name != null && name.equals("Set-Cookie", ignoreCase = true)) {
                for (v in values) {
                    val pair = v.substringBefore(';')
                    val idx = pair.indexOf('=')
                    if (idx > 0) {
                        cookies[pair.substring(0, idx).trim()] =
                            pair.substring(idx + 1).trim()
                    }
                }
            }
        }
    }

    companion object {
        fun normalizeBase(hostInput: String): String {
            var h = hostInput.trim().trimEnd('/')
            if (h.isEmpty()) throw ZyxelException("Router address is empty")
            if (!h.startsWith("http://", true) && !h.startsWith("https://", true)) {
                h = "http://$h"
            }
            return h
        }
    }
}

/**
 * Pure session-recovery logic (ui10), unit-tested without a router.
 * The router allows one admin session; when it expires or is held
 * elsewhere it answers HTTP 401 / "already in use".
 */
object SessionRecoveryLogic {
    const val BUSY_MESSAGE_AR =
        "جلسة الراوتر انتهت ولم يتم تنفيذ أي تغيير. استنى دقيقة وحاول تاني، " +
            "ولو فيه صفحة راوتر مفتوحة في متصفح تاني اقفلها."

    fun isBusyText(text: String?): Boolean =
        LearnSessionLogic.isAlreadyInUse(text) ||
            (text?.lowercase()?.contains("session") == true &&
                (text.lowercase().contains("busy") ||
                    text.lowercase().contains("expired") ||
                    text.lowercase().contains("timeout")))

    fun isUnauthorized(e: Throwable): Boolean =
        e is ZyxelException && e.httpCode == 401

    /**
     * Runs [block]; on HTTP 401 re-logins via [relogin] and retries
     * [block] exactly once. A second 401, or a re-login rejected as
     * busy/401, becomes [BUSY_MESSAGE_AR]. Other errors pass through.
     */
    fun <T> retryOnceOn401(relogin: () -> Unit, block: () -> T): T {
        try {
            return block()
        } catch (e: ZyxelException) {
            if (!isUnauthorized(e)) throw e
        }
        try {
            relogin()
        } catch (e: Exception) {
            if (isUnauthorized(e) || isBusyText(e.message)) {
                throw ZyxelException(BUSY_MESSAGE_AR, e)
            }
            throw e
        }
        try {
            return block()
        } catch (e: ZyxelException) {
            if (isUnauthorized(e)) throw ZyxelException(BUSY_MESSAGE_AR, e)
            throw e
        }
    }
}

/** Pure decisions for the shared router session (v21), unit-tested. */
object RouterSessionLogic {
    /** Login only when there is no live session for the same account.
     *  A fresh client per action (new cookies) looked like a SECOND
     *  admin to the single-session router -> HTTP 401 on Zizo's phone,
     *  because local logout never releases the server session. */
    fun shouldLogin(hasClient: Boolean, sameAccount: Boolean,
                    loggedIn: Boolean): Boolean =
        !hasClient || !sameAccount || !loggedIn

    /** A busy/401 login is retried once after a short wait: the old
     *  session may be expiring. Anything else is a real failure. */
    fun shouldRetryLogin(e: Throwable, attempt: Int): Boolean =
        attempt == 0 && (SessionRecoveryLogic.isUnauthorized(e) ||
            SessionRecoveryLogic.isBusyText(e.message))
}

/**
 * ONE shared router session for the whole app (v21). Connect, refresh,
 * block and Wi-Fi password change all reuse the same client, cookies
 * and sessionkey; login happens once. Operations are serialized so
 * two taps can never race the single admin session. The session is
 * deliberately NOT dropped after each operation: there is no
 * documented server logout, and dropping it locally while the router
 * still holds it is exactly what produced HTTP 401.
 */
object RouterSession {
    private val lock = Any()
    private var client: ZyxelClient? = null
    private var accountKey: String? = null

    /** Shared logged-in client; login once, reuse everywhere. */
    fun acquire(host: String, username: String, password: String): ZyxelClient =
        withSession(host, username, password) { it }

    fun <T> withSession(host: String, username: String, password: String,
                        block: (ZyxelClient) -> T): T = synchronized(lock) {
        val key = host.trim().lowercase() + "|" + username.trim()
        val existing = client
        val c = if (existing != null && accountKey == key) existing
            else ZyxelClient(host).also { client = it; accountKey = key }
        if (RouterSessionLogic.shouldLogin(existing != null,
                accountKey == key, c.isLoggedIn)) {
            loginWithRetry(c, username, password)
        }
        try {
            block(c)
        } catch (e: ZyxelException) {
            // Session died mid-operation and auto re-login inside the
            // client already failed once: surface the Arabic reason,
            // and forget the dead session so the next tap logs in fresh.
            if (SessionRecoveryLogic.isUnauthorized(e) ||
                SessionRecoveryLogic.isBusyText(e.message)) {
                client = null; accountKey = null
                throw ZyxelException(SessionRecoveryLogic.BUSY_MESSAGE_AR, e, 401)
            }
            throw e
        }
    }

    private fun loginWithRetry(c: ZyxelClient, user: String, pass: String) {
        var attempt = 0
        while (true) {
            try { c.login(user, pass); return }
            catch (e: Exception) {
                if (!RouterSessionLogic.shouldRetryLogin(e, attempt)) {
                    if (SessionRecoveryLogic.isUnauthorized(e) ||
                        SessionRecoveryLogic.isBusyText(e.message))
                        throw ZyxelException(
                            SessionRecoveryLogic.BUSY_MESSAGE_AR, e, 401)
                    throw e
                }
                attempt++
                try { Thread.sleep(3000) } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt(); throw e
                }
            }
        }
    }

    /** Explicit user disconnect / credential change only. */
    fun reset() = synchronized(lock) { client = null; accountKey = null }
}
