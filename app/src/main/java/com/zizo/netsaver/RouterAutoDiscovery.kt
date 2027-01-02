package com.zizo.netsaver

import org.json.JSONArray
import org.json.JSONObject

/**
 * Automatic blocking discovery (replaces manual Learn Mode for blocking).
 *
 * The app reads the router's own DAL objects (lanhosts, paren_ctl,
 * macfilter, firewall) and builds a write ONLY from fields the router
 * actually returned:
 *  - an entry that identifies the target device (its MAC appears in a
 *    returned field value), and
 *  - a returned boolean field whose name clearly says blocking
 *    (contains "block"), e.g. a returned Block_Enable in paren_ctl.
 * The write body is minimal: identity fields copied verbatim from the
 * returned entry (Index* fields and the MAC field) plus the single
 * blocking field set to the requested state. Documented DAL behaviour:
 * PUT /cgi-bin/DAL?oid=<object>&sessionkey=..., an edit sends only the
 * changed fields, and every write returns a new sessionkey.
 *
 * No field name is invented. If no returned entry qualifies, blocking
 * stays locked with an explanation naming what each object returned.
 * Success is never claimed here; the caller re-reads lanhosts and
 * verifies with BlockingLogic.verify.
 */

data class AutoBlockPlan(
    val oid: String,
    /** Minimal JSON object body: identity fields + blocking field. */
    val bodyJson: String,
    val blockingField: String,
    val currentState: Boolean,
    val identityFields: List<String>
)

sealed class AutoDiscovery {
    data class Ready(val plan: AutoBlockPlan, val reportAr: String) : AutoDiscovery()
    data class Locked(val reasonAr: String, val reasonEn: String) : AutoDiscovery()
}

object AutoDiscoveryLogic {

    /** Objects read for discovery, in priority order. */
    // ui13: lanhosts is READ-ONLY on this firmware (PUT -> HTTP 403 on
    // Zizo's router, ui12 diagnostic). It is never a write target.
    // Writable blocking-field objects only:
    val OIDS = listOf("paren_ctl", "macfilter", "wifi_macfilter")
    /** Hard allowlist for DAL writes. lanhosts deliberately absent. */
    val WRITABLE_OIDS = setOf("firewall_acl", "static_dhcp", "firewall") + OIDS.toSet() +
        RouterWifiLogic.CANDIDATE_OIDS.toSet()

    /**
     * [objects] maps oid -> decrypted DAL response (only successfully
     * read objects). [readErrors] maps oid -> error text for objects
     * that could not be read; they are reported, never hidden.
     */
    fun discover(
        objects: Map<String, JSONObject>,
        readErrors: Map<String, String>,
        targetMac: String,
        blocked: Boolean
    ): AutoDiscovery {
        val target = BlockingLogic.normalizeMac(targetMac)
            ?: return AutoDiscovery.Locked(
                "الحظر مقفل: الجهاز المستهدف بلا MAC صالح.",
                "Blocking locked: target device has no valid MAC."
            )
        val notes = mutableListOf<String>()
        for (oid in OIDS) {
            readErrors[oid]?.let { notes.add("$oid: تعذّرت قراءته ($it)") }
            val root = objects[oid] ?: continue
            val entries = entriesIn(root)
            val matching = entries.filter { entry ->
                macFieldsOf(entry).any { BlockingLogic.normalizeMac(it.second) == target }
            }
            if (matching.isEmpty()) {
                notes.add("$oid: لا مدخل فيه MAC هذا الجهاز (${entries.size} مدخلًا مقروءًا)")
                continue
            }
            if (matching.size > 1) {
                notes.add("$oid: أكثر من مدخل لنفس MAC (${matching.size}) — غامض، لن يُستخدم")
                continue
            }
            val entry = matching[0]
            val blockFields = booleanBlockFields(entry)
            if (blockFields.isEmpty()) {
                notes.add(
                    "$oid: وُجد مدخل الجهاز لكن بلا حقل حظر منطقي راجع " +
                        "(الحقول: ${entry.keys().asSequence().take(12).joinToString()})"
                )
                continue
            }
            if (blockFields.size > 1) {
                notes.add("$oid: أكثر من حقل حظر منطقي (${blockFields.joinToString()}) — غامض، لن يُستخدم")
                continue
            }
            val field = blockFields[0]
            val identity = identityFields(entry, target)
            if (identity.isEmpty()) {
                notes.add("$oid: مدخل الجهاز بلا حقول هوية (Index/MAC) يمكن نسخها للكتابة")
                continue
            }
            val body = JSONObject()
            for ((k, v) in identity) body.put(k, v)
            body.put(field, blocked)
            val current = entry.optBoolean(field)
            return AutoDiscovery.Ready(
                AutoBlockPlan(
                    oid = oid,
                    bodyJson = body.toString(),
                    blockingField = field,
                    currentState = current,
                    identityFields = identity.map { it.first }
                ),
                reportAr = "اكتشاف تلقائي من $oid: حقل الحظر الراجع فعليًا هو $field " +
                    "(الحالة الحالية: ${if (current) "محجوب" else "غير محجوب"})، " +
                    "وحقول الهوية المنسوخة: ${identity.joinToString { it.first }}."
            )
        }
        val detail = notes.joinToString("؛ ")
        return AutoDiscovery.Locked(
            "الحظر مقفل: الاكتشاف التلقائي لم يجد في كائنات الراوتر مدخلًا واضحًا " +
                "لهذا الجهاز بحقل حظر راجع فعليًا، ولن تُخترع أسماء حقول. $detail",
            "Blocking locked: automatic discovery found no clear entry for this " +
                "device with an actually-returned blocking field in the router " +
                "objects, and no field names will be invented. $detail"
        )
    }

