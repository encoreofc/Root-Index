package com.rootindex.app.data.remote

import com.rootindex.app.data.device.DeviceFingerprint
import com.rootindex.app.data.model.Bucket
import com.rootindex.app.data.model.ModelRef
import com.rootindex.app.data.model.RootType

class ReportRepository {

    private companion object {
        const val MODEL_ID =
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

        TursoClient.execute(
            listOf(
                Stmt("BEGIN"),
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
                ),
                Stmt("COMMIT")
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

    suspend fun brands(): List<Pair<String, Int>> {
        DatabaseInitializer.ensure()
        return TursoClient.query(
            "SELECT b.name, COUNT(m.id) FROM brands b LEFT JOIN models m ON m.brand_id = b.id " +
                "GROUP BY b.id ORDER BY b.name"
        ).map { it[0]!! to (it[1]?.toIntOrNull() ?: 0) }
    }

    suspend fun models(brand: String): List<ModelRef> {
        DatabaseInitializer.ensure()
        return TursoClient.query(
            "SELECT m.model_name, m.device_codename FROM models m JOIN brands b ON b.id = m.brand_id " +
                "WHERE b.name = ? ORDER BY m.model_name",
            brand
        ).map { ModelRef(it[0]!!, it[1]!!) }
    }
}
