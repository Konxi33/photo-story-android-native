package com.konxi.photostory.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.ui.EmptyState
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.PrimaryButton
import com.konxi.photostory.ui.TopBar

@Composable
fun ProjectsPage(vm: AppViewModel, onOpenProject: (String) -> Unit) {
    val projects by vm.projects.collectAsState()
    val c = LocalAppColors.current
    var showCreate by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        TopBar(
            title = "项目",
            subtitle = "共 ${projects.size} 个",
            actions = {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    PrimaryButton(
                        text = "新建",
                        modifier = Modifier.height(34.dp).width(64.dp),
                        onClick = { showCreate = true },
                    )
                }
            },
        )
        if (projects.isEmpty()) {
            EmptyState(
                title = "还没有项目",
                hint = "一个项目对应一次拍摄：一次旅行、一场活动、一个孩子的成长。",
                action = {
                    PrimaryButton(
                        text = "新建项目",
                        modifier = Modifier.width(132.dp),
                        onClick = { showCreate = true },
                    )
                },
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(projects, key = { it.project.id }) { summary ->
                    ProjectRow(summary = summary, onClick = { onOpenProject(summary.project.id) })
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }

    if (showCreate) {
        NameDialog(
            title = "新建项目",
            initial = "",
            onDismiss = { showCreate = false },
            onConfirm = { name ->
                showCreate = false
                onOpenProject(vm.createProject(name))
            },
        )
    }
}
