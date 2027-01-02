package com.zizo.netsaver

import org.junit.Assert.*
import org.junit.Test

class PacketTest {
    private val src = byteArrayOf(10, 7, 0, 2)
    private val dst = byteArrayOf(8, 8, 8, 8)

    @Test fun ipChecksumValidates() {
        val pkt = buildPacket(src, dst, 17, udpSegment(1234, 53, byteArrayOf(1, 2, 3), src, dst))
        assertEquals(0, checksum(pkt, 0, 20))
        assertEquals(17, pkt[9].toInt())
        assertEquals(pkt.size, u16(pkt, 2))
    }

    @Test fun udpChecksumValidates() {
        val seg = udpSegment(1234, 53, "hello".toByteArray(), src, dst)
        assertEquals(0, checksum(seg, 0, seg.size, pseudo(src, dst, 17, seg.size)))
    }

    @Test fun tcpChecksumValidates() {
        val seg = tcpSegment(443, 5000, 1000, 2000, 0x18, "data".toByteArray(), dst, src)
        assertEquals(0, checksum(seg, 0, seg.size, pseudo(dst, src, 6, seg.size)))
        assertEquals(1000L, u32(seg, 4))
        assertEquals(2000L, u32(seg, 8))
    }

}

class PrefsLogicTest {
    @org.junit.Test fun scheduleWrapsMidnight() {
        org.junit.Assert.assertTrue(Prefs.inSchedule(22, 7, 23))
        org.junit.Assert.assertTrue(Prefs.inSchedule(22, 7, 3))
        org.junit.Assert.assertFalse(Prefs.inSchedule(22, 7, 12))
        org.junit.Assert.assertTrue(Prefs.inSchedule(9, 17, 10))
        org.junit.Assert.assertFalse(Prefs.inSchedule(-1, -1, 10))
    }
    @org.junit.Test fun pinHashStableAndDistinct() {
        org.junit.Assert.assertEquals(Prefs.hashPin("1234"), Prefs.hashPin("1234"))
        org.junit.Assert.assertNotEquals(Prefs.hashPin("1234"), Prefs.hashPin("1235"))
        org.junit.Assert.assertFalse(Prefs.hashPin("1234").contains("1234"))
    }
}

class Ipv6Test {
    private val src6 = ByteArray(16).also { it[0] = 0xFD.toByte(); it[15] = 2 }
    private val dst6 = ByteArray(16).also {
        it[0] = 0x20; it[1] = 0x01; it[2] = 0x48; it[3] = 0x60.toByte(); it[15] = 0x88.toByte() }
    @org.junit.Test fun ipv6PacketHeader() {
        val pkt = buildPacket(src6, dst6, 17, udpSegment(1234, 53, byteArrayOf(1, 2, 3), src6, dst6))
        org.junit.Assert.assertEquals(6, (pkt[0].toInt() shr 4) and 0xF)
        org.junit.Assert.assertEquals(17, pkt[6].toInt())
        org.junit.Assert.assertEquals(pkt.size - 40, u16(pkt, 4))
        org.junit.Assert.assertArrayEquals(src6, pkt.copyOfRange(8, 24))
        org.junit.Assert.assertArrayEquals(dst6, pkt.copyOfRange(24, 40))
    }
    @org.junit.Test fun ipv6UdpChecksumValidates() {
        val seg = udpSegment(1234, 53, "hello6".toByteArray(), src6, dst6)
        org.junit.Assert.assertEquals(0, checksum(seg, 0, seg.size, pseudo(src6, dst6, 17, seg.size)))
    }
    @org.junit.Test fun ipv6TcpChecksumValidates() {
        val seg = tcpSegment(443, 5000, 7, 9, 0x18, "data6".toByteArray(), dst6, src6)
        org.junit.Assert.assertEquals(0, checksum(seg, 0, seg.size, pseudo(dst6, src6, 6, seg.size)))
    }
    @org.junit.Test fun flowKeysDistinct() {
        val a = byteArrayOf(10, 0, 0, 2); val b = byteArrayOf(8, 8, 8, 8); val c = byteArrayOf(1, 1, 1, 1)
        org.junit.Assert.assertNotEquals(flowKey(a, 5000, b, 443), flowKey(a, 5000, c, 443))
        org.junit.Assert.assertNotEquals(flowKey(a, 5000, b, 443), flowKey(a, 5001, b, 443))
    }
}

class FamilyTest {
    private val peer = Family.Peer("dev1", "تليفون زيزو", 1000, 200, 5000, 3, 1, true, 123456L, "يوتيوب 900 MB")
    @org.junit.Test fun roundTripSigned() {
        val msg = Family.encode("ABCD-EFGH-JKLM", peer)
        val back = Family.decode("abcd efgh jklm", msg)
        org.junit.Assert.assertNotNull(back)
        org.junit.Assert.assertEquals("تليفون زيزو", back!!.name)
        org.junit.Assert.assertEquals(1000L, back.todayWifi)
        org.junit.Assert.assertTrue(back.running)
    }
    @org.junit.Test fun wrongCodeRejected() {
        val msg = Family.encode("ABCD-EFGH-JKLM", peer)
        org.junit.Assert.assertNull(Family.decode("ZZZZ-YYYY-XXXX", msg))
    }
    @org.junit.Test fun tamperRejected() {
        val msg = Family.encode("ABCD-EFGH-JKLM", peer).replace("1000", "9999")
        org.junit.Assert.assertNull(Family.decode("ABCD-EFGH-JKLM", msg))
    }
    @org.junit.Test fun codeShape() {
        val c = Family.newCode(java.util.Random(42))
        org.junit.Assert.assertTrue(Family.validCode(c))
        org.junit.Assert.assertEquals(12, Family.normalize(c).length)
    }
}