    /** All JSON objects anywhere in the response that look like entries. */
    internal fun entriesIn(root: JSONObject): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        fun walk(v: Any?) {
            when (v) {
                is JSONObject -> {
                    // An entry is an object with at least one scalar field.
                    val hasScalar = v.keys().asSequence().any { k ->
                        val x = v.opt(k)
                        x is String || x is Number || x is Boolean
                    }
                    if (hasScalar) out.add(v)
                    for (k in v.keys()) walk(v.opt(k))
                }
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
            }
        }
        walk(root)
        return out
    }

    /** (fieldName, value) pairs whose string value is a MAC address. */
    internal fun macFieldsOf(entry: JSONObject): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (k in entry.keys()) {
            val v = entry.opt(k)
            if (v is String && BlockingLogic.normalizeMac(v) != null) out.add(k to v)
        }
        return out
    }

    /** Returned boolean fields whose name clearly says blocking. */
    internal fun booleanBlockFields(entry: JSONObject): List<String> {
        val out = mutableListOf<String>()
        for (k in entry.keys()) {
            if (k.contains("block", ignoreCase = true) && entry.opt(k) is Boolean) {
                out.add(k)
            }
        }
        return out
    }

    /**
     * Identity fields copied verbatim: Index* fields and the field(s)
     * holding the target MAC. Nothing else is sent back.
     */
    internal fun identityFields(
        entry: JSONObject,
        targetMac: String
    ): List<Pair<String, Any>> {
        val out = mutableListOf<Pair<String, Any>>()
        for (k in entry.keys()) {
            val v = entry.opt(k) ?: continue
            val isIndex = k.startsWith("Index", ignoreCase = true) &&
                (v is Number || v is String)
            val isTargetMac = v is String &&
                BlockingLogic.normalizeMac(v) == targetMac
            if (isIndex || isTargetMac) out.add(k to v)
        }
        return out
    }
}

/**
 * Documented blocking route: a firewall_acl rule, Drop, LAN_TO_WAN,
 * source = the device IP (pinned by static DHCP), verified by
 * re-reading firewall_acl. Exact DAL field names are NOT published,
 * so they are derived from rules the router itself returns: the
 * action field is the one holding Drop/Accept/Reject, the direction
 * field holds a LAN/WAN value, the source field holds an IP/CIDR.
 * A new rule clones an existing entry's field set and changes only
 * name/source/action/direction/enable/order/index. With no existing
 * rule to learn field names from, no rule is invented.
 */
data class AclPlan(
    val bodyJson: String,
    val ruleName: String,
    val create: Boolean,
    val reportAr: String,
    val deleteIndex: Int? = null
)

object FirewallAclLogic {

