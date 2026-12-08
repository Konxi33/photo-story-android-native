package com.konxi.photostory.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.util.UUID

/**
 * 数据仓库：所有读写都走这里，UI 只认这层的返回值。
 * 每个方法自己开关游标，不做连接池——手机上的并发量到不了需要池子的程度。
 */
class Repo(private val db: Db) {

    private fun r() = db.readableDatabase
    private fun w() = db.writableDatabase

    /* ------------------------------------------------------------------ 项目 */

    fun listProjects(): List<ProjectSummary> {
        val out = ArrayList<ProjectSummary>()
        r().rawQuery(
            """
            SELECT p.id, p.name, p.createdAt, p.updatedAt, p.coverPhotoId, p.note,
                   (SELECT q.id FROM photos q WHERE q.projectId = p.id AND q.deletedAt IS NULL
                      ORDER BY q.sortOrder ASC LIMIT 1) AS firstPhotoId,
                   (SELECT COUNT(*) FROM photos z WHERE z.projectId = p.id AND z.deletedAt IS NULL) AS aliveCount,
                   (SELECT COUNT(*) FROM photos z WHERE z.projectId = p.id AND z.deletedAt IS NULL AND z.status = 'scored') AS aliveScored,
                   (SELECT COUNT(*) FROM photos z WHERE z.projectId = p.id AND z.deletedAt IS NULL AND z.selected = 1) AS alivePicked,
                   (SELECT COUNT(*) FROM photos z WHERE z.projectId = p.id AND z.deletedAt IS NULL AND z.status = 'failed') AS aliveFailed,
                   (SELECT COUNT(*) FROM photos z WHERE z.id = p.coverPhotoId AND z.deletedAt IS NULL) AS coverAlive,
                   (SELECT COALESCE(q.previewPath, q.originalPath) FROM photos q
                      WHERE q.id = p.coverPhotoId AND q.deletedAt IS NULL) AS coverPath,
                   (SELECT COALESCE(q.previewPath, q.originalPath) FROM photos q
                      WHERE q.projectId = p.id AND q.deletedAt IS NULL
                      ORDER BY q.sortOrder ASC LIMIT 1) AS firstPath
            FROM projects p
            ORDER BY p.updatedAt DESC
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val project = Project(
                    id = c.str("id"),
                    name = c.str("name"),
                    createdAt = c.long("createdAt"),
                    updatedAt = c.long("updatedAt"),
                    coverPhotoId = c.strOrNull("coverPhotoId"),
                    note = c.strOrNull("note"),
                )
                // 封面那张被删了、或压根没设封面时，用第一张照片顶上。
                // 否则项目卡永远是一块灰占位，看起来像图片没加载出来。
                val coverAlive = c.long("coverAlive")
                val coverPath = if (coverAlive > 0) c.strOrNull("coverPath") else c.strOrNull("firstPath")
                out += ProjectSummary(
                    project = project,
                    photoCount = c.long("aliveCount").toInt(),
                    scoredCount = c.long("aliveScored").toInt(),
                    selectedCount = c.long("alivePicked").toInt(),
                    failedCount = c.long("aliveFailed").toInt(),
                    coverPath = coverPath,
                )
            }
        }
        return out
    }

    fun getProject(id: String): Project? =
        r().rawQuery("SELECT * FROM projects WHERE id = ?", arrayOf(id)).use { c ->
            if (!c.moveToFirst()) null else Project(
                id = c.str("id"),
                name = c.str("name"),
                createdAt = c.long("createdAt"),
                updatedAt = c.long("updatedAt"),
                coverPhotoId = c.strOrNull("coverPhotoId"),
                note = c.strOrNull("note"),
            )
        }

    fun createProject(name: String): Project {
        val now = System.currentTimeMillis()
        val project = Project(newId(), name.trim().ifBlank { "未命名项目" }, now, now)
        val cv = ContentValues().apply {
            put("id", project.id)
            put("name", project.name)
            put("createdAt", project.createdAt)
            put("updatedAt", project.updatedAt)
        }
        w().insertOrThrow("projects", null, cv)
        return project
    }

    fun renameProject(id: String, name: String) {
        val cv = ContentValues().apply {
            put("name", name.trim().ifBlank { "未命名项目" })
            put("updatedAt", System.currentTimeMillis())
        }
        w().update("projects", cv, "id = ?", arrayOf(id))
    }

    fun setCover(projectId: String, photoId: String?) {
        val cv = ContentValues().apply {
            put("coverPhotoId", photoId)
            put("updatedAt", System.currentTimeMillis())
        }
        w().update("projects", cv, "id = ?", arrayOf(projectId))
    }

    fun touchProject(id: String) {
        val cv = ContentValues().apply { put("updatedAt", System.currentTimeMillis()) }
        w().update("projects", cv, "id = ?", arrayOf(id))
    }

    /** 删项目 = 删它的照片行 + 章节；图片文件由调用方按返回的路径清掉 */
    fun deleteProject(id: String): List<String> {
        val paths = ArrayList<String>()
        r().rawQuery("SELECT originalPath, previewPath FROM photos WHERE projectId = ?", arrayOf(id)).use { c ->
            while (c.moveToNext()) {
                paths += c.str("originalPath")
                c.strOrNull("previewPath")?.let { paths += it }
            }
        }
        w().delete("projects", "id = ?", arrayOf(id))
        w().delete("photos", "projectId = ?", arrayOf(id))
        w().delete("chapter_photos", "chapterId IN (SELECT id FROM chapters WHERE projectId = ?)", arrayOf(id))
        w().delete("chapters", "projectId = ?", arrayOf(id))
        return paths
    }

    /* ------------------------------------------------------------------ 照片 */

    fun listPhotos(projectId: String, includeDeleted: Boolean = false): List<Photo> {
        val where = if (includeDeleted) "projectId = ?" else "projectId = ? AND deletedAt IS NULL"
        val out = ArrayList<Photo>()
        r().rawQuery(
            "SELECT * FROM photos WHERE $where ORDER BY sortOrder ASC, createdAt ASC",
            arrayOf(projectId),
        ).use { c ->
            while (c.moveToNext()) out += c.toPhoto()
        }
        return out
    }

    fun getPhoto(id: String): Photo? =
        r().rawQuery("SELECT * FROM photos WHERE id = ?", arrayOf(id)).use { c ->
            if (!c.moveToFirst()) null else c.toPhoto()
        }

    /** 全局照片列表（照片库页）：带项目名，供搜索用 */
    fun listAllPhotos(includeDeleted: Boolean = false): List<Pair<Photo, String>> {
        val where = if (includeDeleted) "" else "WHERE ph.deletedAt IS NULL"
        val out = ArrayList<Pair<Photo, String>>()
        r().rawQuery(
            """
            SELECT ph.*, p.name AS projectName FROM photos ph
            JOIN projects p ON p.id = ph.projectId
            $where
            ORDER BY ph.createdAt DESC
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) out += c.toPhoto() to c.str("projectName")
        }
        return out
    }

    fun listDeleted(): List<Pair<Photo, String>> {
        val out = ArrayList<Pair<Photo, String>>()
        r().rawQuery(
            """
            SELECT ph.*, p.name AS projectName FROM photos ph
            JOIN projects p ON p.id = ph.projectId
            WHERE ph.deletedAt IS NOT NULL
            ORDER BY ph.deletedAt DESC
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) out += c.toPhoto() to c.str("projectName")
        }
        return out
    }

    fun insertPhoto(photo: Photo) {
        w().insertOrThrow("photos", null, photo.toValues())
    }

    fun insertPhotos(photos: List<Photo>) {
        val db = w()
        db.beginTransaction()
        try {
            for (photo in photos) db.insertOrThrow("photos", null, photo.toValues())
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun updatePhoto(photo: Photo) {
        w().update("photos", photo.toValues(), "id = ?", arrayOf(photo.id))
    }

    fun nextSortOrder(projectId: String): Long =
        r().rawQuery("SELECT MAX(sortOrder) FROM photos WHERE projectId = ?", arrayOf(projectId)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) + 1 else 0L
        }

    fun softDelete(ids: List<String>) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = w()
        db.beginTransaction()
        try {
            for (id in ids) {
                db.execSQL("UPDATE photos SET deletedAt = ? WHERE id = ?", arrayOf(now, id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun restore(ids: List<String>) {
        if (ids.isEmpty()) return
        val db = w()
        db.beginTransaction()
        try {
            for (id in ids) db.execSQL("UPDATE photos SET deletedAt = NULL WHERE id = ?", arrayOf(id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 彻底删除：返回要清的图片文件 */
    fun purge(ids: List<String>): List<String> {
        val paths = ArrayList<String>()
        if (ids.isEmpty()) return paths
        val db = w()
        db.beginTransaction()
        try {
            for (id in ids) {
                r().rawQuery("SELECT originalPath, previewPath FROM photos WHERE id = ?", arrayOf(id)).use { c ->
                    if (c.moveToFirst()) {
                        paths += c.str("originalPath")
                        c.strOrNull("previewPath")?.let { paths += it }
                    }
                }
                db.delete("chapter_photos", "photoId = ?", arrayOf(id))
                db.delete("photos", "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return paths
    }

    fun purgeAllDeleted(): List<String> {
        val ids = r().rawQuery("SELECT id FROM photos WHERE deletedAt IS NOT NULL", null).use { c ->
            val list = ArrayList<String>()
            while (c.moveToNext()) list += c.getString(0)
            list
        }
        return purge(ids)
    }

    fun setSelected(ids: List<String>, selected: Boolean) {
        if (ids.isEmpty()) return
        val v = if (selected) 1 else 0
        val db = w()
        db.beginTransaction()
        try {
            for (id in ids) db.execSQL("UPDATE photos SET selected = ? WHERE id = ?", arrayOf(v, id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun reorder(projectId: String, orderedIds: List<String>) {
        val db = w()
        db.beginTransaction()
        try {
            orderedIds.forEachIndexed { index, id ->
                db.execSQL("UPDATE photos SET sortOrder = ? WHERE id = ?", arrayOf(index.toLong(), id))
            }
            db.execSQL("UPDATE projects SET updatedAt = ? WHERE id = ?", arrayOf(System.currentTimeMillis(), projectId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /* ------------------------------------------------------------------ 章节 */

    fun listChapters(projectId: String): List<Chapter> {
        val out = ArrayList<Chapter>()
        r().rawQuery(
            "SELECT * FROM chapters WHERE projectId = ? ORDER BY sortOrder ASC",
            arrayOf(projectId),
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.str("id")
                out += Chapter(
                    id = id,
                    projectId = projectId,
                    title = c.str("title"),
                    intro = c.str("intro"),
                    sortOrder = c.long("sortOrder"),
                    photoIds = chapterPhotoIds(id),
                )
            }
        }
        return out
    }

    private fun chapterPhotoIds(chapterId: String): List<String> =
        r().rawQuery(
            "SELECT photoId FROM chapter_photos WHERE chapterId = ? ORDER BY sortOrder ASC",
            arrayOf(chapterId),
        ).use { c ->
            val list = ArrayList<String>()
            while (c.moveToNext()) list += c.getString(0)
            list
        }

    fun saveChapter(chapter: Chapter) {
        val db = w()
        db.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("id", chapter.id)
                put("projectId", chapter.projectId)
                put("title", chapter.title)
                put("intro", chapter.intro)
                put("sortOrder", chapter.sortOrder)
            }
            db.insertWithOnConflict("chapters", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("chapter_photos", "chapterId = ?", arrayOf(chapter.id))
            chapter.photoIds.forEachIndexed { index, photoId ->
                val link = ContentValues().apply {
                    put("chapterId", chapter.id)
                    put("photoId", photoId)
                    put("sortOrder", index.toLong())
                }
                db.insertWithOnConflict("chapter_photos", null, link, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteChapter(id: String) {
        w().delete("chapter_photos", "chapterId = ?", arrayOf(id))
        w().delete("chapters", "id = ?", arrayOf(id))
    }

    /** 照片被删/被移走后，章节里不能留下指向空气的条目 */
    fun pruneChapters(projectId: String) {
        val alive = listPhotos(projectId).map { it.id }.toSet()
        for (chapter in listChapters(projectId)) {
            val kept = chapter.photoIds.filter { it in alive }
            if (kept.size != chapter.photoIds.size) saveChapter(chapter.copy(photoIds = kept))
        }
    }

    /* ------------------------------------------------------------------ KV */

    fun getKv(key: String): String? =
        r().rawQuery("SELECT value FROM kv WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    fun setKv(key: String, value: String) {
        val cv = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        w().insertWithOnConflict("kv", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /* ------------------------------------------------------------------ 统计 */

    data class Usage(val photoCount: Int, val deletedCount: Int, val bytes: Long, val projectCount: Int)

    fun usage(): Usage {
        var photoCount = 0
        var deletedCount = 0
        r().rawQuery("SELECT COUNT(*) FROM photos WHERE deletedAt IS NULL", null).use { c ->
            if (c.moveToFirst()) photoCount = c.getInt(0)
        }
        r().rawQuery("SELECT COUNT(*) FROM photos WHERE deletedAt IS NOT NULL", null).use { c ->
            if (c.moveToFirst()) deletedCount = c.getInt(0)
        }
        var projectCount = 0
        r().rawQuery("SELECT COUNT(*) FROM projects", null).use { c ->
            if (c.moveToFirst()) projectCount = c.getInt(0)
        }
        val paths = ArrayList<String>()
        r().rawQuery("SELECT originalPath, previewPath FROM photos", null).use { c ->
            while (c.moveToNext()) {
                paths += c.str("originalPath")
                c.strOrNull("previewPath")?.let { paths += it }
            }
        }
        var bytes = 0L
        for (p in paths) {
            val f = java.io.File(p)
            if (f.exists()) bytes += f.length()
        }
        return Usage(photoCount, deletedCount, bytes, projectCount)
    }

    /* ------------------------------------------------------------------ 工具 */

    private fun Cursor.str(col: String): String = getString(getColumnIndexOrThrow(col)) ?: ""
    private fun Cursor.strOrNull(col: String): String? {
        val index = getColumnIndex(col)
        return if (index < 0 || isNull(index)) null else getString(index)
    }
    private fun Cursor.long(col: String): Long {
        val index = getColumnIndexOrThrow(col)
        return if (isNull(index)) 0L else getLong(index)
    }
    private fun Cursor.intOrNull(col: String): Int? {
        val index = getColumnIndexOrThrow(col)
        return if (isNull(index)) null else getInt(index)
    }

    private fun Cursor.toPhoto(): Photo = Photo(
        id = str("id"),
        projectId = str("projectId"),
        fileName = str("fileName"),
        createdAt = long("createdAt"),
        takenAt = if (isNull(getColumnIndexOrThrow("takenAt"))) null else long("takenAt"),
        sortOrder = long("sortOrder"),
        status = str("status"),
        selected = long("selected") == 1L,
        score = intOrNull("score"),
        sharpness = intOrNull("sharpness"),
        exposure = intOrNull("exposure"),
        contrast = intOrNull("contrast"),
        colorfulness = intOrNull("colorfulness"),
        title = strOrNull("title"),
        story = strOrNull("story"),
        note = strOrNull("note"),
        originalPath = str("originalPath"),
        previewPath = strOrNull("previewPath"),
        width = getInt(getColumnIndexOrThrow("width")),
        height = getInt(getColumnIndexOrThrow("height")),
        deletedAt = if (isNull(getColumnIndexOrThrow("deletedAt"))) null else long("deletedAt"),
    )

    private fun Photo.toValues(): ContentValues = ContentValues().apply {
        put("id", id)
        put("projectId", projectId)
        put("fileName", fileName)
        put("createdAt", createdAt)
        if (takenAt == null) putNull("takenAt") else put("takenAt", takenAt)
        put("sortOrder", sortOrder)
        put("status", status)
        put("selected", if (selected) 1 else 0)
        if (score == null) putNull("score") else put("score", score)
        if (sharpness == null) putNull("sharpness") else put("sharpness", sharpness)
        if (exposure == null) putNull("exposure") else put("exposure", exposure)
        if (contrast == null) putNull("contrast") else put("contrast", contrast)
        if (colorfulness == null) putNull("colorfulness") else put("colorfulness", colorfulness)
        put("title", title)
        put("story", story)
        put("note", note)
        put("originalPath", originalPath)
        put("previewPath", previewPath)
        put("width", width)
        put("height", height)
        if (deletedAt == null) putNull("deletedAt") else put("deletedAt", deletedAt)
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(20)
    }
}