class SmartTest {
    @Test fun forecastDangerWhenProjectedExceedsQuota() {
        val f = Smart.forecast(200, 150_000_000_000L, 10_000_000_000L, 10)!!
        assertEquals(2, f.level)
        assertEquals(250_000_000_000L, f.projectedBytes)
        assertEquals(5, f.daysUntilEmpty)
    }
    @Test fun forecastOkAndEmptyAndNoQuota() {
        assertEquals(0, Smart.forecast(500, 100_000_000_000L, 5_000_000_000L, 10)!!.level)
        assertEquals(3, Smart.forecast(100, 120_000_000_000L, 1_000_000_000L, 10)!!.level)
        assertNull(Smart.forecast(0, 1, 1, 1))
    }
    @Test fun suggestionsFromRealUsage() {
        val apps = listOf(
            AppUsage("com.facebook.katana", "فيسبوك", 1, 42_000_000_000L, 2_600_000_000L),
            AppUsage("com.zhiliaoapp.musically", "TikTok", 2, 36_000_000_000L, 1_200_000_000L),
            AppUsage("com.instagram.android", "Instagram", 3, 10_000_000_000L, 0))
        val s = Smart.suggestions(apps, 30)
        assertTrue(s.any { it.pkg == "com.facebook.katana" && it.action == "speed" })
        assertTrue(s.any { it.action == "auto" })
        assertTrue(Smart.suggestions(emptyList(), 30).isEmpty())
    }
    @Test fun profilesResolve() {
        assertEquals(512, Smart.profile("work").speedCapKbps)
        assertTrue(Smart.profile("sleep").blockControlled)
        assertEquals("home", Smart.profile("unknown").id)
    }
    @Test fun familyCommandSignedAndTamperRejected() {
        val code = Family.newCode(java.util.Random(42))
        val cmd = Family.Command("me", "peer1", "profile", "sleep", 123456L)
        val msg = Family.encodeCommand(code, cmd)
        assertEquals(cmd, Family.decodeCommand(code, msg))
        assertNull(Family.decodeCommand(code, msg.replace("peer1", "peer2")))
        assertNull(Family.decodeCommand("XXXX-XXXX-XXXX", msg))
        val bad = Family.encodeCommand(code, Family.Command("me", "peer1", "wipe", "", 1L))
        assertNull(Family.decodeCommand(code, bad))
    }
}

class UpdateTest {
    @org.junit.Test fun manifestParsesAndCompares() {
        val m = Updater.parseManifest(
            """{"versionCode":9,"versionName":"1.8","apkUrl":"https://x.test/a.apk","sha256":"ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12","notes":"n"}""")!!
        org.junit.Assert.assertEquals(9, m.versionCode)
        org.junit.Assert.assertEquals("ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12", m.sha256)
        org.junit.Assert.assertTrue(Updater.isNewer(9, 8))
        org.junit.Assert.assertFalse(Updater.isNewer(8, 8))
        org.junit.Assert.assertNull(Updater.parseManifest("""{"versionCode":0}"""))
        org.junit.Assert.assertNull(Updater.parseManifest("not json"))
    }
    @org.junit.Test fun familyV2CarriesVersionAndV1StillDecodes() {
        val code = "ABCD-EFGH-JKLM"
        val p = Family.Peer("id1", "تليفون", 1, 2, 3, 4, 1, true, 99, "top", 0, 8, "1.7")
        val d = Family.decode(code, Family.encode(code, p))!!
        org.junit.Assert.assertEquals(8, d.versionCode)
        org.junit.Assert.assertEquals("1.7", d.versionName)
        org.junit.Assert.assertEquals(16, Family.updateToken(code).length)
        org.junit.Assert.assertNotEquals(Family.updateToken(code), Family.updateToken("WXYZ-2345-6789"))
    }
}

class V9Test {
    @org.junit.Test fun cloudEncryptRoundTripAndWrongCodeFails() {
        val code = "ABCD-EFGH-JKLM"
        val plain = Family.encode(code, Family.Peer("id1", "تليفون", 1, 2, 3, 1, 0, true, 99, "top"))
        val enc = Cloud.encrypt(code, plain)
        org.junit.Assert.assertFalse(enc.contains("id1"))
        org.junit.Assert.assertEquals(plain, Cloud.decrypt(code, enc))
        org.junit.Assert.assertNull(Cloud.decrypt("WXYZ-2345-6789", enc))
        org.junit.Assert.assertNull(Cloud.decrypt(code, enc.dropLast(4) + "AAAA"))
        org.junit.Assert.assertEquals(Cloud.topic(code), Cloud.topic("abcd efgh jklm"))
        org.junit.Assert.assertNotEquals(Cloud.topic(code), Cloud.topic("WXYZ-2345-6789"))
        org.junit.Assert.assertEquals("https://ntfy.sh", Cloud.baseUrl(""))
        org.junit.Assert.assertEquals("https://x.test", Cloud.baseUrl("https://x.test/"))
    }
    @org.junit.Test fun cloudPollParsing() {
        val lines = """{"id":"1","message":"NSCLOUD1.abc"}
{"id":"2","event":"keepalive"}
{"id":"3","message":"NSCLOUD1.def"}"""
        org.junit.Assert.assertEquals(listOf("NSCLOUD1.abc", "NSCLOUD1.def"), Cloud.parsePoll(lines))
        org.junit.Assert.assertTrue(Cloud.parsePoll("").isEmpty())
    }
    @org.junit.Test fun monthCompareMath() {
        val up = Smart.monthCompare(120, 100)
        org.junit.Assert.assertEquals(20, up.diffPct); org.junit.Assert.assertEquals(20L, up.diffBytes)
        val down = Smart.monthCompare(50, 100)
        org.junit.Assert.assertEquals(-50, down.diffPct)
        org.junit.Assert.assertNull(Smart.monthCompare(50, 0).diffPct)
        org.junit.Assert.assertEquals(0, Smart.monthCompare(100, 100).diffPct)
    }
    @org.junit.Test fun kidsAndBudgetDefaults() {
        org.junit.Assert.assertEquals("kids", Smart.profile("kids").id)
        org.junit.Assert.assertEquals(512, Smart.profile("kids").speedCapKbps)
        org.junit.Assert.assertTrue(Smart.kidsNight(22)); org.junit.Assert.assertTrue(Smart.kidsNight(3))
        org.junit.Assert.assertFalse(Smart.kidsNight(12))
        org.junit.Assert.assertEquals(200L, Smart.SUGGESTED_QUOTA_GB)
        org.junit.Assert.assertEquals(66L, Smart.DEVICE_MONTHLY_GB)
        org.junit.Assert.assertEquals(2200L, Smart.DEVICE_DAILY_MB)
        // 66GB/month at 2.2GB/day covers 30 days per phone; 3 phones = 198GB <= 200GB
        org.junit.Assert.assertTrue(Smart.DEVICE_DAILY_MB * 30 <= Smart.DEVICE_MONTHLY_GB * 1000)
        org.junit.Assert.assertTrue(Smart.DEVICE_MONTHLY_GB * 3 <= Smart.SUGGESTED_QUOTA_GB)
        org.junit.Assert.assertEquals(100L, Smart.kidsLimitMb(20))
        org.junit.Assert.assertEquals(300L, Smart.kidsLimitMb(200))
    }
    @org.junit.Test fun smallQuotaForecastAndSuggestions() {
        // 10GB bundle, 8GB used, 1GB/day, 10 days left -> danger, empty in 2 days
        val f = Smart.forecast(10, 8_000_000_000L, 1_000_000_000L, 10)!!
        org.junit.Assert.assertEquals(2, f.level); org.junit.Assert.assertEquals(2, f.daysUntilEmpty)
        val apps = listOf(AppUsage("com.facebook.katana", "فيسبوك", 1, 9_000_000_000L, 0),
            AppUsage("com.zhiliaoapp.musically", "TikTok", 2, 6_000_000_000L, 0))
        val s = Smart.suggestions(apps, 30, 200)
        org.junit.Assert.assertTrue(s.any { it.action == "speed" && it.value == 1500L })
    }
}

