package com.konxi.photostory.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.ui.pages.AiSettingsPage
import com.konxi.photostory.ui.pages.BookPage
import com.konxi.photostory.ui.pages.GalleryPage
import com.konxi.photostory.ui.pages.HomePage
import com.konxi.photostory.ui.pages.PhotoDetailPage
import com.konxi.photostory.ui.pages.ProjectPage
import com.konxi.photostory.ui.pages.ProjectsPage
import com.konxi.photostory.ui.pages.SettingsPage
import com.konxi.photostory.ui.pages.StoragePage
import com.konxi.photostory.ui.pages.TrashPage

/**
 * 导航：用一个 sealed 的路由栈代替 Navigation-Compose。
 *
 * 为什么不用 navigation-compose：这个应用的页面关系是一条直线
 * （列表 → 项目 → 成书），没有深链、也没有嵌套图，引入一个带序列化、
 * 带 ViewModel 作用域的导航库，换来的是更多依赖和更多坑；
 * 自己维护一个 List<Route> 反而更好控制返回键。
 */
sealed interface Route {
    data object Home : Route
    data object Projects : Route
    data object Gallery : Route
    data object Settings : Route
    data object Trash : Route
    data object Storage : Route
    data object Ai : Route
    data class Project(val id: String) : Route
    data class Book(val id: String) : Route
    data class PhotoDetail(val projectId: String, val photoId: String, val hint: String? = null) : Route
}

private val TAB_ROUTES = listOf(Route.Home, Route.Projects, Route.Gallery, Route.Settings)
private val TAB_INDEX: Map<Route, Int> = TAB_ROUTES.withIndex().associate { it.value to it.index }

@Composable
fun RootScreen(vm: AppViewModel) {
    val colors = LocalAppColors.current
    var stack by remember { mutableStateOf(listOf<Route>(Route.Home)) }
    val current = stack.last()

    fun push(route: Route) { stack = stack + route }
    fun pop(): Boolean {
        if (stack.size > 1) {
            stack = stack.dropLast(1)
            return true
        }
        return false
    }
    fun switchTab(index: Int) {
        // 切 Tab 时把栈重置成「Tab 根页」，避免从设置里一路退回某个项目
        stack = listOf(TAB_ROUTES[index])
    }

    androidx.activity.compose.BackHandler(enabled = stack.size > 1) { pop() }

    Box(modifier = Modifier.fillMaxSize().background(colors.paper)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                when (current) {
                    Route.Home -> HomePage(vm = vm, onOpenProject = { push(Route.Project(it)) }, onPush = ::push)
                    Route.Projects -> ProjectsPage(vm = vm, onOpenProject = { push(Route.Project(it)) })
                    Route.Gallery -> GalleryPage(vm = vm, onOpenPhoto = { projectId, photoId ->
                        push(Route.PhotoDetail(projectId, photoId))
                    })
                    Route.Settings -> SettingsPage(vm = vm, onPush = ::push)
                    Route.Trash -> TrashPage(vm = vm, onBack = { pop() })
                    Route.Storage -> StoragePage(vm = vm, onBack = { pop() })
                    Route.Ai -> AiSettingsPage(vm = vm, onBack = { pop() })
                    is Route.Project -> ProjectPage(
                        vm = vm,
                        projectId = current.id,
                        onBack = { pop() },
                        onOpenBook = { push(Route.Book(current.id)) },
                        onOpenPhoto = { photoId -> push(Route.PhotoDetail(current.id, photoId)) },
                        onOpenAi = { push(Route.Ai) },
                    )
                    is Route.Book -> BookPage(vm = vm, projectId = current.id, onBack = { pop() })
                    is Route.PhotoDetail -> PhotoDetailPage(
                        vm = vm,
                        projectId = current.projectId,
                        photoId = current.photoId,
                        onBack = { pop() },
                    )
                }
            }
            if (current in TAB_INDEX) {
                TabBar(active = TAB_INDEX[current] ?: 0, onSelect = ::switchTab)
            }
        }
        JobPill(vm = vm)
        UndoBar(vm = vm)
    }
}

