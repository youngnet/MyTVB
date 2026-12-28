package com.mytvb.network.security

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

class BackupRulesTest {
    @Test fun loginDataIsExcludedFromLegacyCloudAndDeviceTransfer() {
        for ((file, targets) in mapOf(
            "backup_rules" to listOf("full-backup-content"),
            "data_extraction_rules" to listOf("cloud-backup", "device-transfer")
        )) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(File("src/main/res/xml/$file.xml"))
            for (target in targets) {
                val sections = doc.getElementsByTagName(target)
                assertEquals(1, sections.length)
                val included = (sections.item(0) as Element).getElementsByTagName("include")
                assertEquals(1, included.length)
                val portable = included.item(0) as Element
                assertEquals("sharedpref", portable.getAttribute("domain"))
                assertEquals("portable_settings.xml", portable.getAttribute("path"))
                // Only the portable projection may enter the backup, including on device transfers.
                assertEquals(0, (sections.item(0) as Element).getElementsByTagName("exclude").length)
            }
        }
    }
}