class StabilityTest {
    @Test fun forecastNeverOverflows() {
        val f = Smart.forecast(Long.MAX_VALUE / 2, Long.MAX_VALUE / 2,
            Long.MAX_VALUE / 2, Int.MAX_VALUE)!!
        assertTrue(f.quotaBytes > 0); assertTrue(f.projectedBytes >= f.usedBytes)
        assertEquals(0, Smart.forecast(10, -5, -5, -3)!!.usedBytes)
    }
    @Test fun monthCompareHugeAndNegative() {
        assertNotNull(Smart.monthCompare(Long.MAX_VALUE / 2, 100).diffPct)
        assertNull(Smart.monthCompare(-10, -10).diffPct)
        assertEquals(0L, Smart.monthCompare(-10, 0).thisBytes)
    }
    @Test fun suggestionsDegenerateInput() {
        assertTrue(Smart.suggestions(listOf(AppUsage("a", "A", 1, 0, 0)), 0).isEmpty())
        assertTrue(Smart.suggestions(listOf(AppUsage("a", "A", 1, -100, -5)), -3).isEmpty())
        val s = Smart.suggestions(listOf(AppUsage("a", "A", 1, 5_000_000_000L, 0)), 1)
        assertTrue(s.size <= 5)
    }
    @Test fun familyMalformedNeverCrashes() {
        val code = "ABCD-EFGH-JKLM"
        for (bad in listOf("", ".", "no-dot", "NS2|a|b.${"0".repeat(64)}",
            Family.encode(code, Family.Peer("i", "n", 1, 2, 3, 1, 0, true, 9, "t")) + "x",
            "NSC1|a|b|profile|eA==|notanumber.${"f".repeat(64)}"))
            assertNull(Family.decode(code, bad))
        assertNull(Family.decodeCommand(code, ""))
        assertNull(Family.decodeCommand(code, "."))
        assertFalse(Family.validCode(""))
        assertFalse(Family.validCode("short"))
    }
    @Test fun cloudMalformedNeverCrashes() {
        assertNull(Cloud.decrypt("ABCD-EFGH-JKLM", ""))
        assertNull(Cloud.decrypt("ABCD-EFGH-JKLM", "NSCLOUD1.!!!not-base64!!!"))
        assertNull(Cloud.decrypt("ABCD-EFGH-JKLM", "NSCLOUD1.aGk="))
        assertTrue(Cloud.parsePoll("garbage {\"message\":}").isEmpty())
    }
    @Test fun manifestRequiresHttps() {
        assertNull(Updater.parseManifest(
            """{"versionCode":9,"versionName":"1.8","apkUrl":"http://x.test/a.apk"}"""))
        assertNotNull(Updater.parseManifest(
            """{"versionCode":9,"versionName":"1.8","apkUrl":"https://x.test/a.apk","sha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}"""))
        assertNull(Updater.parseManifest(""))
        assertNull(Updater.parseManifest("""{"versionCode":999999999999}"""))
    }
    @Test fun scheduleEdges() {
        assertFalse(Prefs.inSchedule(7, 7, 7))
        assertFalse(Prefs.inSchedule(24, 25, 24).also { })
        assertTrue(Prefs.inSchedule(0, 6, 0)); assertFalse(Prefs.inSchedule(0, 6, 6))
        assertFalse(Prefs.inSchedule(-1, 7, 3)); assertFalse(Prefs.inSchedule(22, -1, 23))
    }
    @Test fun packetHelpersOddAndEmpty() {
        assertEquals(0xFFFF, checksum(byteArrayOf(0, 0), 0, 2))
        val seg = udpSegment(1, 2, ByteArray(0), byteArrayOf(10, 0, 0, 2), byteArrayOf(8, 8, 8, 8))
        assertEquals(8, seg.size)
        val pkt = buildPacket(byteArrayOf(10, 0, 0, 2), byteArrayOf(8, 8, 8, 8), 6,
            tcpSegment(1, 2, -1, -1, 0x10, ByteArray(0),
                byteArrayOf(10, 0, 0, 2), byteArrayOf(8, 8, 8, 8)))
        assertEquals(0, checksum(pkt, 0, 20))
    }
    @Test fun kidsLimitBoundaries() {
        assertEquals(500L, Smart.kidsLimitMb(0))
        assertEquals(100L, Smart.kidsLimitMb(30)); assertEquals(200L, Smart.kidsLimitMb(31))
        assertEquals(200L, Smart.kidsLimitMb(100)); assertEquals(300L, Smart.kidsLimitMb(101))
        assertEquals(300L, Smart.kidsLimitMb(200)); assertEquals(500L, Smart.kidsLimitMb(201))
    }
    @Test fun fmtNegativeIsSafe() {
        assertEquals("0 B", Smart.fmt(-12345))
    }
}