@Composable
private fun TabBar(active: Int, onSelect: (Int) -> Unit) {
    val c = LocalAppColors.current
    val items = listOf("主页", "项目", "照片", "我的")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.surface)
            .height(Dim.tabBarHeight)
            .navigationBarsPadding(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, label ->
            val selected = index == active
            val tint = if (selected) c.copper else c.ink3
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clickable { onSelect(index) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                TabGlyph(index = index, tint = tint, selected = selected)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = label,
                    color = tint,
                    fontSize = 10.5.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }
}

/**
 * Tab 图标：用 Canvas 直接画，不用 vector drawable 资源。
 * 四个图标加起来不到五十行，比四份 XML 好维护，也天然跟随主题色。
 */
@Composable
private fun TabGlyph(index: Int, tint: Color, selected: Boolean) {
    val strokeWidth = if (selected) 2.1f else 1.9f
    Canvas(modifier = Modifier.size(23.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = strokeWidth * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (index) {
            0 -> drawHome(tint, w, h, stroke)
            1 -> drawProjects(tint, w, h, stroke)
            2 -> drawPhoto(tint, w, h, stroke)
            else -> drawMe(tint, w, h, stroke)
        }
    }
}

private fun DrawScope.drawHome(tint: Color, w: Float, h: Float, stroke: Stroke) {
    val p = Path().apply {
        moveTo(w * 0.16f, h * 0.46f)
        lineTo(w * 0.5f, h * 0.17f)
        lineTo(w * 0.84f, h * 0.46f)
        lineTo(w * 0.84f, h * 0.84f)
        lineTo(w * 0.16f, h * 0.84f)
        close()
    }
    drawPath(p, tint, style = stroke)
}

private fun DrawScope.drawProjects(tint: Color, w: Float, h: Float, stroke: Stroke) {
    drawRoundRect(
        color = tint,
        topLeft = Offset(w * 0.14f, h * 0.2f),
        size = Size(w * 0.72f, h * 0.62f),
        cornerRadius = CornerRadius(w * 0.14f),
        style = stroke,
    )
    drawLine(tint, Offset(w * 0.14f, h * 0.42f), Offset(w * 0.86f, h * 0.42f), strokeWidth = stroke.width)
}

private fun DrawScope.drawPhoto(tint: Color, w: Float, h: Float, stroke: Stroke) {
    drawRoundRect(
        color = tint,
        topLeft = Offset(w * 0.13f, h * 0.16f),
        size = Size(w * 0.74f, h * 0.68f),
        cornerRadius = CornerRadius(w * 0.14f),
        style = stroke,
    )
    drawCircle(tint, radius = w * 0.065f, center = Offset(w * 0.33f, h * 0.36f))
    val p = Path().apply {
        moveTo(w * 0.19f, h * 0.75f)
        lineTo(w * 0.42f, h * 0.49f)
        lineTo(w * 0.61f, h * 0.68f)
        lineTo(w * 0.74f, h * 0.56f)
        lineTo(w * 0.83f, h * 0.75f)
    }
    drawPath(p, tint, style = stroke)
}

private fun DrawScope.drawMe(tint: Color, w: Float, h: Float, stroke: Stroke) {
    drawCircle(
        tint,
        radius = w * 0.15f,
        center = Offset(w * 0.5f, h * 0.34f),
        style = stroke,
    )
    val p = Path().apply {
        moveTo(w * 0.21f, h * 0.85f)
        cubicTo(w * 0.25f, h * 0.62f, w * 0.75f, h * 0.62f, w * 0.79f, h * 0.85f)
    }
    drawPath(p, tint, style = stroke)
}

/** 顶栏：标题 + 可选返回 + 右侧动作。所有页面共用这一份，保证高度与字号一致 */
@Composable
fun TopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val c = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.paper)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "‹", color = c.ink, fontSize = 26.sp, fontWeight = FontWeight.Light)
                }
            } else {
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(
                    text = title,
                    color = c.ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                if (subtitle != null) {
                    Text(text = subtitle, color = c.ink3, fontSize = 11.5.sp, maxLines = 1)
                }
            }
            actions?.invoke()
            Spacer(Modifier.width(6.dp))
        }
        Divider()
    }
}