    fun ruleNameFor(mac: String): String =
        "ZizoBlock" + (BlockingLogic.normalizeMac(mac)?.replace(":", "")?.takeLast(6) ?: "")

    private fun isIp(v: String): Boolean =
        v.substringBefore('/').matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))

    private fun fieldWithValue(e: JSONObject, values: Set<String>): String? =
        e.keys().asSequence().firstOrNull { k ->
            val v = e.opt(k)
            v is String && values.any { it.equals(v.trim(), true) }
        }

    private fun directionField(e: JSONObject): String? =
        e.keys().asSequence().firstOrNull { k ->
            val v = e.opt(k)
            v is String && v.contains("LAN", true) && v.contains("WAN", true)
        }

    private fun sourceField(e: JSONObject): String? =
        e.keys().asSequence().firstOrNull { k ->
            val v = e.opt(k)
            v is String && isIp(v) &&
                (k.contains("src", true) || k.contains("source", true))
        }

    private fun nameField(e: JSONObject): String? =
        e.keys().asSequence().firstOrNull { it.equals("Name", true) }

    private fun enableField(e: JSONObject): String? =
        e.keys().asSequence().firstOrNull { k ->
            (k.equals("Enable", true) || k.equals("Enabled", true) ||
                k.equals("Active", true)) && e.opt(k) is Boolean
        }

    /** Our existing rule for this device, if the router returns one. */
    fun ownRule(entries: List<JSONObject>, mac: String): JSONObject? =
        ownRules(entries, mac).firstOrNull()

    /** All our rules for this device (duplicates possible after retries). */
    fun ownRules(entries: List<JSONObject>, mac: String): List<JSONObject> {
        val name = ruleNameFor(mac)
        return entries.filter { e ->
            nameField(e)?.let { e.optString(it) == name } == true
        }
    }

    /** Index of a returned rule; firmware may return it as a string. */
    fun indexOf(e: JSONObject): Int? {
        val k = e.keys().asSequence()
            .firstOrNull { it.startsWith("Index", true) } ?: return null
        return when (val v = e.opt(k)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull()
            else -> null
        }
    }

    /**
     * Our rule actually dropping traffic: name is ours, action Drop,
     * direction LAN→WAN, not disabled. Source IP is NOT required to
     * match the device's current IP here — the rule name already
     * identifies the device, and ui15 verification failed on Zizo's
     * router after a ZCFG_SUCCESS write, leaving a live block the UI
     * could not see or undo.
     */
    fun isOwnDropRule(e: JSONObject, mac: String): Boolean {
        if (nameField(e)?.let { e.optString(it) } != ruleNameFor(mac)) return false
        val action = fieldWithValue(e, setOf("Drop", "Accept", "Reject"))
        val dir = directionField(e)
        val en = enableField(e)
        return action != null && e.optString(action).equals("Drop", true) &&
            dir != null && e.optString(dir).replace(" ", "_")
                .contains("LAN_TO_WAN", true) &&
            (en == null || e.optBoolean(en))
    }

    /**
     * ui16 state sync: lanhosts Internet_Blocking_Enable does not
     * reflect our firewall_acl rule, so a blocked device looked
     * unblocked and no unblock button was offered. Mark a device
     * blocked when the router's actual firewall_acl contains our
     * Drop rule for its MAC. Devices without our rule keep their
     * lanhosts state (Internet Blocking may still apply).
     */
    fun applyAclState(
        devices: List<LanDevice>,
        aclEntries: List<JSONObject>
    ): List<LanDevice> {
        val blockedSuffixes = aclEntries.mapNotNull { e ->
            val name = nameField(e)?.let { e.optString(it) } ?: return@mapNotNull null
            if (!name.startsWith("ZizoBlock")) return@mapNotNull null
            val action = fieldWithValue(e, setOf("Drop", "Accept", "Reject"))
            val en = enableField(e)
            if (action == null || !e.optString(action).equals("Drop", true) ||
                (en != null && !e.optBoolean(en))
            ) return@mapNotNull null
            name.removePrefix("ZizoBlock").uppercase()
        }.toSet()
        if (blockedSuffixes.isEmpty()) return devices
        return devices.map { d ->
            val suffix = BlockingLogic.normalizeMac(d.mac ?: "")
                ?.replace(":", "")?.takeLast(6)
            if (suffix != null && suffix in blockedSuffixes)
                d.copy(internetBlocked = true) else d
        }
    }

    fun isDropLanToWan(e: JSONObject, ip: String): Boolean {
        val action = fieldWithValue(e, setOf("Drop", "Accept", "Reject"))
        val dir = directionField(e)
        val src = sourceField(e)
        val en = enableField(e)
        return action != null && e.optString(action).equals("Drop", true) &&
            dir != null && e.optString(dir).replace(" ", "_")
                .contains("LAN_TO_WAN", true) &&
            src != null && e.optString(src).substringBefore('/') == ip &&
            (en == null || e.optBoolean(en))
    }

    /**
     * ui17 unblock fallback body: PUT edit sending ONLY the changed
     * field (documented DAL behaviour) — Enable=false when the router
     * returned a boolean enable field, else the returned action field
     * set to Accept. Identity is the returned Index field verbatim.
     * Null when neither field was returned (nothing invented).
     */
    fun neutralizeBody(e: JSONObject): String? {
        val idxKey = e.keys().asSequence()
            .firstOrNull { it.startsWith("Index", true) } ?: return null
        val body = JSONObject().put(idxKey, e.opt(idxKey))
        val en = enableField(e)
        if (en != null) return body.put(en, false).toString()
        val action = fieldWithValue(e, setOf("Drop", "Accept", "Reject"))
            ?: return null
        return body.put(action, "Accept").toString()
    }

    /** Reverse of [neutralizeBody]: Enable=true, else action=Drop. */
    fun reactivateBody(e: JSONObject): String? {
        val idxKey = e.keys().asSequence()
            .firstOrNull { it.startsWith("Index", true) } ?: return null
        val body = JSONObject().put(idxKey, e.opt(idxKey))
        val en = enableField(e)
        if (en != null) return body.put(en, true).toString()
        // ui18: rule returned without Enable was created disabled;
        // send documented Enable=true plus action Drop.
        body.put("Enable", true)
        val action = fieldWithValue(e, setOf("Drop", "Accept", "Reject"))
        if (action != null) body.put(action, "Drop")
        return body.toString()
    }

    /**
     * Builds the write for blocked/unblocked, or null with [notes]
     * explaining why (no template rule to derive field names from).
     */
    fun plan(
        entries: List<JSONObject>,
        mac: String,
        ip: String?,
        blocked: Boolean,
        notes: MutableList<String>
    ): AclPlan? {
        // ui16: our existing rule is handled FIRST — unblocking must
        // work even when the device currently has no IP (offline),
        // since deleting our rule needs only its name/Index.
        val own = ownRule(entries, mac)
        if (own == null && (ip.isNullOrBlank() || !isIp(ip))) {
            notes.add("firewall_acl: لا IP حالي للجهاز من الراوتر، فلا قاعدة على IP")
            return null
        }
        if (own != null) {
            if (blocked && isOwnDropRule(own, mac) && enableField(own) != null)
                return AclPlan("{}", ruleNameFor(mac), false,
                    "قاعدة الحظر الخاصة بنا موجودة أصلًا (${ruleNameFor(mac)}).")
            if (blocked) {
                // ui17: our rule exists but was neutralised (unblock
                // fallback when DELETE was refused) — re-arm it with a
                // PUT of only the changed field (documented DAL edit).
                val body = reactivateBody(own)
                if (body != null) return AclPlan(body, ruleNameFor(mac), false,
                    "ستُفعَّل قاعدة الحظر الخاصة بنا ${ruleNameFor(mac)} من جديد.")
                notes.add("firewall_acl: قاعدتنا موجودة لكن بلا حقل تفعيل/إجراء راجع لإعادة تفعيلها")
                return null
            }
            // ui16: unblock always DELETES our rule by its returned
            // Index (number or string) — toggling Enable left a rule
            // the UI state sync could misread, and Zizo could not
            // undo the block. Caller deletes every duplicate by name
            // and re-reads to verify none remain.
            val idx = indexOf(own)
            if (idx == null) {
                notes.add("firewall_acl: قاعدتنا ${ruleNameFor(mac)} بلا Index راجع لحذفها")
                return null
            }
            return AclPlan("{}", ruleNameFor(mac), false,
                "ستُحذف قاعدة الحظر الخاصة بنا ${ruleNameFor(mac)} (Index $idx).",
                deleteIndex = idx)
        }
        if (!blocked) {
            notes.add("firewall_acl: لا قاعدة حظر خاصة بنا لهذا الجهاز لفكها")
            return null
        }
        // Template: prefer an existing LAN_TO_WAN rule, else any rule
        // whose action/direction/source fields can be identified.
        val template = entries.firstOrNull { e ->
            directionField(e)?.let {
                e.optString(it).replace(" ", "_").contains("LAN_TO_WAN", true)
            } == true && fieldWithValue(e, setOf("Drop", "Accept", "Reject")) != null &&
                sourceField(e) != null
        } ?: entries.firstOrNull { e ->
            fieldWithValue(e, setOf("Drop", "Accept", "Reject")) != null &&
                directionField(e) != null && sourceField(e) != null
        }
        if (template == null) {
            // ui14: documented Ansible field names (VMG8825-tested).
            // ui15: Ansible to_dal_object always sends Index (null on
            // create) and Order (-1 default; unset Order breaks UI).
            val body = JSONObject()
                .put("Index", JSONObject.NULL).put("Order", 1)
                // ui18: Enable omitted -> rule created DISABLED on
                // Zizo router (ZCFG_SUCCESS but phone kept internet).
                // Manual/cfg: Enable turns ACL rule on. Order 1 first.
                .put("Enable", true)
                .put("Name", ruleNameFor(mac))
                .put("SourceIP", ip).put("SourceMask", "32")
                .put("DestIP", "0.0.0.0").put("DestMask", "0")
                .put("Direction", "LAN_TO_WAN")
                .put("IPVersion", "IPv4").put("Protocol", "ALL")
                .put("Target", "Drop")
            return AclPlan(body.toString(), ruleNameFor(mac), create = true,
                "قاعدة firewall_acl جديدة Drop LAN_TO_WAN على IP الجهاز $ip " +
                    "بالحقول الموثقة من Ansible (لا قاعدة قالب صالحة).")
        }
        val body = JSONObject(template.toString())
        val actionF = fieldWithValue(template, setOf("Drop", "Accept", "Reject"))!!
        val dirF = directionField(template)!!
        val srcF = sourceField(template)!!
        // Direction value style copied from template if it is LAN_TO_WAN,
        // otherwise the documented LAN_TO_WAN token.
        val dirValue = template.optString(dirF).takeIf {
            it.replace(" ", "_").contains("LAN_TO_WAN", true)
        } ?: "LAN_TO_WAN"
        body.put(actionF, "Drop")
        body.put(dirF, dirValue)
        val srcWasCidr = template.optString(srcF).contains('/')
        body.put(srcF, if (srcWasCidr) "$ip/32" else ip)
        nameField(template)?.let { body.put(it, ruleNameFor(mac)) }
        enableField(template)?.let { body.put(it, true) }
        // New index after the highest returned; order first so the
        // Drop is evaluated before later Accept rules.
        for (k in template.keys()) {
            val v = template.opt(k)
            if (v !is Number) continue
            when {
                k.startsWith("Index", true) -> {
                    val maxIdx = entries.mapNotNull {
                        (it.opt(k) as? Number)?.toInt()
                    }.maxOrNull() ?: v.toInt()
                    body.put(k, maxIdx + 1)
                }
                k.equals("Order", true) -> body.put(k, 1)
            }
        }
        // Destination: leave template's (Any) untouched.
        return AclPlan(
            body.toString(), ruleNameFor(mac), create = true,
            "قاعدة firewall_acl جديدة Drop LAN_TO_WAN على IP الجهاز $ip، " +
                "أسماء حقولها مشتقة من قاعدة راجعة من الراوتر " +
                "($actionF/$dirF/$srcF)."
        )
    }
}

