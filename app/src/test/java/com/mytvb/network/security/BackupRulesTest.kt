package com.mytvb.network.security

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class BackupRulesTest {
    @Test fun loginDataIsExcludedFromLegacyCloudAndDeviceTransfer() {
        val required = setOf(
            "sharedpref/CookiePersistence.xml", "sharedpref/network_session_store.xml",
            "sharedpref/hongguo_session.xml", "sharedpref/bili_tokens.xml",
            "root/app_webview/", "root/app_webview_web/"
        )
        for ((file, targets) in mapOf(
            "backup_rules" to listOf("full-backup-content"),
            "data_extraction_rules" to listOf("cloud-backup", "device-transfer")
        )) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(File("src/main/res/xml/$file.xml"))
            for (target in targets) {
                val sections = doc.getElementsByTagName(target)
                assertEquals(1, sections.length)
                val rules = (sections.item(0) as Element).getElementsByTagName("exclude")
                val excluded = List(rules.length) {
                    val rule = rules.item(it) as Element
                    rule.getAttribute("domain") + "/" + rule.getAttribute("path")
                }
                assertTrue("$target missing ${required - excluded.toSet()}", excluded.containsAll(required))
            }
        }
    }
}
