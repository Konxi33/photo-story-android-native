package com.konxi.photostory.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * SQLite 直连（不用 Room）：原生端唯一的数据落点是系统自带的 SQLite，
 * 没有任何 JS/WebView 参与。用 SQLiteOpenHelper 手写 schema，
 * 图省掉注解处理器的编译时间和一个几百 KB 的依赖。
 *
 * 表结构对齐 web 版的 schema.ts：projects / photos / assets / kv。
 * 图片二进制不进数据库，只在 assets 目录放文件，库里存路径。
 */
class Db(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    companion object {
        const val NAME = "photo_story.db"
        const val VERSION = 1
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE projects (
                id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                coverPhotoId TEXT,
                note TEXT
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE photos (
                id TEXT PRIMARY KEY NOT NULL,
                projectId TEXT NOT NULL,
                fileName TEXT NOT NULL,
                createdAt INTEGER NOT NULL,
                takenAt INTEGER,
                sortOrder INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'new',
                selected INTEGER NOT NULL DEFAULT 0,
                score INTEGER,
                sharpness INTEGER,
                exposure INTEGER,
                contrast INTEGER,
                colorfulness INTEGER,
                title TEXT,
                story TEXT,
                note TEXT,
                originalPath TEXT NOT NULL,
                previewPath TEXT,
                width INTEGER NOT NULL DEFAULT 0,
                height INTEGER NOT NULL DEFAULT 0,
                deletedAt INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_photos_project ON photos(projectId, sortOrder)")
        db.execSQL("CREATE INDEX idx_photos_deleted ON photos(deletedAt)")

        db.execSQL(
            """
            CREATE TABLE chapters (
                id TEXT PRIMARY KEY NOT NULL,
                projectId TEXT NOT NULL,
                title TEXT NOT NULL,
                intro TEXT NOT NULL DEFAULT '',
                sortOrder INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_chapters_project ON chapters(projectId, sortOrder)")

        db.execSQL(
            """
            CREATE TABLE chapter_photos (
                chapterId TEXT NOT NULL,
                photoId TEXT NOT NULL,
                sortOrder INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (chapterId, photoId)
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE kv (
                key TEXT PRIMARY KEY NOT NULL,
                value TEXT NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 0.2.x 阶段表结构还在动：宁可让用户手动导备份，也不写一堆半吊子迁移。
        // 一旦进入 1.0 就必须换成逐版本迁移。
        if (oldVersion < VERSION) {
            db.execSQL("DROP TABLE IF EXISTS chapter_photos")
            db.execSQL("DROP TABLE IF EXISTS chapters")
            db.execSQL("DROP TABLE IF EXISTS photos")
            db.execSQL("DROP TABLE IF EXISTS projects")
            db.execSQL("DROP TABLE IF EXISTS kv")
            onCreate(db)
        }
    }
}
