package com.konxi.photostory.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 全量备份/恢复：一份 JSON 文本，不含图片二进制（图片文件路径在 JSON 里，
 * 恢复时按路径找回；路径不存在就标记为缺失，绝不崩溃）。
 *
 * 只依赖 org.json（Android SDK 自带）与 SQLite，不引入任何第三方序列化库。
 */
object Backup {
    const val FORMAT = "photo-story-backup"
    const val FORMAT_VERSION = 1

    /** 导出全部项目、照片、章节为 JSON 文本。失败抛 IllegalStateException。 */
    fun export(repo: Repo): String {
        return try {
            // 只读：listProjects / listAllPhotos / listChapters 都只发查询。
            val summaries = repo.listProjects()

            val root = JSONObject()
            root.put("format", FORMAT)
            root.put("version", FORMAT_VERSION)
            root.put("exportedAt", System.currentTimeMillis())

            val projects = JSONArray()
            for (summary in summaries) projects.put(projectToJson(summary.project))
            root.put("projects", projects)

            // listAllPhotos(includeDeleted = true) 是「全部照片（含已删除）」，
            // 比逐项目 listPhotos + listDeleted 少一轮 N+1 查询。
            val photos = JSONArray()
            for ((photo, _) in repo.listAllPhotos(includeDeleted = true)) photos.put(photoToJson(photo))
            root.put("photos", photos)

            val chapters = JSONArray()
            for (summary in summaries) {
                for (chapter in repo.listChapters(summary.project.id)) chapters.put(chapterToJson(chapter))
            }
            root.put("chapters", chapters)

            root.toString()
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("导出备份失败：${e.message ?: "未知错误"}", e)
        }
    }

    /**
     * 导入：按 id 去重合并（同 id 已存在则跳过，不覆盖用户现在的数据）。
     * 返回实际新增的项目数。JSON 不合法抛 IllegalArgumentException（消息给中文原因）。
     *
     * 比约定签名多一个 [context]：Repo 不暴露 db，而 createProject() 会自己生成新 id，
     * 那样就无法保留备份里的 id、重复导入还会翻倍。所以项目行直接用 Db 写，
     * 照片/章节仍走 Repo 的公开方法。
     */
    fun import(context: Context, repo: Repo, json: String): Int {
        // 先把整份 JSON 解析校验完，再动数据库：坏文件不会留下半截数据。
        val parsed = parse(json)

        val helper = Db(context)
        try {
            val db = helper.writableDatabase

            val knownProjects = HashSet<String>()
            db.rawQuery("SELECT id FROM projects", null).use { c ->
                while (c.moveToNext()) knownProjects.add(c.getString(0))
            }
            val knownPhotos = HashSet<String>()
            db.rawQuery("SELECT id FROM photos", null).use { c ->
                while (c.moveToNext()) knownPhotos.add(c.getString(0))
            }
            val knownChapters = HashSet<String>()
            db.rawQuery("SELECT id FROM chapters", null).use { c ->
                while (c.moveToNext()) knownChapters.add(c.getString(0))
            }

            // 1) 项目：保留原 id，才能让照片、章节和重复导入都对得上。
            var addedProjects = 0
            for (project in parsed.projects) {
                if (project.id in knownProjects) continue
                val cv = ContentValues().apply {
                    put("id", project.id)
                    put("name", project.name)
                    put("createdAt", project.createdAt)
                    put("updatedAt", project.updatedAt)
                    if (project.coverPhotoId == null) putNull("coverPhotoId") else put("coverPhotoId", project.coverPhotoId)
                    if (project.note == null) putNull("note") else put("note", project.note)
                }
                db.insertOrThrow("projects", null, cv)
                knownProjects += project.id
                addedProjects++
            }

            // 2) 照片：id 已存在就跳过；所属项目不存在（备份不完整）也跳过，不留孤儿行。
            for (photo in parsed.photos) {
                if (photo.id in knownPhotos) continue
                if (photo.projectId !in knownProjects) continue
                try {
                    repo.insertPhoto(photo)
                } catch (e: SQLiteConstraintException) {
                    // 极端并发下同 id 刚被写进去，当作已存在处理
                    knownPhotos += photo.id
                    continue
                } catch (e: Exception) {
                    throw IllegalStateException("导入照片失败（${photo.fileName}）：${e.message ?: "未知错误"}", e)
                }
                knownPhotos += photo.id
            }

            // 3) 章节：saveChapter 是 REPLACE 语义，会覆盖同 id 的现有章节，
            //    所以必须先查重，保证「不覆盖用户现在的数据」。
            for (chapter in parsed.chapters) {
                if (chapter.id in knownChapters) continue
                if (chapter.projectId !in knownProjects) continue
                try {
                    repo.saveChapter(chapter)
                } catch (e: Exception) {
                    throw IllegalStateException("导入章节失败（${chapter.title}）：${e.message ?: "未知错误"}", e)
                }
                knownChapters += chapter.id
            }

            return addedProjects
        } finally {
            try {
                helper.close()
            } catch (e: Exception) {
                // 关不掉也不影响已经写入的数据
            }
        }
    }

