package com.aicode.core.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 70 → 71：把历史上被跳过或跨分支错位的列补齐。
 *
 * 本分支曾把自己的 `68_add_root_grants.sql` 后移到 70，把上游 68（message 生成耗时）
 * 与 69（供应商并发上限）填进空出的编号。不同发布线的数据库停在不同的版本：
 *
 * - 早期 fork 的 66 号库跳过了 `ai_providers.useResponseWebSocket`；
 * - 部分 68 号库缺 `chat_sessions.fastMode`；
 * - 升级到本版的旧库（停在 70）没有上游 68/69 新增的三列。
 *
 * SQLite 没有 `ADD COLUMN IF NOT EXISTS`，这里按列是否存在条件补列，重复执行安全。
 * Room 要在整条迁移链完成后才校验列集合，所以放在最后一条边上统一补齐。
 */
val MIGRATION_70_71 = object : Migration(70, 71) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.addColumnIfMissing(
            table = "ai_providers",
            column = "useResponseWebSocket",
            ddl = "INTEGER NOT NULL DEFAULT 0"
        )
        db.addColumnIfMissing(
            table = "ai_providers",
            column = "maxConcurrentRequests",
            ddl = "INTEGER NOT NULL DEFAULT 0"
        )
        db.addColumnIfMissing(
            table = "chat_sessions",
            column = "fastMode",
            ddl = "INTEGER NOT NULL DEFAULT 0"
        )
        db.addColumnIfMissing(table = "agent_messages", column = "ttfbMillis", ddl = "INTEGER")
        db.addColumnIfMissing(
            table = "agent_messages",
            column = "generationWindowMillis",
            ddl = "INTEGER"
        )

        db.beginTransaction()
        try {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS migration_history (" +
                    "version INTEGER PRIMARY KEY, " +
                    "script_name TEXT, " +
                    "executed_at INTEGER)"
            )
            db.execSQL(
                "INSERT OR REPLACE INTO migration_history (version, script_name, executed_at) VALUES (?, ?, ?)",
                arrayOf<Any>(71, "71_repair_skipped_columns", System.currentTimeMillis())
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

private fun SupportSQLiteDatabase.addColumnIfMissing(table: String, column: String, ddl: String) {
    if (!hasColumn(table, column)) {
        execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $ddl")
    }
}

private fun SupportSQLiteDatabase.hasColumn(table: String, column: String): Boolean =
    query("PRAGMA table_info(`$table`)").use { cursor ->
        val nameIndex = cursor.getColumnIndex("name")
        if (nameIndex < 0) return@use false
        generateSequence { if (cursor.moveToNext()) cursor.getString(nameIndex) else null }
            .any { it == column }
    }
