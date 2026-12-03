package com.click.lightmemo.data

import com.click.lightmemo.network.WebDavConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class WebDavDailyBackupTest {
    @Test
    fun onlyAnUploadFromThisDeviceOnTheSameLocalDaySuppressesAutomaticBackup() {
        val config = WebDavConfig.create("https://dav.example/backup/", "demo", "password")
        val now = Instant.parse("2026-12-03T16:30:00Z")
        val previousLocalDay = Instant.parse("2026-12-03T15:55:00Z")
        val sameLocalDay = Instant.parse("2026-12-03T16:05:00Z")
        val shanghai = ZoneId.of("Asia/Shanghai")
        val enabled = WebDavPreferences(connection = config, dailyBackupEnabled = true, lastBackupAt = now)

        assertTrue(enabled.isDailyBackupDue(now, shanghai))
        assertTrue(enabled.copy(lastUploadAt = previousLocalDay).isDailyBackupDue(now, shanghai))
        assertFalse(enabled.copy(lastUploadAt = sameLocalDay).isDailyBackupDue(now, shanghai))
        assertFalse(enabled.copy(dailyBackupEnabled = false).isDailyBackupDue(now, shanghai))
        assertFalse(enabled.copy(connection = null).isDailyBackupDue(now, shanghai))
    }
}