    /* ------------------------------------------------------------- 导出：模型 → JSON */

    private fun projectToJson(project: Project): JSONObject = JSONObject().apply {
        put("id", project.id)
        put("name", project.name)
        put("createdAt", project.createdAt)
        put("updatedAt", project.updatedAt)
        putNullable("coverPhotoId", project.coverPhotoId)
        putNullable("note", project.note)
    }

    private fun photoToJson(photo: Photo): JSONObject = JSONObject().apply {
        put("id", photo.id)
        put("projectId", photo.projectId)
        put("fileName", photo.fileName)
        put("createdAt", photo.createdAt)
        putNullable("takenAt", photo.takenAt)
        put("sortOrder", photo.sortOrder)
        put("status", photo.status)
        put("selected", photo.selected)
        putNullable("score", photo.score)
        putNullable("sharpness", photo.sharpness)
        putNullable("exposure", photo.exposure)
        putNullable("contrast", photo.contrast)
        putNullable("colorfulness", photo.colorfulness)
        putNullable("title", photo.title)
        putNullable("story", photo.story)
        putNullable("note", photo.note)
        put("originalPath", photo.originalPath)
        putNullable("previewPath", photo.previewPath)
        put("width", photo.width)
        put("height", photo.height)
        putNullable("deletedAt", photo.deletedAt)
    }

    private fun chapterToJson(chapter: Chapter): JSONObject = JSONObject().apply {
        put("id", chapter.id)
        put("projectId", chapter.projectId)
        put("title", chapter.title)
        put("intro", chapter.intro)
        put("sortOrder", chapter.sortOrder)
        put("photoIds", JSONArray().apply { chapter.photoIds.forEach { put(it) } })
    }

    private fun JSONObject.putNullable(key: String, value: Any?) {
        put(key, value ?: JSONObject.NULL)
    }

    /* ------------------------------------------------------------- 导入：JSON → 模型 */

    private class Parsed(
        val projects: List<Project>,
        val photos: List<Photo>,
        val chapters: List<Chapter>,
    )

