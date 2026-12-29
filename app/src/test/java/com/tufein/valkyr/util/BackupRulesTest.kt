package com.tufein.valkyr.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 12.0: Android Auto Backup and device transfer must keep credentials, the library and work files off Google. */
class BackupRulesTest {
    private fun rules(name: String): String =
        listOf(File("src/main/res/xml/$name"), File("app/src/main/res/xml/$name")).first { it.isFile }.readText()

    @Test fun `every settings store that can hold a secret is excluded from backup and transfer`() {
        val stores = listOf(
            "datastore/user_settings.preferences_pb",
            "datastore/dav_device.preferences_pb",
            "datastore/dav_mirror.preferences_pb",
            "datastore/new_handheld.preferences_pb",
            "datastore/new_device_flow.preferences_pb",
            "datastore/secrets.preferences_pb"
        )
        listOf("backup_rules.xml", "data_extraction_rules.xml").forEach { name ->
            val xml = rules(name)
            stores.forEach { path -> assertTrue("$name must exclude $path", xml.contains("path=\"$path\"")) }
            listOf("domain=\"database\"", "domain=\"sharedpref\"", "path=\"torrents\"", "path=\"torrent_meta\"",
                "path=\"source_track.json\"", "path=\"source_scan_results.json\"")
                .forEach { part -> assertTrue("$name must contain $part", xml.contains(part)) }
        }
    }
}
