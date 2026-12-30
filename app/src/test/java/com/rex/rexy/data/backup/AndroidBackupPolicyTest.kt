package com.rex.rexy.data.backup

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

class AndroidBackupPolicyTest {
    private fun xml(path: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/$path")).documentElement

    private fun Element.children() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    @Test fun everyAndroidBackupModeIncludesOnlyPortablePreferences() {
        val app = xml("AndroidManifest.xml").children().single { it.tagName == "application" }
        assertEquals("@xml/backup_rules", app.getAttribute("android:fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", app.getAttribute("android:dataExtractionRules"))

        val legacy = xml("res/xml/backup_rules.xml")
        assertEquals("full-backup-content", legacy.tagName)
        val modes = xml("res/xml/data_extraction_rules.xml").children()
        assertEquals(listOf("cloud-backup", "device-transfer"), modes.map { it.tagName }.sorted())
        for (policy in modes + legacy) {
            val included = policy.children().map {
                assertEquals("include", it.tagName)
                assertEquals("sharedpref", it.getAttribute("domain"))
                it.getAttribute("path")
            }
            assertEquals(policy.tagName, listOf("normal_transport.xml", "rexy_settings.xml"), included.sorted())
        }
    }
}
