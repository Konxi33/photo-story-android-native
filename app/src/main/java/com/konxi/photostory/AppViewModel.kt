package com.konxi.photostory

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.konxi.photostory.data.AiConfig
import com.konxi.photostory.data.Backup
import com.konxi.photostory.data.Chapter
import com.konxi.photostory.data.Db
import com.konxi.photostory.data.Job
import com.konxi.photostory.data.Photo
import com.konxi.photostory.data.Project
import com.konxi.photostory.data.ProjectSummary
import com.konxi.photostory.data.Repo
import com.konxi.photostory.export.BookPdf
import com.konxi.photostory.media.AiAnalysis
import com.konxi.photostory.media.AiClient
import com.konxi.photostory.media.ImageStore
import com.konxi.photostory.media.Scorer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 偏好设置：存 SharedPreferences，不进数据库（读得比数据库快，且卸载即清） */
data class Prefs(
    val fontStep: Int = 0,
    val dark: Boolean = false,
) {
    companion object {
        private const val FILE = "ps-settings"
        private const val KEY_FONT = "fontStep"
        private const val KEY_DARK = "dark"

        fun load(context: Context): Prefs {
            val sp = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            return Prefs(
                fontStep = sp.getInt(KEY_FONT, 0),
                dark = sp.getBoolean(KEY_DARK, false),
            )
        }

        fun save(context: Context, prefs: Prefs) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putInt(KEY_FONT, prefs.fontStep)
                .putBoolean(KEY_DARK, prefs.dark)
                .apply()
        }
    }
}

