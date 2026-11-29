package com.example.clocarmus.library

import android.content.SharedPreferences
import org.json.JSONObject

internal enum class ScanTrigger { STARTUP, CONFIGURATION, STORAGE, PROVIDER, FOREGROUND, MANUAL, ONBOARDING, ONBOARDING_RETRY }

/** Diagnostic records are independent of serialized music/library payloads. */
internal data class ScanDiagnosticReport(val id: String, val added: Int, val text: String, val elapsedMillis: Long = 0)
internal data class ScanDiagnosticHistory(
    val firstImport: ScanDiagnosticReport? = null,
    val latestImport: ScanDiagnosticReport? = null,
    val latestScan: ScanDiagnosticReport? = null
) {
    fun exportText(): String = listOfNotNull(
        firstImport?.let { "Initial import\n${it.text}" },
        latestImport?.takeIf { it.id != firstImport?.id }?.let { "Latest import\n${it.text}" },
        latestScan?.let { "Latest scan\n${it.text}" }
    ).joinToString("\n\n")

    fun retaining(report: ScanDiagnosticReport) = copy(
        firstImport = firstImport ?: report.takeIf { it.added > 0 },
        latestImport = report.takeIf { it.added > 0 } ?: latestImport,
        latestScan = report
    )
}

/** At most three reports; no file names, source URIs or tag values are recorded. IO owner only. */
internal class ScanDiagnosticStore(private val preferences: SharedPreferences) {
    fun load(): ScanDiagnosticHistory = try {
        val root = JSONObject(preferences.getString("reports_v1", null) ?: "{}")
        fun report(key: String): ScanDiagnosticReport? = root.optJSONObject(key)?.let {
            ScanDiagnosticReport(it.getString("id"), it.getInt("added"), it.getString("text"), it.optLong("elapsedMillis", 0))
        }
        ScanDiagnosticHistory(report("firstImport"), report("latestImport"), report("latestScan"))
    } catch (_: Exception) { ScanDiagnosticHistory() }

    fun save(history: ScanDiagnosticHistory): Boolean = try {
        val root = JSONObject()
        fun put(key: String, report: ScanDiagnosticReport?) {
            if (report != null) root.put(key, JSONObject().put("id", report.id)
                .put("added", report.added).put("text", report.text).put("elapsedMillis", report.elapsedMillis))
        }
        put("firstImport", history.firstImport)
        put("latestImport", history.latestImport)
        put("latestScan", history.latestScan)
        preferences.edit().putString("reports_v1", root.toString()).commit()
    } catch (_: Exception) { false }
}
