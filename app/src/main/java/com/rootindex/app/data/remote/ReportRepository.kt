package com.rootindex.app.data.remote

import com.rootindex.app.data.device.DeviceFingerprint
import com.rootindex.app.data.model.Bucket
import com.rootindex.app.data.model.ModelSummary
import com.rootindex.app.data.model.RootType

class ReportRepository {

    companion object {
        const val SEARCH_LIMIT = 100

        private const val MODEL_ID =
            "(SELECT m.id FROM models m JOIN brands b ON b.id = m.brand_id " +
                "WHERE b.name = ? AND m.device_codename = ? AND m.model_name = ?)"
    }

    /**
     * Stores one attempted result. [result] is "success" or "fail".
     * History row is always appended; the device's single vote for the bucket is replaced.
     */
    suspend fun submit(
        fp: DeviceFingerprint,
        rootType: RootType,
        result: String,
        evidence: String,
        source: String,
        rawOutput: String
    ) {
        DatabaseInitializer.ensure()
        val now = System.currentTimeMillis()
        val patch = if (rootType == RootType.PERSISTENT) "*" else fp.securityPatch.ifBlank { "unknown" }
        val modelArgs = listOf(fp.brandName, fp.device, fp.model)

        TursoClient.transaction(
            listOf(
                Stmt("INSERT OR IGNORE INTO brands(name) VALUES (?)", listOf(fp.brandName)),
                Stmt(
                    "INSERT OR IGNORE INTO models(brand_id, model_name, device_codename, chipset) " +
                        "SELECT id, ?, ?, ? FROM brands WHERE name = ?",
                    listOf(fp.model, fp.device, fp.hardware, fp.brandName)
                ),
                Stmt(
                    "INSERT INTO devices(device_key, first_seen, last_seen) VALUES (?, ?, ?) " +
                        "ON CONFLICT(device_key) DO UPDATE SET last_seen = excluded.last_seen",
                    listOf(fp.deviceKey, now, now)
                ),
                Stmt(
                    "INSERT INTO reports(device_key, model_id, build_fingerprint, security_patch, sdk_int, " +
                        "root_type, result, evidence, source, raw_output, created_at) " +
                        "VALUES (?, $MODEL_ID, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    listOf(fp.deviceKey) + modelArgs + listOf(
                        fp.fingerprint, fp.securityPatch, fp.sdkInt,
                        rootType.key, result, evidence, source, rawOutput.take(8000), now
                    )
                ),
                Stmt(
                    "INSERT INTO device_votes(device_key, model_id, root_type, patch_level, result, evidence, updated_at) " +
                        "VALUES (?, $MODEL_ID, ?, ?, ?, ?, ?) " +
                        "ON CONFLICT(device_key, model_id, root_type, patch_level) DO UPDATE SET " +
                        "result = excluded.result, evidence = excluded.evidence, updated_at = excluded.updated_at",
                    listOf(fp.deviceKey) + modelArgs + listOf(rootType.key, patch, result, evidence, now)
                )
            )
        )
    }

    /** Persistent + per-patch temp buckets for one model. */
    suspend fun modelBuckets(brand: String, codename: String, model: String): List<Bucket> {
        DatabaseInitializer.ensure()
        return TursoClient.query(
            "SELECT v.root_type, v.patch_level, " +
                "SUM(CASE WHEN v.result = 'success' THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN v.result = 'fail' THEN 1 ELSE 0 END) " +
                "FROM device_votes v WHERE v.model_id = $MODEL_ID " +
                "GROUP BY v.root_type, v.patch_level",
            brand, codename, model
        ).map { Bucket(it[0]!!, it[1]!!, it[2]?.toIntOrNull() ?: 0, it[3]?.toIntOrNull() ?: 0) }
    }

    /** Models matching brand, name or codename, with the number of distinct devices that worked / failed. */
    suspend fun search(text: String, provenOnly: Boolean): List<ModelSummary> {
        DatabaseInitializer.ensure()
        // % _ and \ typed by the user are matched literally.
        val pattern = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val worked = "COUNT(DISTINCT CASE WHEN v.result = 'success' THEN v.device_key END)"
        val failed = "COUNT(DISTINCT CASE WHEN v.result = 'fail' THEN v.device_key END)"
        return TursoClient.query(
            "SELECT b.name, m.model_name, m.device_codename, $worked, $failed " +
                "FROM models m JOIN brands b ON b.id = m.brand_id " +
                "LEFT JOIN device_votes v ON v.model_id = m.id " +
                "WHERE (b.name || ' ' || m.model_name || ' ' || m.device_codename) LIKE ? ESCAPE '\\' " +
                "GROUP BY m.id " +
                (if (provenOnly) "HAVING $worked > 0 " else "") +
                "ORDER BY $worked DESC, b.name, m.model_name LIMIT $SEARCH_LIMIT",
            pattern
        ).map {
            ModelSummary(it[0]!!, it[1]!!, it[2]!!, it[3]?.toIntOrNull() ?: 0, it[4]?.toIntOrNull() ?: 0)
        }
    }
}