class V12Test {
    @org.junit.Test fun burstFillsBufferInstantly() {
        val p = Smart.BurstPacer(1500)
        // First ~3 seconds of cap passes with no wait (buffer fill).
        var sent = 0L
        while (sent + 1200 <= p.burstBytes) { org.junit.Assert.assertEquals(0L, p.reserve(1200, 0L)); sent += 1200 }
    }
    @org.junit.Test fun longTermAverageEqualsCap() {
        val p = Smart.BurstPacer(1500) // 187.5 bytes/ms
        var now = 0L; var sent = 0L
        // Simulate 60s of greedy sending in 1200B chunks.
        while (now < 60_000L) { val w = p.reserve(1200, now); now += w; sent += 1200; if (w == 0L) now += 1 }
        val avgKbps = sent * 8.0 / (now / 1000.0) / 1000.0
        org.junit.Assert.assertTrue("avg $avgKbps should stay near cap", avgKbps in 1400.0..1650.0)
    }
    @org.junit.Test fun idleRefillsBurst() {
        val p = Smart.BurstPacer(512)
        var sent = 0L
        while (sent + 1200 <= p.burstBytes) { p.reserve(1200, 0L); sent += 1200 }
        org.junit.Assert.assertTrue(p.reserve(1200, 0L) > 0)
        // After 10s idle the burst is available again.
        org.junit.Assert.assertEquals(0L, p.reserve(1200, 10_000L))
    }
    @org.junit.Test fun videoProfileIs1500() {
        org.junit.Assert.assertEquals(1500, Smart.profile("video").speedCapKbps)
        org.junit.Assert.assertEquals(1500, Smart.VIDEO_KBPS)
    }
    @org.junit.Test fun suggestionRecommends1500() {
        val apps = listOf(AppUsage("com.facebook.katana", "فيسبوك", 1, 40_000_000_000L, 0L))
        val s = Smart.suggestions(apps, 30, 200)
        org.junit.Assert.assertTrue(s.any { it.action == "speed" && it.value == 1500L })
    }
}

class V13Test {
    @org.junit.Test fun limitStates() {
        // 100MB limit: ok <80, warn80 at 80, blocked at 100.
        org.junit.Assert.assertEquals("ok",
            ControlDiag.limitState(50_000_000, 100, true, true))
        org.junit.Assert.assertEquals("warn80",
            ControlDiag.limitState(80_000_000, 100, true, true))
        org.junit.Assert.assertEquals("blocked",
            ControlDiag.limitState(100_000_000, 100, true, true))
        org.junit.Assert.assertEquals("blocked",
            ControlDiag.limitState(250_000_000, 100, true, true))
    }
    @org.junit.Test fun limitNotEnforcedWhenOffOrNoPermission() {
        org.junit.Assert.assertEquals("control_off",
            ControlDiag.limitState(250_000_000, 100, false, true))
        org.junit.Assert.assertEquals("no_permission",
            ControlDiag.limitState(250_000_000, 100, true, false))
        org.junit.Assert.assertEquals("none",
            ControlDiag.limitState(250_000_000, 0, true, true))
    }
    @org.junit.Test fun fgsTypeExplicitOnAndroid14Plus() {
        org.junit.Assert.assertEquals(0, ControlDiag.fgsType(33))
        org.junit.Assert.assertEquals(1 shl 30, ControlDiag.fgsType(34))
        org.junit.Assert.assertEquals(1 shl 30, ControlDiag.fgsType(36))
    }
    @org.junit.Test fun everyFailureHasAdvice() {
        for (code in listOf("no_apps", "apps_missing", "consent_denied",
            "consent_needed", "establish_null", "foreground",
            "start_not_allowed", "unknown_code")) {
            org.junit.Assert.assertTrue(code, ControlDiag.advice(code).isNotBlank())
            org.junit.Assert.assertTrue(code, ControlDiag.describe(code, "x").contains("x"))
        }
    }
    @org.junit.Test fun limitExplanationCoversResetAndControlOff() {
        org.junit.Assert.assertTrue(ControlDiag.LIMIT_EXPLANATION.contains("80%"))
        org.junit.Assert.assertTrue(ControlDiag.LIMIT_EXPLANATION.contains("100%"))
        org.junit.Assert.assertTrue(ControlDiag.LIMIT_EXPLANATION.contains("نص الليل"))
        org.junit.Assert.assertTrue(ControlDiag.LIMIT_EXPLANATION.contains("التحكم شغال"))
    }
}

