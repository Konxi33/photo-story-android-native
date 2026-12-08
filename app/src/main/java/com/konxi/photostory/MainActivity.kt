package com.konxi.photostory

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.konxi.photostory.ui.PhotoStoryTheme
import com.konxi.photostory.ui.RootScreen

/**
 * 唯一的 Activity。整个界面由 Compose 直接绘制到系统画布上，
 * 没有任何 WebView、没有任何 HTML/CSS —— 这是和 0.1.x 套壳版最根本的区别。
 *
 * 没有启动闪屏、没有「加载中」中间态：数据库打开是毫秒级的，
 * 硬塞一个进场动画只会让人觉得慢。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: AppViewModel = viewModel()
            // 主题跟着偏好走：字号/深色一改，当前这帧就重绘，
            // 不需要退回桌面再进来（这是 web 套壳版做不到的）。
            val prefs by vm.prefsFlow.collectAsState()
            PhotoStoryTheme(step = prefs.fontStep, dark = prefs.dark) {
                RootScreen(vm = vm)
            }
        }
    }
}