/**
 * ui17 DAL delete, exactly as the Ansible collection (tested on
 * VMG8825-T50) actually deletes firewall_acl/static_dhcp/nat entries:
 * its config modules queue method="DELETE" with oid_index and NO data,
 * which send_dal_request turns into
 *   DELETE /cgi-bin/DAL?oid=<oid>&Index=<index>
 * with Content-Type application/json and the sessionkey either as
 * CSRFToken header (encrypted-payload firmware) or as ?sessionkey=
 * query param (older firmware) — never a body.
 *
 * ui15/16 instead used the collection's dal_delete helper, which
 * POSTs with no data; POST is DAL *create*, so Zizo's router answered
 * ZCFG_EMPTY_OBJECT and the rule stayed. (That helper is also broken
 * upstream: it omits send_dal_request's required data argument, and
 * no config module calls it.)
 *
 * Attempts, in order, each documented: DELETE with both sessionkey
 * forms (the form our successful create used), DELETE CSRFToken-only
 * (Ansible encrypted mode), DELETE query-only (Ansible old mode).
 * The caller re-reads between attempts: if the rule is already gone
 * no further attempt is sent, so a shifted Index can never delete a
 * different rule. Last resort is the PUT neutralize edit above.
 */
object DalDeleteLogic {

    data class Attempt(
        val label: String,
        val method: String,
        val querySessionKey: Boolean,
        val csrfHeader: Boolean
    )