class V14Test {
    private fun e(id: Long, ts: Long, cat: String, read: Boolean = false) =
        NotifCenter.Entry(id, ts, cat, "عنوان $id", "نص $id", read)
    @org.junit.Test fun encodeDecodeRoundTrip() {
        val list = listOf(e(2, 2000, NotifCenter.CAT_LIMIT), e(1, 1000, NotifCenter.CAT_FAMILY, true))
        val back = NotifCenter.decode(NotifCenter.encode(list))
        org.junit.Assert.assertEquals(2, back.size)
        org.junit.Assert.assertEquals(NotifCenter.CAT_LIMIT, back[0].cat)
        org.junit.Assert.assertTrue(back[1].read)
    }
    @org.junit.Test fun decodeCorruptIsEmpty() {
        org.junit.Assert.assertTrue(NotifCenter.decode("مش json").isEmpty())
        org.junit.Assert.assertTrue(NotifCenter.decode(null).isEmpty())
        org.junit.Assert.assertTrue(NotifCenter.decode("[{\"ts\":0}]").isEmpty())
    }
    @org.junit.Test fun unreadMarkAndRemove() {
        var list = listOf(e(1, 3000, "limit"), e(2, 2000, "update"), e(3, 1000, "control", true))
        org.junit.Assert.assertEquals(2, NotifCenter.unreadCount(list))
        list = NotifCenter.markRead(list, 1)
        org.junit.Assert.assertEquals(1, NotifCenter.unreadCount(list))
        list = NotifCenter.markAllRead(list)
        org.junit.Assert.assertEquals(0, NotifCenter.unreadCount(list))
        org.junit.Assert.assertEquals(2, NotifCenter.remove(list, 2).size)
    }
    @org.junit.Test fun capAndFilter() {
        var list = emptyList<NotifCenter.Entry>()
        for (i in 1..250) list = NotifCenter.addTo(list, e(i.toLong(), i.toLong() * 1000,
            if (i % 2 == 0) NotifCenter.CAT_LIMIT else NotifCenter.CAT_UPDATE))
        org.junit.Assert.assertEquals(NotifCenter.MAX, list.size)
        org.junit.Assert.assertEquals(250L, list.first().id) // newest first
        org.junit.Assert.assertTrue(NotifCenter.filterCat(list, NotifCenter.CAT_LIMIT)
            .all { it.cat == NotifCenter.CAT_LIMIT })
        org.junit.Assert.assertEquals(list.size, NotifCenter.filterCat(list, null).size)
    }
    @org.junit.Test fun timeLabels() {
        val now = 1_800_000_000_000L
        org.junit.Assert.assertEquals("دلوقتي", NotifCenter.timeLabel(now - 10_000, now))
        org.junit.Assert.assertTrue(NotifCenter.timeLabel(now - 5 * 60_000, now).contains("5"))
        org.junit.Assert.assertTrue(NotifCenter.timeLabel(now - 3 * 3_600_000, now).contains("3"))
        org.junit.Assert.assertTrue(NotifCenter.timeLabel(now - 30 * 3_600_000, now).startsWith("امبارح"))
    }
    @org.junit.Test fun categoriesHaveLabels() {
        for (cat in listOf(NotifCenter.CAT_LIMIT, NotifCenter.CAT_UPDATE,
            NotifCenter.CAT_CONTROL, NotifCenter.CAT_FAMILY))
            org.junit.Assert.assertTrue(NotifCenter.catLabel(cat).isNotBlank())
    }
}

class V15Test {
    private fun s(action: String, value: Long) =
        Smart.Suggestion("com.fb", "فيسبوك", "t", "d", action, value)
    @org.junit.Test fun appliedSuggestionLeavesList() {
        // not applied yet -> stays
        org.junit.Assert.assertFalse(Smart.isApplied(s("speed", 1500), 0, 0, -1, -1, false))
        org.junit.Assert.assertFalse(Smart.isApplied(s("limit", 300), 0, 0, -1, -1, false))
        org.junit.Assert.assertFalse(Smart.isApplied(s("schedule", 22), 0, 0, -1, -1, false))
        org.junit.Assert.assertFalse(Smart.isApplied(s("auto", 1), 0, 0, -1, -1, false))
        // applied (or stricter) -> removed
        org.junit.Assert.assertTrue(Smart.isApplied(s("speed", 1500), 1500, 0, -1, -1, false))
        org.junit.Assert.assertTrue(Smart.isApplied(s("speed", 1500), 512, 0, -1, -1, false))
        org.junit.Assert.assertTrue(Smart.isApplied(s("limit", 300), 0, 300, -1, -1, false))
        org.junit.Assert.assertTrue(Smart.isApplied(s("limit", 300), 0, 100, -1, -1, false))
        org.junit.Assert.assertTrue(Smart.isApplied(s("schedule", 22), 0, 0, 22, 7, false))
        org.junit.Assert.assertTrue(Smart.isApplied(s("auto", 1), 0, 0, -1, -1, true))
        // weaker than suggested -> still pending; unknown action never hidden
        org.junit.Assert.assertFalse(Smart.isApplied(s("speed", 1500), 2000, 0, -1, -1, false))
        org.junit.Assert.assertFalse(Smart.isApplied(s("limit", 300), 0, 500, -1, -1, false))
        org.junit.Assert.assertFalse(Smart.isApplied(s("schedule", 22), 0, 0, 21, 7, false))
        org.junit.Assert.assertFalse(Smart.isApplied(s("other", 1), 1, 1, 22, 7, true))
    }
    @org.junit.Test fun familyDashboardPeriodsAndShare() {
        val peer = Family.Peer("id1", "ماما", 100, 50, 700, 2, 0, true, 1L, "فيسبوك",
            monthTotal = 3000)
        org.junit.Assert.assertEquals(150L, Family.periodBytes(peer, 0))
        org.junit.Assert.assertEquals(700L, Family.periodBytes(peer, 1))
        org.junit.Assert.assertEquals(3000L, Family.periodBytes(peer, 2))
        org.junit.Assert.assertEquals(50, Family.sharePct(150, 300))
        org.junit.Assert.assertEquals(0, Family.sharePct(150, 0))
        org.junit.Assert.assertEquals(0, Family.sharePct(-1, 300))
        // NS3 roundtrip carries month; old peer without month = غير متاح (-1)
        val back = Family.decode("ABCD-EFGH-JKLM", Family.encode("ABCD-EFGH-JKLM", peer))!!
        org.junit.Assert.assertEquals(3000L, back.monthTotal)
        org.junit.Assert.assertEquals(-1L, Family.periodBytes(peer.copy(monthTotal = -1), 2))
        org.junit.Assert.assertNull(Family.decode("WRONG-CODE-XXXX",
            Family.encode("ABCD-EFGH-JKLM", peer)))
    }
}

