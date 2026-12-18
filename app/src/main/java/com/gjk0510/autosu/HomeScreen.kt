package com.gjk0510.autosu

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 卡片概要数据（下次执行时间 + 最近一条日志 + 日志大小）：统一后台加载，避免组合期间做磁盘 IO。 */
private data class CardExtras(val nextWall: Long, val lastLog: String, val logSize: Long)

@Composable
fun HomeScreen(onOpen: (String) -> Unit, onAdd: (TriggerType) -> Unit) {
    val context = LocalContext.current.applicationContext
    val activity = LocalContext.current
    var tasks by remember { mutableStateOf(TaskStore.getAll(context)) }
    var extras by remember { mutableStateOf<Map<String, CardExtras>>(emptyMap()) }
    var showAbout by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }

    // 卡片概要统一在后台线程加载，不在组合过程中读磁盘（掉帧根源）。
    LaunchedEffect(tasks) {
        extras = withContext(Dispatchers.IO) {
            tasks.associate { t ->
                t.id to CardExtras(
                    nextWall = AlarmScheduler.getNextTriggerWall(context, t.id),
                    lastLog = ExecutionLog.readLastTask(context, t.id, maxLines = 1),
                    logSize = ExecutionLog.sizeOfTask(context, t.id)
                )
            }
        }
    }
    var confirmTaskId by remember { mutableStateOf<String?>(null) }
    var confirmStage by remember { mutableStateOf(0) }

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false }, activity = activity)
    }

    Box(modifier = Modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .pointerInput(Unit) {
            detectTapGestures(onTap = {
                // 点击空白处：清除删除确认状态
                confirmTaskId = null
                confirmStage = 0
            })
        }) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "AutoGSU 定时任务",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(onClick = { showAbout = true }) {
                    Text(
                        "!",
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            if (tasks.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("还没有任务", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "点右下角 + 添加第一个命令",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(tasks, key = { it.id }) { task ->
                        val extra = extras[task.id]
                        TaskCard(
                            task = task,
                            nextWall = extra?.nextWall,
                            lastLog = extra?.lastLog.orEmpty(),
                            logSize = extra?.logSize ?: 0L,
                            confirmStage = if (confirmTaskId == task.id) confirmStage else 0,
                            onClick = {
                                confirmTaskId = null
                                confirmStage = 0
                                onOpen(task.id)
                            },
                            onDeleteClick = {
                                if (confirmTaskId == task.id) {
                                    confirmStage += 1
                                    if (confirmStage >= 3) {
                                        TaskStore.delete(context, task.id)
                                        AlarmScheduler.cancel(context, task.id)
                                        ExecutionLog.clearTask(context, task.id)
                                        tasks = TaskStore.getAll(context)
                                        confirmTaskId = null
                                        confirmStage = 0
                                    }
                                } else {
                                    confirmTaskId = task.id
                                    confirmStage = 1
                                }
                            },
                            onToggleEnabled = { checked ->
                                TaskStore.save(context, task.copy(enabled = checked))
                                tasks = TaskStore.getAll(context)
                            }
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
        ) {
            FloatingActionButton(
                onClick = { showAddMenu = true },
                modifier = Modifier.size(72.dp)
            ) {
                Text("+", fontSize = 32.sp, fontWeight = FontWeight.Normal)
            }
            DropdownMenu(
                expanded = showAddMenu,
                onDismissRequest = { showAddMenu = false }
            ) {
                TriggerType.values().forEach { type ->
                    DropdownMenuItem(
                        text = { Text("${triggerTypeLabel(type)}执行") },
                        onClick = {
                            showAddMenu = false
                            onAdd(type)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskCard(
    task: Task,
    nextWall: Long?,
    lastLog: String,
    logSize: Long,
    confirmStage: Int,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = task.name.ifBlank { "未命名任务" },
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDeleteClick) {
                    Text(
                        text = when (confirmStage) {
                            1 -> "确认删除"
                            2 -> "再点一次删除"
                            else -> "×"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = if (confirmStage > 0) 14.sp else 24.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Switch(
                    checked = task.enabled,
                    onCheckedChange = onToggleEnabled
                )
            }

            Text(
                text = task.command.ifBlank { "(空命令)" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "类型：${triggerTypeLabel(task.trigger)} · " +
                    if (task.trigger == TriggerType.SCHEDULE)
                        alarmModeLabel(task.alarmMode)
                    else if (task.enabled) "已启用" else "已停用",
                style = MaterialTheme.typography.bodySmall
            )

            if (task.trigger == TriggerType.SCHEDULE) {
                Text(
                    text = "间隔：${formatInterval(task.intervalMs)}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (nextWall != null) {
                    Text(
                        text = "下次：${formatTime(nextWall)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            val sizeLabel = "日志 ${ExecutionLog.formatSize(logSize)}"
            Text(
                text = if (lastLog.isNotBlank() && lastLog != "暂无执行日志")
                    "$sizeLabel · 最近：$lastLog" else sizeLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit, activity: android.content.Context) {
    // 解锁/关屏监听模式：开 = LSP Hook（无常驻通知），关 = 前台服务（常驻通知）。
    var lspMode by remember {
        mutableStateOf(Settings.getEventMode(activity) == EventMode.LSP)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("关于 AutoGSU") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("解锁/关屏监听", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (lspMode) "LSP Hook（无常驻通知）" else "前台服务（常驻通知）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = lspMode,
                        onCheckedChange = { checked ->
                            lspMode = checked
                            Settings.setEventMode(
                                activity,
                                if (checked) EventMode.LSP else EventMode.NOTIFICATION
                            )
                            EventForegroundService.ensure(activity)
                        }
                    )
                }
                if (lspMode) {
                    Text(
                        text = "需在 LSPosed 中启用本模块，作用域勾选「Android 系统」和「系统界面」，重启手机（或重启系统界面）后生效。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
                Text("有问题邮件联系作者：")
                Text(
                    text = "gjk0510@hotmail.com",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        activity.startActivity(
                            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:gjk0510@hotmail.com"))
                        )
                    }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "构建时间：${BuildConfig.BUILD_TIME}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}