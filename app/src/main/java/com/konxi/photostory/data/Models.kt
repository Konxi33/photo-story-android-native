package com.konxi.photostory.data

/**
 * 数据模型：与 web 版的 domain.ts 一一对应，但只保留原生端真正要用的字段。
 * 保持一致的意义在于：全量备份（.psbk）在两个版本之间可以互导。
 */

data class Project(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val coverPhotoId: String? = null,
    val note: String? = null,
)

/** 列表页用的轻量投影：不把每张照片都读出来 */
data class ProjectSummary(
    val project: Project,
    val photoCount: Int,
    val scoredCount: Int,
    val selectedCount: Int,
    val failedCount: Int,
    /** 封面所对应的本地图片路径（已是落盘路径，不是 photoId） */
    val coverPath: String? = null,
)

data class Photo(
    val id: String,
    val projectId: String,
    val fileName: String,
    val createdAt: Long,
    /** EXIF 里的拍摄时间；读不到时为 null，排序回落 createdAt */
    val takenAt: Long? = null,
    val sortOrder: Long = 0,
    /** new / scored / failed */
    val status: String = STATUS_NEW,
    val selected: Boolean = false,
    /** 0..100，null 表示还没打分 */
    val score: Int? = null,
    val sharpness: Int? = null,
    val exposure: Int? = null,
    val contrast: Int? = null,
    val colorfulness: Int? = null,
    val title: String? = null,
    val story: String? = null,
    val note: String? = null,
    val originalPath: String,
    val previewPath: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val deletedAt: Long? = null,
) {
    val isDeleted: Boolean get() = deletedAt != null

    companion object {
        const val STATUS_NEW = "new"
        const val STATUS_SCORED = "scored"
        const val STATUS_FAILED = "failed"
    }
}

data class Chapter(
    val id: String,
    val projectId: String,
    val title: String,
    val intro: String,
    val sortOrder: Long,
    val photoIds: List<String> = emptyList(),
)

/** 全局进度胶囊用：AI 批量任务的状态 */
data class Job(
    val id: String,
    val projectId: String,
    val label: String,
    val total: Int,
    val done: Int,
    val failed: Int = 0,
    val running: Boolean = true,
    val cancelled: Boolean = false,
)