class V17Test {
    @org.junit.Test fun ns4PeerRoundTripWithLimitAndWindow() {
        val p = Family.Peer("id1", "تليفون شهد", 100, 50, 700, 3, 1, true, 123L,
            "فيسبوك 1 GB", 0, 17, "3.0", 5000, 2200, 7, 23)
        val back = Family.decode("ABCD-EFGH-JKLM", Family.encode("ABCD-EFGH-JKLM", p))!!
        org.junit.Assert.assertEquals(2200L, back.deviceDailyMb)
        org.junit.Assert.assertEquals(7, back.winStart)
        org.junit.Assert.assertEquals(23, back.winEnd)
        org.junit.Assert.assertEquals(5000L, back.monthTotal)
        org.junit.Assert.assertNull(Family.decode("WRONG-CODE-9999",
            Family.encode("ABCD-EFGH-JKLM", p)))
    }
    @org.junit.Test fun limitAndWindowCommandsSigned() {
        val c = Family.Command("owner", "id1", "limit_mb", "1700", 999L)
        val back = Family.decodeCommand("ABCD-EFGH-JKLM",
            Family.encodeCommand("ABCD-EFGH-JKLM", c))!!
        org.junit.Assert.assertEquals("1700", back.arg)
        val w = Family.Command("owner", "id1", "time_window", "7-23", 1000L)
        org.junit.Assert.assertNotNull(Family.decodeCommand("ABCD-EFGH-JKLM",
            Family.encodeCommand("ABCD-EFGH-JKLM", w)))
        val bad = Family.Command("owner", "id1", "wipe", "", 1001L)
        org.junit.Assert.assertNull(Family.decodeCommand("ABCD-EFGH-JKLM",
            Family.encodeCommand("ABCD-EFGH-JKLM", bad)))
    }
    @org.junit.Test fun stepLimitAndWindowLogic() {
        org.junit.Assert.assertEquals(1700L, Family.stepLimitMb(2200, -500))
        org.junit.Assert.assertEquals(0L, Family.stepLimitMb(100, -500))
        org.junit.Assert.assertEquals(500L, Family.stepLimitMb(-1, 500))
        org.junit.Assert.assertEquals(7 to 23, Family.parseWindow("7-23"))
        org.junit.Assert.assertEquals(-1 to -1, Family.parseWindow("off"))
        org.junit.Assert.assertNull(Family.parseWindow("7-7"))
        org.junit.Assert.assertNull(Family.parseWindow("x-y"))
        org.junit.Assert.assertTrue(Family.inWindow(7, 23, 12))
        org.junit.Assert.assertFalse(Family.inWindow(7, 23, 3))
        org.junit.Assert.assertTrue(Family.inWindow(22, 7, 23))
        org.junit.Assert.assertTrue(Family.inWindow(22, 7, 3))
        org.junit.Assert.assertFalse(Family.inWindow(22, 7, 12))
        org.junit.Assert.assertTrue(Family.inWindow(-1, -1, 3))
    }
    private fun wlanJson() = org.json.JSONObject(
        """{"result":"ZCFG_SUCCESS","Object":[
          {"Index":1,"SSID":"zizo","PreSharedKey":"oldpass1","Enable":true},
          {"Index":2,"SSID":"zizo-guest","PreSharedKey":"guestold","Enable":false},
          {"Index":3,"SSID":"nopass"}]}""")
    @org.junit.Test fun wifiDiscoverOnlyReturnedFields() {
        val nets = RouterWifiLogic.discover(mapOf("wlan" to wlanJson()))
        org.junit.Assert.assertEquals(3, nets.size)
        val main = nets.first { it.ssid == "zizo" }
        org.junit.Assert.assertFalse(main.guest)
        org.junit.Assert.assertEquals("PreSharedKey", main.passwordField)
        org.junit.Assert.assertEquals(true, main.enabled)
        val guest = nets.first { it.ssid == "zizo-guest" }
        org.junit.Assert.assertTrue(guest.guest)
        org.junit.Assert.assertEquals(false, guest.enabled)
        val nopass = nets.first { it.ssid == "nopass" }
        org.junit.Assert.assertNull(nopass.passwordField)
        // locked: no returned password field -> no invented write
        org.junit.Assert.assertNull(RouterWifiLogic.changeBody(nopass, "newpass123", null))
        org.junit.Assert.assertTrue(RouterWifiLogic.discover(
            mapOf("wlan" to org.json.JSONObject("""{"Object":[]}"""))).isEmpty())
    }
    @org.junit.Test fun wifiChangeBodyAndVerify() {
        val nets = RouterWifiLogic.discover(mapOf("wlan" to wlanJson()))
        val guest = nets.first { it.guest }
        val body = org.json.JSONObject(
            RouterWifiLogic.changeBody(guest, "newguest99", true)!!)
        org.junit.Assert.assertEquals(2, body.getInt("Index"))
        org.junit.Assert.assertEquals("newguest99", body.getString("PreSharedKey"))
        org.junit.Assert.assertTrue(body.getBoolean("Enable"))
        org.junit.Assert.assertEquals(4, body.length())
        val after = listOf(guest.copy(enabled = true))
        org.junit.Assert.assertTrue(RouterWifiLogic.verify(
            after, guest, "newguest99", true, "newguest99")
            is RouterWifiLogic.Verify.Confirmed)
        org.junit.Assert.assertTrue(RouterWifiLogic.verify(
            after, guest, "newguest99", true, "********")
            is RouterWifiLogic.Verify.MaskedPassword)
        org.junit.Assert.assertTrue(RouterWifiLogic.verify(
            after, guest, "newguest99", true, "otherpass")
            is RouterWifiLogic.Verify.Failed)
        org.junit.Assert.assertTrue(RouterWifiLogic.verify(
            listOf(guest.copy(enabled = false)), guest, null, true, null)
            is RouterWifiLogic.Verify.Failed)
    }
}

class V19Test {
    @org.junit.Test fun gbBarFrac() {
        org.junit.Assert.assertEquals(0f, Family.gbBarFrac(1_000_000_000L, 0), 0.001f)
        org.junit.Assert.assertEquals(0.5f, Family.gbBarFrac(1_000_000_000L, 2000), 0.001f)
        org.junit.Assert.assertEquals(1f, Family.gbBarFrac(3_000_000_000L, 2000), 0.001f)
        org.junit.Assert.assertEquals(0f, Family.gbBarFrac(0, 2000), 0.001f)
    }
    @org.junit.Test fun gbSteps() {
        org.junit.Assert.assertEquals(3200L, Family.stepLimitMb(2200, 1000))
        org.junit.Assert.assertEquals(1700L, Family.stepLimitMb(2200, -500))
        org.junit.Assert.assertEquals(0L, Family.stepLimitMb(400, -1000))
    }
}