    private fun parse(json: String): Parsed {
        val root = try {
            JSONObject(json)
        } catch (e: JSONException) {
            throw IllegalArgumentException("备份文件不是合法的 JSON，无法解析", e)
        }

        val format = root.str("format")
        val version = root.optInt("version", -1)
        if (format != FORMAT || version != FORMAT_VERSION) {
            throw IllegalArgumentException("这不是照片故事的备份文件")
        }

        val projectsJson = root.optJSONArray("projects")
            ?: throw IllegalArgumentException("备份文件里没有项目数据（projects）")
        val photosJson = root.optJSONArray("photos")
            ?: throw IllegalArgumentException("备份文件里没有照片数据（photos）")
        val chaptersJson = root.optJSONArray("chapters")
            ?: throw IllegalArgumentException("备份文件里没有章节数据（chapters）")

        val projects = ArrayList<Project>(projectsJson.length())
        for (i in 0 until projectsJson.length()) {
            val obj = projectsJson.optJSONObject(i)
                ?: throw IllegalArgumentException("备份文件里第 ${i + 1} 个项目格式不对")
            val id = obj.str("id").trim()
            if (id.isEmpty()) throw IllegalArgumentException("备份文件里第 ${i + 1} 个项目缺少 id")
            val name = obj.str("name").trim().ifBlank { "未命名项目" }
            val createdAt = obj.optLong("createdAt", 0L).takeIf { it > 0L } ?: System.currentTimeMillis()
            val updatedAt = obj.optLong("updatedAt", 0L).takeIf { it > 0L } ?: createdAt
            projects += Project(
                id = id,
                name = name,
                createdAt = createdAt,
                updatedAt = updatedAt,
                coverPhotoId = obj.optStringOrNull("coverPhotoId"),
                note = obj.optStringOrNull("note"),
            )
        }

        val photos = ArrayList<Photo>(photosJson.length())
        for (i in 0 until photosJson.length()) {
            val obj = photosJson.optJSONObject(i)
                ?: throw IllegalArgumentException("备份文件里第 ${i + 1} 张照片格式不对")
            val id = obj.str("id").trim()
            if (id.isEmpty()) throw IllegalArgumentException("备份文件里第 ${i + 1} 张照片缺少 id")
            val projectId = obj.str("projectId").trim()
            if (projectId.isEmpty()) throw IllegalArgumentException("备份文件里第 ${i + 1} 张照片缺少 projectId")
            val originalPath = obj.str("originalPath").trim()
            if (originalPath.isEmpty()) {
                throw IllegalArgumentException("备份文件里第 ${i + 1} 张照片缺少 originalPath")
            }
            val status = obj.str("status", Photo.STATUS_NEW).let {
                if (it == Photo.STATUS_SCORED || it == Photo.STATUS_FAILED) it else Photo.STATUS_NEW
            }
            photos += Photo(
                id = id,
                projectId = projectId,
                fileName = obj.str("fileName"),
                createdAt = obj.optLong("createdAt", 0L).takeIf { it > 0L } ?: System.currentTimeMillis(),
                takenAt = obj.optLongOrNull("takenAt"),
                sortOrder = obj.optLong("sortOrder", 0L),
                status = status,
                selected = obj.optBoolean("selected", false),
                score = obj.optIntOrNull("score"),
                sharpness = obj.optIntOrNull("sharpness"),
                exposure = obj.optIntOrNull("exposure"),
                contrast = obj.optIntOrNull("contrast"),
                colorfulness = obj.optIntOrNull("colorfulness"),
                title = obj.optStringOrNull("title"),
                story = obj.optStringOrNull("story"),
                note = obj.optStringOrNull("note"),
                originalPath = originalPath,
                previewPath = obj.optStringOrNull("previewPath"),
                width = obj.optInt("width", 0),
                height = obj.optInt("height", 0),
                deletedAt = obj.optLongOrNull("deletedAt"),
            )
        }

        val chapters = ArrayList<Chapter>(chaptersJson.length())
        for (i in 0 until chaptersJson.length()) {
            val obj = chaptersJson.optJSONObject(i)
                ?: throw IllegalArgumentException("备份文件里第 ${i + 1} 个章节格式不对")
            val id = obj.str("id").trim()
            if (id.isEmpty()) throw IllegalArgumentException("备份文件里第 ${i + 1} 个章节缺少 id")
            val projectId = obj.str("projectId").trim()
            if (projectId.isEmpty()) throw IllegalArgumentException("备份文件里第 ${i + 1} 个章节缺少 projectId")
            val idsJson = obj.optJSONArray("photoIds")
            val photoIds = ArrayList<String>(idsJson?.length() ?: 0)
            if (idsJson != null) {
                for (k in 0 until idsJson.length()) {
                    val photoId = idsJson.str(k).trim()
                    if (photoId.isNotEmpty()) photoIds += photoId
                }
            }
            chapters += Chapter(
                id = id,
                projectId = projectId,
                title = obj.str("title"),
                intro = obj.str("intro"),
                sortOrder = obj.optLong("sortOrder", 0L),
                photoIds = photoIds,
            )
        }

        return Parsed(projects, photos, chapters)
    }

    /* ------------------------------------------------------------- JSON 小工具 */

    /**
     * 读字符串字段。不能直接用 optString：Android 的 org.json 在字段是
     * JSONObject.NULL 时会返回字面量 "null"，会把空值写成有内容的脏数据。
     */
    private fun JSONObject.str(key: String, fallback: String = ""): String {
        if (!has(key) || isNull(key)) return fallback
        return optString(key, fallback)
    }

    /** 同理，数组里的 null 元素也不能被读成 "null" */
    private fun JSONArray.str(index: Int): String {
        if (isNull(index)) return ""
        return optString(index, "")
    }

    /** 空串也算缺失：web 版导出的可选字段可能是 "" 而不是 null。 */
    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "")
        return value.ifBlank { null }
    }

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key)

    private fun JSONObject.optLongOrNull(key: String): Long? =
        if (!has(key) || isNull(key)) null else optLong(key)
}