    fun attempts(): List<Attempt> = listOf(
        Attempt("DELETE both", "DELETE", querySessionKey = true, csrfHeader = true),
        Attempt("DELETE csrf-only", "DELETE", querySessionKey = false, csrfHeader = true),
        Attempt("DELETE query-only", "DELETE", querySessionKey = true, csrfHeader = false)
    )

    /** Path only; caller appends the encoded sessionkey when required. */
    fun path(oid: String, index: Int): String =
        "/cgi-bin/DAL?oid=$oid&Index=$index"
}

/**
 * Static DHCP pinning so the ACL source IP stays the device's IP.
 * Field names derived from entries the router returns (MAC field by
 * value, IP field by value); a new entry clones an existing one.
 * No existing entry -> nothing invented, pinning reported unavailable.
 */
object StaticDhcpLogic {

    sealed class Result {
        object AlreadyPinned : Result()
        data class Create(val bodyJson: String) : Result()
        data class Unavailable(val noteAr: String) : Result()
    }

    fun plan(entries: List<JSONObject>, mac: String, ip: String): Result {
        val target = BlockingLogic.normalizeMac(mac)
            ?: return Result.Unavailable("DHCP ثابت: MAC غير صالح")
        for (e in entries) {
            val macs = AutoDiscoveryLogic.macFieldsOf(e)
            if (macs.any { BlockingLogic.normalizeMac(it.second) == target }) {
                val ips = e.keys().asSequence().mapNotNull { k ->
                    (e.opt(k) as? String)?.takeIf {
                        it.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))
                    }
                }.toList()
                return if (ip in ips) Result.AlreadyPinned
                else Result.Unavailable(
                    "DHCP ثابت: للجهاز حجز موجود بـIP مختلف (${ips.joinToString()})، لن يُغيَّر تلقائيًا"
                )
            }
        }
        val template = entries.firstOrNull { e ->
            AutoDiscoveryLogic.macFieldsOf(e).isNotEmpty() &&
                e.keys().asSequence().any { k ->
                    (e.opt(k) as? String)?.matches(
                        Regex("\\d{1,3}(\\.\\d{1,3}){3}")
                    ) == true
                }
        } ?: return Result.Unavailable(
            "DHCP ثابت غير متاح: لا حجز موجود يمكن اشتقاق أسماء الحقول منه، " +
                "فقد يتغير IP الجهاز وتحتاج القاعدة تحديثًا"
        )
        val body = JSONObject(template.toString())
        for ((k, _) in AutoDiscoveryLogic.macFieldsOf(template)) body.put(k, target)
        for (k in template.keys()) {
            val v = template.opt(k)
            if (v is String && v.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))) {
                body.put(k, ip)
            }
            if (v is Number && k.startsWith("Index", true)) {
                val maxIdx = entries.mapNotNull {
                    (it.opt(k) as? Number)?.toInt()
                }.maxOrNull() ?: v.toInt()
                body.put(k, maxIdx + 1)
            }
            if ((k.equals("Enable", true) || k.equals("Enabled", true)) &&
                v is Boolean
            ) body.put(k, true)
        }
        return Result.Create(body.toString())
    }
}