class V21Test {
    @org.junit.Test fun sharedSessionLogsInOnce() {
        // no client yet -> login; same account + live session -> reuse
        org.junit.Assert.assertTrue(RouterSessionLogic.shouldLogin(false, false, false))
        org.junit.Assert.assertFalse(RouterSessionLogic.shouldLogin(true, true, true))
        // account changed or session dead -> login again
        org.junit.Assert.assertTrue(RouterSessionLogic.shouldLogin(true, false, true))
        org.junit.Assert.assertTrue(RouterSessionLogic.shouldLogin(true, true, false))
    }
    @org.junit.Test fun busyLoginRetriedOnceOnly() {
        val busy = ZyxelException(SessionRecoveryLogic.BUSY_MESSAGE_AR, httpCode = 401)
        org.junit.Assert.assertTrue(RouterSessionLogic.shouldRetryLogin(busy, 0))
        org.junit.Assert.assertFalse(RouterSessionLogic.shouldRetryLogin(busy, 1))
        org.junit.Assert.assertFalse(RouterSessionLogic.shouldRetryLogin(
            ZyxelException("Login result: ZCFG_INVALID_ACCOUNT"), 0))
    }
    @org.junit.Test fun wifiChangeStillVerifiedByReread() {
        val net = WifiNet("wlan", "zizo", "SSID", "PreSharedKey", "Enable",
            true, false, listOf("Index" to 1))
        val body = org.json.JSONObject(
            RouterWifiLogic.changeBody(net, "newpass123", null)!!)
        org.junit.Assert.assertEquals("newpass123", body.getString("PreSharedKey"))
        org.junit.Assert.assertTrue(RouterWifiLogic.verify(
            listOf(net), net, "newpass123", null, "newpass123")
            is RouterWifiLogic.Verify.Confirmed)
        org.junit.Assert.assertTrue(RouterWifiLogic.verify(
            listOf(net), net, "newpass123", null, "oldpass1")
            is RouterWifiLogic.Verify.Failed)
    }
}

class V23Test {
    @org.junit.Test fun ns5RoundTripAndOldStillDecodes() {
        val p = Family.Peer("id1", "هاتف ٢", 100, 50, 700, 3, 1, true, 123L,
            "تيك توك 0.9 GB", 0, 23, "3.6", 9_000_000_000L, 2500, -1, -1,
            5, 204, 1500, "تيك توك=900000000;يوتيوب=600000000")
        val d = Family.decode("ABCD-EFGH-JKLM", Family.encode("ABCD-EFGH-JKLM", p))!!
        org.junit.Assert.assertEquals(5, d.allowedHours)
        org.junit.Assert.assertEquals(204, d.netMinToday)
        org.junit.Assert.assertEquals(1500, d.deviceSpeedKbps)
        org.junit.Assert.assertEquals(2, Family.parseTopApps(d.topApps).size)
        org.junit.Assert.assertNull(Family.decode("WRONG-CODE-XXXX",
            Family.encode("ABCD-EFGH-JKLM", p)))
    }
    @org.junit.Test fun sheetMath() {
        org.junit.Assert.assertEquals(3000L, Family.effectiveLimitMb(2500, 500))
        org.junit.Assert.assertEquals(0L, Family.effectiveLimitMb(0, 500))
        org.junit.Assert.assertEquals(360, Family.effectiveMinutes(5, 60))
        org.junit.Assert.assertEquals(0, Family.effectiveMinutes(0, 60))
        org.junit.Assert.assertEquals(0.68f, Family.timeFrac(204, 300), 0.01f)
        org.junit.Assert.assertEquals("3 ساعة و24 دقيقة", Family.fmtDuration(204))
        org.junit.Assert.assertEquals("5 ساعة", Family.fmtDuration(300))
        org.junit.Assert.assertEquals("45 دقيقة", Family.fmtDuration(45))
    }
    @org.junit.Test fun newCommandsAcceptedUnknownRejected() {
        for (a in listOf("hours", "bonus_mb", "bonus_min", "device_speed")) {
            val c = Family.Command("me", "peer", a, "60", 999L)
            org.junit.Assert.assertEquals(a,
                Family.decodeCommand("ABCD-EFGH-JKLM",
                    Family.encodeCommand("ABCD-EFGH-JKLM", c))!!.action)
        }
        org.junit.Assert.assertTrue(Family.parseTopApps("junk;;x=abc").isEmpty())
    }
}

class V24Test {
    @org.junit.Test fun activationAnyCountAndPending() {
        var act = emptySet<String>()
        org.junit.Assert.assertFalse(Family.canControl(act, "a"))
        act = Family.setActivated(act, "a", true)
        act = Family.setActivated(act, "b", true)
        act = Family.setActivated(act, "c", true)
        act = Family.setActivated(act, "d", true)
        org.junit.Assert.assertEquals(4, act.size)
        org.junit.Assert.assertTrue(Family.canControl(act, "c"))
        act = Family.setActivated(act, "b", false)
        org.junit.Assert.assertFalse(Family.canControl(act, "b"))
        val peers = listOf("a", "b", "e").map {
            Family.Peer(it, it, 0, 0, 0, 0, 0, true, 1L, "") }
        org.junit.Assert.assertEquals(listOf("b", "e"),
            Family.pendingPeers(peers, act).map { it.id })
    }
    @org.junit.Test fun activationCommandsSigned() {
        for (a in listOf("activate", "deactivate")) {
            val c = Family.Command("owner", "peer", a, "", 999L)
            org.junit.Assert.assertEquals(a, Family.decodeCommand(
                "ABCD-EFGH-JKLM", Family.encodeCommand("ABCD-EFGH-JKLM", c))!!.action)
            org.junit.Assert.assertNull(Family.decodeCommand(
                "WRONG-CODE-XXXX", Family.encodeCommand("ABCD-EFGH-JKLM", c)))
        }
    }
    @org.junit.Test fun usageBarPctCases() {
        org.junit.Assert.assertEquals(-1, Family.usageBarPct(500_000_000L, 0))
        org.junit.Assert.assertEquals(50, Family.usageBarPct(1_250_000_000L, 2500))
        org.junit.Assert.assertEquals(100, Family.usageBarPct(9_000_000_000L, 2500))
        org.junit.Assert.assertEquals(0, Family.usageBarPct(0L, 2500))
    }
}

