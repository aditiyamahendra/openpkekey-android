package com.openpke.key

import com.openpke.key.ble.OpenPkeGattClient
import com.openpke.key.ui.rssiToMeterFraction
import com.openpke.key.ui.syncHysteresisThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class V110ProtocolAndLocaleTest {

    @Test
    fun telemetryPacket_decodesSignedBytesAndSentinelRssi() {
        // Locked=1, Paused=0, RSSI=-127 (unavailable), Unlock=-70, Lock=-85
        val unavailablePacket = byteArrayOf(1, 0, (-127).toByte(), (-70).toByte(), (-85).toByte())
        val decoded1 = OpenPkeGattClient.decodeTelemetryBytes(unavailablePacket)!!
        assertTrue(decoded1.locked)
        assertFalse(decoded1.paused)
        assertNull(decoded1.currentRssi)
        assertEquals(-70, decoded1.unlockThreshold)
        assertEquals(-85, decoded1.lockThreshold)

        // Unlocked=0, Paused=1, RSSI=-64 dBm, Unlock=-68, Lock=-84
        val activePacket = byteArrayOf(0, 1, (-64).toByte(), (-68).toByte(), (-84).toByte())
        val decoded2 = OpenPkeGattClient.decodeTelemetryBytes(activePacket)!!
        assertFalse(decoded2.locked)
        assertTrue(decoded2.paused)
        assertEquals(-64, decoded2.currentRssi)
        assertEquals(-68, decoded2.unlockThreshold)
        assertEquals(-84, decoded2.lockThreshold)
    }

    @Test
    fun thresholdClamping_enforcesBoundsAnd15DbGap() {
        val (u1, l1) = OpenPkeGattClient.clampThresholdPair(-70, -75)
        assertEquals(-70, u1)
        assertEquals(-85, l1)
        assertTrue(u1 - l1 >= 15)

        val (u2, l2) = OpenPkeGattClient.clampThresholdPair(-20, -120)
        assertEquals(-40, u2)
        assertEquals(-100, l2)
    }

    @Test
    fun englishAndIndonesianStrings_haveExactKeyAndFormatParity() {
        val enFile = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml")
        ).first { it.exists() }

        val idFile = listOf(
            File("src/main/res/values-in/strings.xml"),
            File("app/src/main/res/values-in/strings.xml")
        ).first { it.exists() }

        val enMap = parseStringsXml(enFile)
        val idMap = parseStringsXml(idFile)

        assertEquals("Missing or extra keys between EN and ID", enMap.keys, idMap.keys)

        val fmtRegex = Regex("%\\d+\\$[ds]")
        for ((key, enVal) in enMap) {
            val idVal = idMap.getValue(key)
            assertTrue("Empty ID translation for $key", idVal.isNotBlank())
            val enPlaceholders = fmtRegex.findAll(enVal).map { it.value }.toList()
            val idPlaceholders = fmtRegex.findAll(idVal).map { it.value }.toList()
            assertEquals("Format specifier mismatch on $key", enPlaceholders, idPlaceholders)
        }
    }

    private fun parseStringsXml(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            val name = node.attributes.getNamedItem("name").nodeValue
            map[name] = node.textContent
        }
        return map
    }

    @Test
    fun meterFractionAndHysteresisSync_enforce15DbGuard() {
        assertEquals(0f, rssiToMeterFraction(-100), 0.001f)
        assertEquals(0.5f, rssiToMeterFraction(-70), 0.001f)
        assertEquals(1f, rssiToMeterFraction(-40), 0.001f)

        val (u1, l1, clamped1) = syncHysteresisThresholds("unlock", -80, -85)
        assertEquals(-80, u1)
        assertEquals(-95, l1)
        assertTrue(clamped1)

        val (u2, l2, clamped2) = syncHysteresisThresholds("lock", -70, -90)
        assertEquals(-70, u2)
        assertEquals(-90, l2)
        assertFalse(clamped2)
    }
}
