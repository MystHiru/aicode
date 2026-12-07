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
 *
 * 该迁移已随 `v1.14.0-fork.1` 发布，内容冻结；后续修正只能新增迁移。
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

/**
 * 71 → 72：统一带默认值列的默认值。
 *
 * 从其他分支（含第三方 fork）复用同一数据库的库，列虽然存在，但建表时没写 DEFAULT，
 * 而实体声明了 `@ColumnInfo(defaultValue = "0")`，Room 校验会因默认值不一致拒绝启动。
 * SQLite 不支持修改已有列的默认值，只能重建表把定义改写一致，数据按列名原样搬过去。
 *
 * 列缺失由 71 负责补；这里只需处理「列存在但缺默认值」这一种。
 */
val MIGRATION_71_72 = object : Migration(71, 72) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.beginTransaction()
        try {
            db.ensureColumnDefault(table = "chat_sessions", column = "fastMode", defaultLiteral = "0")
            db.ensureColumnDefault(table = "ai_providers", column = "useResponseWebSocket", defaultLiteral = "0")
            db.ensureColumnDefault(table = "ai_providers", column = "maxConcurrentRequests", defaultLiteral = "0")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS migration_history (" +
                    "version INTEGER PRIMARY KEY, " +
                    "script_name TEXT, " +
                    "executed_at INTEGER)"
            )
            db.execSQL(
                "INSERT OR REPLACE INTO migration_history (version, script_name, executed_at) VALUES (?, ?, ?)",
                arrayOf<Any>(72, "72_align_column_defaults", System.currentTimeMillis())
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

/**
 * 72 → 73：补齐旧 fork 与上游移植预览包同号异构时缺失的表；
 * 同时补齐更早的 fork 占用过 64 号迁移而跳过的工作流列。
 * 已有表和行保持原样，由 Room 在迁移完成后重新校验。
 */
val MIGRATION_72_73 = object : Migration(72, 73) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val statements = buildList {
            if (!db.hasColumn("chat_sessions", "workflowId")) {
                add("ALTER TABLE chat_sessions ADD COLUMN workflowId TEXT DEFAULT NULL")
            }
            if (!db.hasColumn("chat_sessions", "workflowState")) {
                add("ALTER TABLE chat_sessions ADD COLUMN workflowState TEXT DEFAULT NULL")
            }
            add(
                """CREATE TABLE IF NOT EXISTS root_grants (
                    id TEXT NOT NULL PRIMARY KEY,
                    realPath TEXT NOT NULL,
                    operation TEXT NOT NULL,
                    scope TEXT NOT NULL,
                    createdAt INTEGER NOT NULL,
                    revocable INTEGER NOT NULL DEFAULT 1
                )""".trimIndent()
            )
            add(
                "CREATE UNIQUE INDEX IF NOT EXISTS index_root_grants_realPath_operation " +
                    "ON root_grants (realPath, operation)"
            )
        }
        FileMigration(73, "73_align_fork_schema", statements).migrate(db)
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

/**
 * 列已存在但没有默认值时重建表，把定义改写成带默认值。
 *
 * 列缺失或默认值已存在时直接返回，保证迁移可重复执行。索引在重建后按原样恢复。
 */
private fun SupportSQLiteDatabase.ensureColumnDefault(
    table: String,
    column: String,
    defaultLiteral: String
) {
    if (!hasColumn(table, column)) return
    if (columnDefault(table, column) != null) return

    val tableSql = query(
        "SELECT sql FROM sqlite_master WHERE type='table' AND name=?",
        arrayOf(table)
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: return

    // 列定义形如 `fastMode` INTEGER NOT NULL；只在类型声明后补 DEFAULT，避免误改其他列。
    val columnPattern = Regex(
        "(`" + Regex.escape(column) + "`\\s+[A-Za-z]+(?:\\s+NOT\\s+NULL)?)",
        RegexOption.IGNORE_CASE
    )
    val match = columnPattern.find(tableSql) ?: return
    val patchedSql = tableSql.replaceRange(match.range, "${match.value} DEFAULT $defaultLiteral")

    val tmp = "${table}__migration_tmp"
    val tmpSql = patchedSql.replaceFirst(
        Regex("CREATE\\s+TABLE\\s+(IF\\s+NOT\\s+EXISTS\\s+)?`?" + Regex.escape(table) + "`?", RegexOption.IGNORE_CASE),
        "CREATE TABLE `$tmp`"
    )
    val columns = columnNames(table).joinToString(", ") { "`$it`" }
    val indexSql = query(
        "SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name=? AND sql IS NOT NULL",
        arrayOf(table)
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    execSQL("DROP TABLE IF EXISTS `$tmp`")
    execSQL(tmpSql)
    execSQL("INSERT INTO `$tmp` ($columns) SELECT $columns FROM `$table`")
    execSQL("DROP TABLE `$table`")
    execSQL("ALTER TABLE `$tmp` RENAME TO `$table`")
    indexSql.forEach(::execSQL)
}

private fun SupportSQLiteDatabase.columnDefault(table: String, column: String): String? =
    query("SELECT dflt_value FROM pragma_table_info('$table') WHERE name = '$column'").use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        cursor.getString(0)
    }

private fun SupportSQLiteDatabase.columnNames(table: String): List<String> =
    query("PRAGMA table_info(`$table`)").use { cursor ->
        val nameIndex = cursor.getColumnIndex("name")
        if (nameIndex < 0) return@use emptyList()
        buildList { while (cursor.moveToNext()) add(cursor.getString(nameIndex)) }
    }