class FamilyAppTest {
    @org.junit.Test fun familyPackageDetection() {
        org.junit.Assert.assertTrue(Family.isFamilyPackage("com.zizo.netsaver.family"))
        org.junit.Assert.assertFalse(Family.isFamilyPackage("com.zizo.netsaver"))
    }
    @org.junit.Test fun updateOffersOnlySameAppKind() {
        // Owner APK (3.7) never offered to family phone, and vice versa.
        org.junit.Assert.assertFalse(Family.sameAppKind(true, "3.7"))
        org.junit.Assert.assertTrue(Family.sameAppKind(true, "family-1.1"))
        org.junit.Assert.assertFalse(Family.sameAppKind(false, "family-1.1"))
        org.junit.Assert.assertTrue(Family.sameAppKind(false, "3.7"))
    }
    @org.junit.Test fun remainingMinutesCases() {
        org.junit.Assert.assertEquals(-1, Family.remainingMinutes(0, 0, 30))
        org.junit.Assert.assertEquals(90, Family.remainingMinutes(2, 0, 30))
        org.junit.Assert.assertEquals(120, Family.remainingMinutes(2, 30, 30))
        org.junit.Assert.assertEquals(0, Family.remainingMinutes(1, 0, 90))
    }
    @org.junit.Test fun familySummaryRoundTripWithOwnerV24() {
        // Family phone summary (NS5) decodes on owner v24 unchanged.
        val p = Family.Peer("fam1", "تليفون ماما", 100, 20, 500, 12, 0, true,
            123L, "فيسبوك", 0, 1, "family-1.0", 900, 2500, -1, -1, 5, 60, 1500,
            "فيسبوك=100")
        val d = Family.decode("ABCD-EFGH-JKLM",
            Family.encode("ABCD-EFGH-JKLM", p))!!
        org.junit.Assert.assertEquals("fam1", d.id)
        org.junit.Assert.assertEquals("family-1.0", d.versionName)
        org.junit.Assert.assertEquals(2500L, d.deviceDailyMb)
        org.junit.Assert.assertEquals(1500, d.deviceSpeedKbps)
    }
}

class V25Test {
    @org.junit.Test fun summaryFreshnessRejectsReplay() {
        val now = 1_800_000_000_000L
        org.junit.Assert.assertTrue(Family.freshSummary(now, now))
        org.junit.Assert.assertTrue(Family.freshSummary(now - 9 * 60_000, now))
        org.junit.Assert.assertFalse(Family.freshSummary(now - 11 * 60_000, now))
        org.junit.Assert.assertFalse(Family.freshSummary(now + 3 * 60_000, now))
        org.junit.Assert.assertFalse(Family.freshSummary(0, now))
    }
    @org.junit.Test fun updateCodeCapBlocksPoisoning() {
        org.junit.Assert.assertTrue(Family.saneUpdateCode(25, 24))
        org.junit.Assert.assertFalse(Family.saneUpdateCode(24, 24))
        org.junit.Assert.assertFalse(Family.saneUpdateCode(Int.MAX_VALUE, 24))
        org.junit.Assert.assertFalse(Family.saneUpdateCode(2000, 24))
    }
    @org.junit.Test fun shortFamilyCodeRejected() {
        org.junit.Assert.assertFalse(Family.validCode("12345678"))
        org.junit.Assert.assertTrue(Family.validCode("ABCD-EFGH-JKLM"))
    }
    @org.junit.Test fun cloudBaseHttpsOnly() {
        org.junit.Assert.assertEquals(Cloud.DEFAULT_BASE, Cloud.baseUrl("http://evil.example"))
        org.junit.Assert.assertEquals("https://ntfy.example.com", Cloud.baseUrl("https://ntfy.example.com/"))
        org.junit.Assert.assertEquals(Cloud.DEFAULT_BASE, Cloud.baseUrl(""))
    }
    @org.junit.Test fun manifestRequiresHttpsAndSha() {
        val sha = "a".repeat(64)
        val ok = """{"versionCode":25,"versionName":"3.8","apkUrl":"https://x.example/a.apk","sha256":"$sha","notes":""}"""
        org.junit.Assert.assertNotNull(Updater.parseManifest(ok))
        org.junit.Assert.assertNull(Updater.parseManifest(ok.replace(sha, "")))
        org.junit.Assert.assertNull(Updater.parseManifest(ok.replace("https://", "http://")))
        org.junit.Assert.assertNull(Updater.parseManifest(ok.replace(sha, "xyz")))
    }
    @org.junit.Test fun familyRoundTripArabicNameApi24Codec() {
        val code = "ABCD-EFGH-JKLM"
        val peer = Family.Peer("dev1", "تليفون زيزو", 100, 200, 300, 1, 0, true,
            System.currentTimeMillis(), "فيسبوك", versionCode = 25, versionName = "3.8")
        val decoded = Family.decode(code, Family.encode(code, peer))
        org.junit.Assert.assertEquals("تليفون زيزو", decoded?.name)
        org.junit.Assert.assertEquals(25, decoded?.versionCode)
        val plain = "NS5|test|payload"
        org.junit.Assert.assertEquals(plain, Cloud.decrypt(code, Cloud.encrypt(code, plain)))
        org.junit.Assert.assertNull(Cloud.decrypt("WXYZ-ABCD-EFGH", Cloud.encrypt(code, plain)))
    }
}
