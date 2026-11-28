package com.rootindex.app.data.remote

object DatabaseSchema {
    /**
     * Design rules:
     *  - Only attempted reports exist (success / fail). A prediction is never stored.
     *  - reports is append-only history: nothing is deleted, fails included.
     *  - device_votes = max one vote per device per (model, root_type, patch bucket), always the
     *    latest result. Community numbers are COUNTed from here, so one phone can never inflate them.
     *  - persistent root uses patch_level '*'; temp root is bucketed per security patch.
     */
    val statements = listOf(
        """CREATE TABLE IF NOT EXISTS brands (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL UNIQUE)""",
        """CREATE TABLE IF NOT EXISTS models (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            brand_id INTEGER NOT NULL REFERENCES brands(id),
            model_name TEXT NOT NULL,
            device_codename TEXT NOT NULL,
            chipset TEXT,
            UNIQUE(brand_id, device_codename, model_name))""",
        """CREATE TABLE IF NOT EXISTS devices (
            device_key TEXT PRIMARY KEY,
            first_seen INTEGER NOT NULL,
            last_seen INTEGER NOT NULL)""",
        """CREATE TABLE IF NOT EXISTS reports (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            device_key TEXT NOT NULL,
            model_id INTEGER NOT NULL,
            build_fingerprint TEXT NOT NULL,
            security_patch TEXT,
            sdk_int INTEGER,
            root_type TEXT NOT NULL CHECK (root_type IN ('persistent','temp')),
            result TEXT NOT NULL CHECK (result IN ('success','fail')),
            evidence TEXT NOT NULL,
            source TEXT NOT NULL CHECK (source IN ('guided','pre_existing','self_report')),
            raw_output TEXT,
            created_at INTEGER NOT NULL)""",
        """CREATE TABLE IF NOT EXISTS device_votes (
            device_key TEXT NOT NULL,
            model_id INTEGER NOT NULL,
            root_type TEXT NOT NULL,
            patch_level TEXT NOT NULL,
            result TEXT NOT NULL,
            evidence TEXT NOT NULL,
            updated_at INTEGER NOT NULL,
            PRIMARY KEY (device_key, model_id, root_type, patch_level))""",
        "CREATE INDEX IF NOT EXISTS idx_votes_model ON device_votes(model_id)",
        "CREATE INDEX IF NOT EXISTS idx_reports_device ON reports(device_key)"
    ).map { it.trimIndent() }
}