/** 一条「刚删掉、还能撤回」的记录 */
data class UndoSlot(val ids: List<String>, val label: String, val projectId: String?)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val context: Context get() = getApplication()

    val repo = Repo(Db(context))
    val images = ImageStore(context)

    private val _prefs = MutableStateFlow(Prefs.load(context))
    val prefsFlow: StateFlow<Prefs> = _prefs.asStateFlow()
    val prefs: Prefs get() = _prefs.value

    private val _projects = MutableStateFlow<List<ProjectSummary>>(emptyList())
    val projects: StateFlow<List<ProjectSummary>> = _projects.asStateFlow()

    private val _allPhotos = MutableStateFlow<List<Pair<Photo, String>>>(emptyList())
    val allPhotos: StateFlow<List<Pair<Photo, String>>> = _allPhotos.asStateFlow()

    private val _job = MutableStateFlow<Job?>(null)
    val job: StateFlow<Job?> = _job.asStateFlow()

    private val _undo = MutableStateFlow<UndoSlot?>(null)
    val undo: StateFlow<UndoSlot?> = _undo.asStateFlow()

    private val _usage = MutableStateFlow(Repo.Usage(0, 0, 0L, 0))
    val usage: StateFlow<Repo.Usage> = _usage.asStateFlow()

    init {
        refreshAll()
    }

    /* ------------------------------------------------------------ 刷新 */

    fun refreshAll() {
        viewModelScope.launch {
            val projects = withContext(Dispatchers.IO) { repo.listProjects() }
            val photos = withContext(Dispatchers.IO) { repo.listAllPhotos() }
            val usage = withContext(Dispatchers.IO) { repo.usage() }
            _projects.value = projects
            _allPhotos.value = photos
            _usage.value = usage
        }
    }

    fun refreshProjects() {
        viewModelScope.launch {
            _projects.value = withContext(Dispatchers.IO) { repo.listProjects() }
            _usage.value = withContext(Dispatchers.IO) { repo.usage() }
        }
    }

    fun refreshPhotos() {
        viewModelScope.launch {
            _allPhotos.value = withContext(Dispatchers.IO) { repo.listAllPhotos() }
        }
    }

    /* ------------------------------------------------------------ 偏好 */

    fun setFontStep(step: Int) = updatePrefs(_prefs.value.copy(fontStep = step.coerceIn(0, 3)))

    fun setDark(dark: Boolean) = updatePrefs(_prefs.value.copy(dark = dark))

    private fun updatePrefs(next: Prefs) {
        _prefs.value = next
        Prefs.save(context, next)
    }

    /* ------------------------------------------------------------ 项目 */

    fun createProject(name: String): String {
        val project = repo.createProject(name)
        refreshAll()
        return project.id
    }

    fun renameProject(id: String, name: String) {
        repo.renameProject(id, name)
        refreshProjects()
    }

    fun deleteProject(id: String) {
        val paths = repo.deleteProject(id)
        images.deleteFiles(paths)
        refreshAll()
    }

    /* ------------------------------------------------------------ 导入 */

    /**
     * 导入相册选中的图片。逐张处理并在过程中刷新进度，
     * 让用户看到「12/40」而不是一个不动的转圈 —— 相册里几百张时这点很要紧。
     */
    fun importPhotos(projectId: String, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _job.value = Job(
                id = "import",
                projectId = projectId,
                label = "导入照片",
                total = uris.size,
                done = 0,
            )
            var done = 0
            var failed = 0
            withContext(Dispatchers.IO) {
                var order = repo.nextSortOrder(projectId)
                for (uri in uris) {
                    if (jobCancelled()) break
                    val photoId = Repo.newId()
                    val imported = images.import(uri, photoId)
                    if (imported == null) {
                        failed++
                    } else {
                        repo.insertPhoto(
                            Photo(
                                id = photoId,
                                projectId = projectId,
                                fileName = imported.fileName,
                                createdAt = System.currentTimeMillis(),
                                takenAt = imported.takenAt,
                                sortOrder = order++,
                                originalPath = imported.originalPath,
                                previewPath = imported.previewPath,
                                width = imported.width,
                                height = imported.height,
                            ),
                        )
                    }
                    done++
                    _job.value = _job.value?.copy(done = done, failed = failed)
                }
                repo.touchProject(projectId)
            }
            _job.value = null
            refreshAll()
        }
    }

    /* ------------------------------------------------------------ 评分 */

    /** 对一批照片做本地评分；只处理还没打分的，已打分的重跑会覆盖 */
    fun scorePhotos(photos: List<Photo>, force: Boolean = false) {
        val targets = if (force) photos else photos.filter { it.score == null || it.status == Photo.STATUS_NEW }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            _job.value = Job(
                id = "score",
                projectId = targets.first().projectId,
                label = "本地评分",
                total = targets.size,
                done = 0,
            )
            var done = 0
            var failed = 0
            withContext(Dispatchers.IO) {
                for (photo in targets) {
                    if (jobCancelled()) break
                    val path = photo.previewPath ?: photo.originalPath
                    val bitmap = images.readBitmap(path, 900)
                    val result = if (bitmap == null) null else Scorer.score(bitmap)
                    bitmap?.recycle()
                    if (result == null) {
                        failed++
                        repo.updatePhoto(photo.copy(status = Photo.STATUS_FAILED))
                    } else {
                        repo.updatePhoto(
                            photo.copy(
                                status = Photo.STATUS_SCORED,
                                score = result.overall.toInt(),
                                sharpness = result.breakdown.technique.toInt(),
                                exposure = result.breakdown.lighting.toInt(),
                                contrast = result.breakdown.composition.toInt(),
                                colorfulness = result.breakdown.color.toInt(),
                                note = result.advice.firstOrNull(),
                            ),
                        )
                    }
                    done++
                    _job.value = _job.value?.copy(done = done, failed = failed)
                }
            }
            _job.value = null
            refreshAll()
        }
    }

    fun cancelJob() {
        val current = _job.value ?: return
        _job.value = current.copy(running = false, cancelled = true)
        // 协程体每轮都会调 jobCancelled()；下一轮看到就收尾。
        // 注意不要在这里 job.cancel() —— 那会把「已处理几张」的状态一起扔掉。
    }

    /** 任务是否已被用户叫停。每一轮循环开头都要看一眼 */
    private fun jobCancelled(): Boolean = _job.value?.cancelled == true

    fun jobActive(): Boolean = _job.value != null && _job.value!!.running

    /* ------------------------------------------------------------ AI 配置 */

    /** AI 设置：和 Prefs 一样不进数据库（备份导出时不会把 Key 一起送出去） */
    private val _aiConfig = MutableStateFlow(AiConfig.load(context))
    val aiConfig: StateFlow<AiConfig> = _aiConfig.asStateFlow()

    fun saveAiConfig(config: AiConfig) {
        AiConfig.save(context, config)
        _aiConfig.value = config
    }

    /** 连通性测试。返回给用户看的那句话，失败抛 [AiError] */
    suspend fun testAi(config: AiConfig): String = AiClient.test(config)

    private val _analyzing = MutableStateFlow<Set<String>>(emptySet())

    /** 正在被 AI 分析的照片 id 集合：界面据此显示「分析中」，不用整页转圈 */
    val analyzing: StateFlow<Set<String>> = _analyzing.asStateFlow()

    /**
     * 分析一张照片：标题、故事、标签、优点、改进、分数一起回来。
     *
     * 结果直接写回数据库，界面刷新靠 [refreshAll] —— 这样即使用户中途切页，
     * 回来时看到的就是最新的，不需要在页面里缓存一份。
     *
     * @param description 用户自己补的一句话（可选），模型会把它当作事实基础
     * @return 分析结果；失败抛 [AiError]，由界面决定怎么提示
     */
    suspend fun analyzePhoto(photo: Photo, description: String? = null): AiAnalysis {
        val config = _aiConfig.value
        if (!config.configured) {
            throw com.konxi.photostory.media.AiError("NO_KEY", "还没有填写 AI 配置")
        }
        _analyzing.value = _analyzing.value + photo.id
        try {
            val jpeg = withContext(Dispatchers.IO) { readForAi(photo.previewPath ?: photo.originalPath) }
                ?: throw com.konxi.photostory.media.AiError("PARSE", "这张照片读不出来，可能文件已丢失")
            val result = AiClient.analyze(config, jpeg, description?.takeIf { it.isNotBlank() })
            withContext(Dispatchers.IO) {
                repo.updatePhoto(
                    photo.copy(
                        title = result.title.takeIf { it.isNotBlank() } ?: photo.title,
                        story = result.story.takeIf { it.isNotBlank() } ?: photo.story,
                        // 模型给了分就用模型的（它看得懂画面语义），没给就保留本地评分
                        score = if (result.overall >= 0) result.overall.toInt() else photo.score,
                        sharpness = if (result.technique >= 0) result.technique.toInt() else photo.sharpness,
                        exposure = if (result.lighting >= 0) result.lighting.toInt() else photo.exposure,
                        contrast = if (result.composition >= 0) result.composition.toInt() else photo.contrast,
                        colorfulness = if (result.color >= 0) result.color.toInt() else photo.colorfulness,
                        status = Photo.STATUS_SCORED,
                        note = result.advice.firstOrNull() ?: photo.note,
                    ),
                )
            }
            refreshAll()
            return result
        } finally {
            _analyzing.value = _analyzing.value - photo.id
        }
    }

    /**
     * 读一张图给模型看：缩到长边 1280 的 JPEG。
     *
     * 原图动辄 4000px / 8 MB，base64 之后 11 MB —— 大多数网关直接 413。
     * 1280 已经足够模型看清构图、光线、颜色与主体。
     */
    private fun readForAi(path: String): ByteArray? {
        val bitmap = images.readBitmap(path, 1280) ?: return null
        return try {
            java.io.ByteArrayOutputStream(256 * 1024).use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                out.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    /* ------------------------------------------------------------ AI 批量 */

    /**
     * 给一个项目里还没有故事的选用照片批量跑 AI。
     *
     * 只跑「选用了的」：AI 是一次真实付费的请求，用户挑过的才是要进书的，
     * 把几百张废片都送去分析既慢又费钱。
     *
     * 进度复用全局 [Job] —— 顶部胶囊会显示，用户可以随时叫停。
     */
    fun analyzeSelected(projectId: String, redo: Boolean = false) {
        if (!_aiConfig.value.configured) return
        if (jobActive()) return
        val all = repo.listPhotos(projectId).filter { it.selected }
        val targets = if (redo) all else all.filter { it.story.isNullOrBlank() }
        if (targets.isEmpty()) return

        viewModelScope.launch {
            _job.value = Job(
                id = "ai",
                projectId = projectId,
                label = "AI 分析",
                total = targets.size,
                done = 0,
            )
            var done = 0
            var failed = 0
            for (photo in targets) {
                if (jobCancelled()) break
                try {
                    analyzePhoto(photo)
                } catch (e: Exception) {
                    // 单张失败不中断整批：一张图读不出来不该让剩下几十张都白等
                    failed++
                }
                done++
                _job.value = _job.value?.copy(done = done, failed = failed)
            }
            _job.value = null
            refreshAll()
        }
    }

    /* ------------------------------------------------------------ 备份 / PDF */

    /** 导出全量备份 JSON。失败抛 IllegalStateException */
    suspend fun buildBackupJson(): String = withContext(Dispatchers.IO) { Backup.export(repo) }

    /** 导入备份，返回新增项目数。JSON 不合法抛 IllegalArgumentException */
    suspend fun importBackup(json: String): Int {
        val added = withContext(Dispatchers.IO) { Backup.import(context, repo, json) }
        refreshAll()
        return added
    }

    /**
     * 把一本成书排成 PDF，先落到缓存目录，再交给界面另存。
     *
     * 为什么不让 BookPdf 直接写用户选的位置：PDF 生成要几秒，
     * 期间用户可能把「另存为」对话框关掉 —— 那样文件流会断在半路，
     * 留下一个只有几页的坏文件。先写缓存、成功后整份复制，就只会有「成功」或「没有文件」。
     *
     * @return 缓存里的 PDF 文件；没有可排版内容时返回 null
     */
    suspend fun buildBookPdf(projectId: String): File? = withContext(Dispatchers.IO) {
        val project = repo.getProject(projectId) ?: return@withContext null
        val photos = repo.listPhotos(projectId).filter { it.selected }
        if (photos.isEmpty()) return@withContext null
        val chapters = repo.listChapters(projectId)
        val dir = File(context.cacheDir, "book").apply { mkdirs() }
        val out = File(dir, "book-${projectId}.pdf")
        if (out.exists()) out.delete()
        BookPdf.render(context, project, chapters, photos, out)
        out
    }

    /** 建议的文件名：项目名去掉路径非法字符 + 今天日期 */
    fun suggestBookName(projectId: String): String {
        val name = repo.getProject(projectId)?.name ?: "照片故事"
        val safe = name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-").trim('-').ifBlank { "照片故事" }
        val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.CHINA)
            .format(java.util.Date(System.currentTimeMillis()))
        return "$safe-$day.pdf"
    }

    fun suggestBackupName(): String {
        val day = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.CHINA)
            .format(java.util.Date(System.currentTimeMillis()))
        return "照片故事备份-$day.json"
    }

    /* ------------------------------------------------------------ 选择/删除/撤回 */

    fun setSelected(ids: List<String>, selected: Boolean) {
        repo.setSelected(ids, selected)
        refreshPhotos()
    }

    fun deletePhotos(ids: List<String>, label: String, projectId: String?) {
        if (ids.isEmpty()) return
        repo.softDelete(ids)
        _undo.value = UndoSlot(ids, label, projectId)
        refreshAll()
    }

    fun undoDelete() {
        val slot = _undo.value ?: return
        repo.restore(slot.ids)
        _undo.value = null
        refreshAll()
    }

    fun dismissUndo() {
        _undo.value = null
    }

    fun updatePhoto(photo: Photo) {
        repo.updatePhoto(photo)
        refreshAll()
    }

    fun setCover(projectId: String, photoId: String) {
        repo.setCover(projectId, photoId)
        refreshProjects()
    }

    /* ------------------------------------------------------------ 回收站 */

    fun listTrash(): List<Pair<Photo, String>> = repo.listDeleted()

    fun restoreFromTrash(ids: List<String>) {
        repo.restore(ids)
        refreshAll()
    }

    fun purgeFromTrash(ids: List<String>) {
        val paths = repo.purge(ids)
        images.deleteFiles(paths)
        refreshAll()
    }

    fun purgeAllTrash() {
        val paths = repo.purgeAllDeleted()
        images.deleteFiles(paths)
        refreshAll()
    }

    /* ------------------------------------------------------------ 章节 */

    fun chapters(projectId: String): List<Chapter> = repo.listChapters(projectId)

    fun saveChapter(chapter: Chapter) {
        repo.saveChapter(chapter)
    }

    fun deleteChapter(id: String) {
        repo.deleteChapter(id)
    }

    /** 自动分章：按拍摄时间切，一天一章；少于 2 天就按张数均分 */
    fun autoChapters(projectId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val photos = repo.listPhotos(projectId)
                if (photos.isEmpty()) return@withContext
                val groups = LinkedHashMap<String, MutableList<Photo>>()
                val dayFormat = java.text.SimpleDateFormat("yyyy年M月d日", java.util.Locale.CHINA)
                for (photo in photos) {
                    val stamp = photo.takenAt ?: photo.createdAt
                    val key = dayFormat.format(java.util.Date(stamp))
                    groups.getOrPut(key) { ArrayList() }.add(photo)
                }
                val ordered = if (groups.size >= 2) {
                    groups.entries.map { it.key to it.value }
                } else {
                    val chunk = if (photos.size <= 12) photos.size else (photos.size + 3) / 4
                    photos.chunked(chunk).mapIndexed { index, list ->
                        "第 ${index + 1} 组" to list
                    }
                }
                repo.listChapters(projectId).forEach { repo.deleteChapter(it.id) }
                ordered.forEachIndexed { index, (title, list) ->
                    repo.saveChapter(
                        Chapter(
                            id = Repo.newId(),
                            projectId = projectId,
                            title = title,
                            intro = "",
                            sortOrder = index.toLong(),
                            photoIds = list.map { it.id },
                        ),
                    )
                }
            }
            refreshAll()
        }
    }
}
