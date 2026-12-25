package com.lunarmemo.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll

import androidx.compose.material3.*

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

import androidx.lifecycle.lifecycleScope

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

// -------------------- 应用入口 --------------------

class MainActivity : ComponentActivity() {

    private var openNoteId by mutableStateOf<String?>(
        null
    )

    private var refresh by mutableIntStateOf(0)

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        openNoteId = intent.getStringExtra("noteId")

        setContent {

            val dark = isSystemInDarkTheme()

            val colors = if (dark) {

                darkColorScheme(
                    primary = Color(0xFFFFB4A8),
                    onPrimary = Color(0xFF5D1510),
                    secondary = Color(0xFF86D4BD),
                    background = Color(0xFF171412),
                    surface = Color(0xFF26201D),
                    onBackground = Color(0xFFF4EAE2),
                    onSurface = Color(0xFFF4EAE2),
                    onSurfaceVariant = Color(0xFFCDBFB6)
                )

            } else {

                lightColorScheme(
                    primary = Color(0xFFB54336),
                    onPrimary = Color.White,
                    secondary = Color(0xFF287365),
                    background = Color(0xFFFAF7F0),
                    surface = Color(0xFFFFFCF7),
                    onBackground = Color(0xFF302824),
                    onSurface = Color(0xFF302824),
                    onSurfaceVariant = Color(0xFF776A61)
                )
            }

            MaterialTheme(
                colorScheme = colors
            ) {

                Home(
                    requestedId = openNoteId,
                    refresh = refresh,
                    consumed = {
                        openNoteId = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {

        super.onNewIntent(intent)

        setIntent(intent)

        openNoteId = intent.getStringExtra("noteId")
    }

    override fun onResume() {

        super.onResume()

        refresh++

        lifecycleScope.launch {

            try {
                Store.rebuild(applicationContext)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                enqueueRestore(applicationContext)
            }
        }
    }
}

// -------------------- 通用工具 --------------------

fun toast(
    context: Context,
    message: String
) {

    Toast.makeText(
        context,
        message,
        Toast.LENGTH_LONG
    ).show()
}

fun launchSetting(
    context: Context,
    intent: Intent
) {

    try {

        context.startActivity(intent)

    } catch (_: Exception) {

        try {

            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse(
                        "package:${context.packageName}"
                    )
                )
            )

        } catch (_: Exception) {

            toast(context, "请手动打开系统应用设置")
        }
    }
}

fun timeText(minute: Int): String {

    return String.format(
        Locale.CHINA,
        "%02d:%02d",
        minute / 60,
        minute % 60
    )
}

@Composable
fun ToggleRow(
    title: String,
    checked: Boolean,
    change: (Boolean) -> Unit
) {

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {

        Text(
            title,
            modifier = Modifier.weight(1f)
        )

        Switch(
            checked = checked,
            onCheckedChange = change
        )
    }
}

@Composable
fun <T> Picker(
    label: String,
    selected: T,
    options: List<T>,
    display: (T) -> String,
    change: (T) -> Unit
) {

    var expanded by remember {
        mutableStateOf(false)
    }

    Box(
        modifier = Modifier.fillMaxWidth()
    ) {

        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = { expanded = true }
        ) {

            Text(
                "$label　${display(selected)}　▾"
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = {
                expanded = false
            },
            modifier = Modifier.heightIn(
                max = 320.dp
            )
        ) {

            options.forEach { option ->

                DropdownMenuItem(
                    text = {
                        Text(display(option))
                    },
                    onClick = {
                        expanded = false
                        change(option)
                    }
                )
            }
        }
    }
}

@Composable
fun FullPage(
    title: String,
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false
        )
    ) {

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .imePadding()
            ) {

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment =
                        Alignment.CenterVertically
                ) {

                    Text(
                        title,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )

                    TextButton(
                        onClick = close
                    ) {
                        Text("返回")
                    }
                }

                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(
                            rememberScrollState()
                        )
                        .padding(18.dp),
                    verticalArrangement =
                        Arrangement.spacedBy(14.dp),
                    content = content
                )
            }
        }
    }
}

// -------------------- 日历计算与首页 --------------------

data class MonthContent(
    val days: List<DayInfo>,
    val entries: Map<LocalDate, List<Item>>
)

@Composable
fun monthContent(
    month: YearMonth,
    data: List<Item>
): MonthContent? {

    val result by key(month, data) {

        produceState<MonthContent?>(
            initialValue = null
        ) {

            value = withContext(
                Dispatchers.Default
            ) {

                val start = month.atDay(1)
                val end = month.atEndOfMonth()

                val days =
                    (1..month.lengthOfMonth()).map {
                        CalendarEngine.info(
                            month.atDay(it)
                        )
                    }

                val map = mutableMapOf<
                    LocalDate,
                    MutableList<Item>
                >()

                for (item in data) {

                    val note = item.note

                    val dates = if (note.done) {

                        sequenceOf(
                            LocalDate.ofEpochDay(note.day)
                        )

                    } else {

                        CalendarEngine.dates(
                            note,
                            start,
                            end
                        )
                    }

                    for (date in dates) {

                        if (date in start..end) {

                            map.getOrPut(date) {
                                mutableListOf()
                            }.add(item)
                        }
                    }
                }

                MonthContent(
                    days,
                    map
                )
            }
        }
    }

    return result
}

@Composable
fun Home(
    requestedId: String?,
    refresh: Int,
    consumed: () -> Unit
) {

    val context = LocalContext.current

    val scope = rememberCoroutineScope()

    val flow = remember {
        Store.db.dao().watch()
    }

    val rows by flow.collectAsState(
        initial = emptyList()
    )

    var today by remember {
        mutableStateOf(LocalDate.now())
    }

    LaunchedEffect(refresh) {

        while (true) {

            today = LocalDate.now()

            delay(30000L)
        }
    }

    val initial = remember {
        today.coerceIn(
            CalendarEngine.first,
            CalendarEngine.last
        )
    }

    val pager = rememberPagerState(
        initialPage =
            (initial.year - 1900) * 12 +
                initial.monthValue - 1,
        pageCount = { 201 * 12 }
    )

    val page = pager.settledPage

    val month = YearMonth.of(
        1900 + page / 12,
        page % 12 + 1
    )

    var preferredDay by rememberSaveable {
        mutableIntStateOf(initial.dayOfMonth)
    }

    val selected = month.atDay(
        preferredDay.coerceIn(
            1,
            month.lengthOfMonth()
        )
    )

    var searching by rememberSaveable {
        mutableStateOf(false)
    }

    var query by rememberSaveable {
        mutableStateOf("")
    }

    var editing by remember {
        mutableStateOf<Item?>(null)
    }

    var deleting by remember {
        mutableStateOf<Item?>(null)
    }

    var completing by remember {
        mutableStateOf<Item?>(null)
    }

    var settings by rememberSaveable {
        mutableStateOf(false)
    }

    LaunchedEffect(requestedId, rows) {

        if (requestedId != null) {

            val item = rows.find {
                it.note.id == requestedId
            }

            if (item != null) {

                editing = item

                consumed()
            }
        }
    }

    val data = monthContent(month, rows)

    val info = data?.days?.getOrNull(
        selected.dayOfMonth - 1
    )

    val displayed = if (searching) {

        rows.filter {

            val keyword = query.trim()

            keyword.isNotEmpty() &&
                (
                    it.note.title.contains(
                        keyword,
                        ignoreCase = true
                    ) ||
                    it.note.body.contains(
                        keyword,
                        ignoreCase = true
                    )
                )
        }

    } else {

        data?.entries?.get(selected).orEmpty()
    }

    fun perform(
        action: suspend () -> Unit
    ) {

        scope.launch {

            try {

                action()

            } catch (e: CancellationException) {

                throw e

            } catch (e: Exception) {

                toast(
                    context,
                    e.message ?: "操作失败"
                )
            }
        }
    }

    fun add() {

        editing = Item(
            Note(
                id = newId(),
                title = "",
                body = "",
                day = selected.toEpochDay()
            ),
            emptyList()
        )
    }

    BackHandler(
        enabled = searching && editing == null
    ) {

        searching = false
        query = ""
    }

    Scaffold(
        containerColor =
            MaterialTheme.colorScheme.background,
        floatingActionButton = {

            FloatingActionButton(
                onClick = { add() },
                containerColor =
                    MaterialTheme.colorScheme.primary,
                contentColor =
                    MaterialTheme.colorScheme.onPrimary
            ) {

                Text(
                    "＋",
                    fontSize = 30.sp
                )
            }
        }
    ) { padding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {

            if (searching) {

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment =
                        Alignment.CenterVertically
                ) {

                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            query = it
                        },
                        modifier =
                            Modifier.weight(1f),
                        singleLine = true,
                        placeholder = {
                            Text("搜索标题或内容")
                        }
                    )

                    TextButton(
                        onClick = {

                            query = ""
                            searching = false
                        }
                    ) {
                        Text("返回")
                    }
                }

            } else {

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 12.dp,
                            vertical = 8.dp
                        ),
                    verticalAlignment =
                        Alignment.CenterVertically
                ) {

                    Column(
                        modifier =
                            Modifier.weight(1f)
                    ) {

                        Text(
                            "${month.year}年${month.monthValue}月",
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            if (info == null) {
                                "万年历备忘录"
                            } else {
                                "${info.ganzhi}年 · ${info.zodiac}年"
                            },
                            color =
                                MaterialTheme.colorScheme.primary,
                            fontSize = 13.sp
                        )
                    }

                    TextButton(
                        onClick = {

                            preferredDay =
                                today.dayOfMonth

                            scope.launch {

                                pager.scrollToPage(
                                    (
                                        (today.year - 1900) * 12 +
                                            today.monthValue - 1
                                        ).coerceIn(
                                            0,
                                            pager.pageCount - 1
                                        )
                                )
                            }
                        }
                    ) {
                        Text("今天")
                    }

                    TextButton(
                        onClick = {
                            searching = true
                        }
                    ) {
                        Text("搜索")
                    }

                    TextButton(
                        onClick = {
                            settings = true
                        }
                    ) {
                        Text("设置")
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    bottom = 100.dp
                )
            ) {

                if (!searching) {

                    item(key = "calendar") {

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp),
                            colors =
                                CardDefaults.cardColors(
                                    containerColor =
                                        MaterialTheme.colorScheme.surface
                                )
                        ) {

                            Row(
                                modifier =
                                    Modifier.fillMaxWidth(),
                                horizontalArrangement =
                                    Arrangement.SpaceBetween,
                                verticalAlignment =
                                    Alignment.CenterVertically
                            ) {

                                TextButton(
                                    enabled = page > 0,
                                    onClick = {
                                        scope.launch {
                                            pager.animateScrollToPage(
                                                page - 1
                                            )
                                        }
                                    }
                                ) {
                                    Text("‹ 上月")
                                }

                                Text(
                                    "万 年 历",
                                    color =
                                        MaterialTheme.colorScheme.primary
                                )

                                TextButton(
                                    enabled =
                                        page < pager.pageCount - 1,
                                    onClick = {
                                        scope.launch {
                                            pager.animateScrollToPage(
                                                page + 1
                                            )
                                        }
                                    }
                                ) {
                                    Text("下月 ›")
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                            ) {

                                listOf(
                                    "一", "二", "三",
                                    "四", "五", "六", "日"
                                ).forEachIndexed { index, day ->

                                    Text(
                                        day,
                                        modifier =
                                            Modifier.weight(1f),
                                        textAlign =
                                            TextAlign.Center,
                                        fontSize = 13.sp,
                                        color =
                                            if (index >= 5) {
                                                MaterialTheme
                                                    .colorScheme.primary
                                            } else {
                                                MaterialTheme
                                                    .colorScheme.onSurfaceVariant
                                            }
                                    )
                                }
                            }

                            HorizontalDivider()

                            HorizontalPager(
                                state = pager,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                            ) { p ->

                                val pageMonth = YearMonth.of(
                                    1900 + p / 12,
                                    p % 12 + 1
                                )

                                val pageData =
                                    if (p == page) {

                                        data

                                    } else {

                                        monthContent(
                                            pageMonth,
                                            rows
                                        )
                                    }

                                if (pageData == null) {

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(360.dp),
                                        contentAlignment =
                                            Alignment.Center
                                    ) {
                                        CircularProgressIndicator()
                                    }

                                } else {

                                    MonthGrid(
                                        pageMonth,
                                        pageData,
                                        selected,
                                        today
                                    ) { date ->

                                        preferredDay =
                                            date.dayOfMonth
                                    }
                                }
                            }
                        }
                    }

                    item(key = "date") {

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp)
                        ) {

                            Text(
                                selected.format(
                                    DateTimeFormatter.ofPattern(
                                        "M月d日 EEEE",
                                        Locale.CHINA
                                    )
                                ),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )

                            if (info != null) {

                                Text(
                                    "农历${info.month}${info.text}",
                                    color =
                                        MaterialTheme.colorScheme.primary
                                )

                                if (
                                    info.festival.isNotBlank()
                                ) {
                                    Text(
                                        info.festival,
                                        color = MaterialTheme
                                            .colorScheme.primary
                                    )
                                }

                                if (info.term.isNotBlank()) {
                                    Text(
                                        info.term,
                                        color = MaterialTheme
                                            .colorScheme.secondary
                                    )
                                }
                            }

                            Text(
                                "共 ${displayed.size} 条备忘",
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                if (displayed.isEmpty()) {

                    item(key = "empty") {

                        Text(
                            if (searching) {

                                "请输入关键词或检查搜索内容"

                            } else {

                                "这一天还没有备忘，点击右下角添加"
                            },
                            modifier = Modifier.padding(20.dp),
                            color =
                                MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                items(
                    displayed,
                    key = { "memo-" + it.note.id }
                ) { item ->

                    val note = item.note

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 12.dp,
                                vertical = 5.dp
                            )
                            .clickable {
                                editing = item
                            },
                        colors =
                            CardDefaults.cardColors(
                                containerColor =
                                    MaterialTheme.colorScheme.surface
                            )
                    ) {

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {

                            Checkbox(
                                checked = note.done,
                                onCheckedChange = {

                                    if (
                                        !note.done &&
                                        note.cycle != Cycle.ONCE
                                    ) {

                                        completing = item

                                    } else {

                                        perform {

                                            Store.toggleDone(
                                                context,
                                                item
                                            )
                                        }
                                    }
                                }
                            )

                            Column(
                                modifier = Modifier.weight(1f)
                            ) {

                                Text(
                                    note.title.ifBlank {
                                        "未命名备忘"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    maxLines = 2,
                                    overflow =
                                        TextOverflow.Ellipsis,
                                    textDecoration =
                                        if (note.done) {
                                            TextDecoration.LineThrough
                                        } else {
                                            TextDecoration.None
                                        }
                                )

                                if (note.body.isNotBlank()) {

                                    Text(
                                        note.body,
                                        maxLines = 2,
                                        fontSize = 14.sp,
                                        overflow =
                                            TextOverflow.Ellipsis
                                    )
                                }

                                val times = item.rules
                                    .sortedBy { it.minute }
                                    .joinToString(" ") {
                                        timeText(it.minute)
                                    }

                                Text(
                                    note.cycle.label() +
                                        " " + times,
                                    fontSize = 12.sp,
                                    color =
                                        MaterialTheme.colorScheme.primary
                                )

                                if (searching) {

                                    Text(
                                        LocalDate.ofEpochDay(
                                            note.day
                                        ).toString(),
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            Column {

                                TextButton(
                                    onClick = {
                                        perform {
                                            Store.togglePin(item)
                                        }
                                    }
                                ) {

                                    Text(
                                        if (note.pinned) {
                                            "已置顶"
                                        } else {
                                            "置顶"
                                        }
                                    )
                                }

                                TextButton(
                                    onClick = {
                                        deleting = item
                                    }
                                ) {
                                    Text(
                                        "删除",
                                        color =
                                            MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { current ->

        key(current.note.id) {

            Editor(
                current = current,
                refresh = refresh,
                close = { editing = null },
                openSettings = {
                    settings = true
                },
                save = { item ->

                    perform {

                        Store.save(
                            context,
                            item
                        )

                        editing = null

                        toast(context, "已保存")
                    }
                }
            )
        }
    }

    deleting?.let { item ->

        AlertDialog(
            onDismissRequest = {
                deleting = null
            },
            title = {
                Text("确认删除")
            },
            text = {
                Text("删除该备忘录及全部关联提醒？")
            },
            confirmButton = {
                TextButton(
                    onClick = {

                        deleting = null

                        perform {
                            Store.remove(context, item)
                        }
                    }
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        deleting = null
                    }
                ) {
                    Text("取消")
                }
            }
        )
    }

    completing?.let { item ->

        AlertDialog(
            onDismissRequest = {
                completing = null
            },
            title = {
                Text("完成重复备忘")
            },
            text = {
                Text("完成后将停止后续重复提醒。")
            },
            confirmButton = {

                TextButton(
                    onClick = {

                        completing = null

                        perform {
                            Store.toggleDone(context, item)
                        }
                    }
                ) {
                    Text("确认完成")
                }
            },
            dismissButton = {

                TextButton(
                    onClick = {
                        completing = null
                    }
                ) {
                    Text("取消")
                }
            }
        )
    }

    if (settings) {

        SettingsPage(
            refresh = refresh,
            rows = rows,
            allowImport = editing == null,
            close = {
                settings = false
            }
        )
    }
}

// -------------------- 月历网格 --------------------

@Composable
fun MonthGrid(
    month: YearMonth,
    data: MonthContent,
    selected: LocalDate,
    today: LocalDate,
    choose: (LocalDate) -> Unit
) {

    val offset = month.atDay(1)
        .dayOfWeek.value - 1

    val colors = MaterialTheme.colorScheme

    Column {

        repeat(6) { row ->

            Row(
                modifier = Modifier.fillMaxWidth()
            ) {

                repeat(7) { col ->

                    val index =
                        row * 7 + col - offset

                    val info =
                        data.days.getOrNull(index)

                    if (info == null) {

                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                        )

                    } else {

                        val date =
                            month.atDay(index + 1)

                        val chosen =
                            date == selected

                        val shape =
                            RoundedCornerShape(12.dp)

                        val special =
                            info.festival.ifBlank {
                                info.term
                            }

                        val border =
                            if (date == today && !chosen) {

                                Modifier.border(
                                    1.dp,
                                    colors.primary,
                                    shape
                                )

                            } else {
                                Modifier
                            }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                                .padding(1.dp)
                                .clip(shape)
                                .background(
                                    if (chosen) {
                                        colors.primary
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .then(border)
                                .clickable {
                                    choose(date)
                                },
                            horizontalAlignment =
                                Alignment.CenterHorizontally,
                            verticalArrangement =
                                Arrangement.Center
                        ) {

                            Text(
                                "${index + 1}",
                                fontSize = 17.sp,
                                lineHeight = 19.sp,
                                fontWeight =
                                    FontWeight.SemiBold,
                                color = when {
                                    chosen ->
                                        colors.onPrimary
                                    col >= 5 ->
                                        colors.primary
                                    else ->
                                        colors.onSurface
                                }
                            )

                            Text(
                                if (info.text == "初一") {
                                    info.month
                                } else {
                                    info.text
                                },
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                maxLines = 1,
                                color = if (chosen) {
                                    colors.onPrimary
                                } else {
                                    colors.onSurfaceVariant
                                }
                            )

                            Text(
                                special.ifBlank { " " },
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                maxLines = 1,
                                overflow =
                                    TextOverflow.Ellipsis,
                                color = when {
                                    chosen ->
                                        colors.onPrimary
                                    info.festival.isNotBlank() ->
                                        colors.primary
                                    else ->
                                        colors.secondary
                                }
                            )

                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            data.entries[date]
                                                .isNullOrEmpty() ->
                                                Color.Transparent
                                            chosen ->
                                                colors.onPrimary
                                            else ->
                                                colors.primary
                                        }
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

// -------------------- 编辑器 --------------------

@Composable
fun Editor(
    current: Item,
    refresh: Int,
    close: () -> Unit,
    openSettings: () -> Unit,
    save: (Item) -> Unit
) {

    val context = LocalContext.current

    var note by remember {
        mutableStateOf(current.note)
    }

    var rules by remember {
        mutableStateOf(current.rules)
    }

    var lunarMode by remember {
        mutableStateOf(
            note.cycle == Cycle.LUNAR_MONTHLY ||
                note.cycle == Cycle.LUNAR_YEARLY
        )
    }

    var lunarDialog by remember {
        mutableStateOf(false)
    }

    var ringtoneId by remember {
        mutableStateOf<String?>(null)
    }

    val date = LocalDate.ofEpochDay(note.day)

    val info = remember(date) {
        CalendarEngine.info(date)
    }

    fun update(rule: Rule) {

        rules = rules.map {
            if (it.id == rule.id) rule else it
        }
    }

    val ringtonePicker =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->

            if (uri != null) {

                try {

                    context.contentResolver
                        .takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )

                    rules.find {
                        it.id == ringtoneId
                    }?.let {

                        update(
                            it.copy(
                                ringtone = uri.toString(),
                                sound = true
                            )
                        )
                    }

                } catch (_: Exception) {

                    toast(
                        context,
                        "请重新选择可长期使用的本地音频"
                    )
                }
            }
        }

    val notifyAllowed = remember(refresh) {
        canNotify(context)
    }

    val exactAllowed = remember(refresh) {
        canExact(context)
    }

    val previews by produceState(
        initialValue = emptyMap<String, String>(),
        key1 = note,
        key2 = rules
    ) {

        value = withContext(Dispatchers.Default) {

            rules.associate {

                it.id to CalendarEngine.preview(
                    note,
                    it
                )
            }
        }
    }

    FullPage(
        title = "编辑备忘录",
        close = close
    ) {

        OutlinedTextField(
            value = note.title,
            onValueChange = {
                note = note.copy(title = it)
            },
            label = { Text("标题") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = note.body,
            onValueChange = {
                note = note.copy(body = it)
            },
            label = { Text("详细内容") },
            minLines = 4,
            maxLines = 10,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            "日期设置",
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        ToggleRow(
            "使用农历选择日期",
            lunarMode
        ) {
            lunarMode = it
        }

        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = {

                if (lunarMode) {

                    lunarDialog = true

                } else {

                    val picker =
                        android.app.DatePickerDialog(
                            context,
                            { _, y, m, d ->

                                note = note.copy(
                                    day = LocalDate.of(
                                        y,
                                        m + 1,
                                        d
                                    ).toEpochDay()
                                )
                            },
                            date.year,
                            date.monthValue - 1,
                            date.dayOfMonth
                        )

                    val zone =
                        java.time.ZoneId.systemDefault()

                    picker.datePicker.minDate =
                        CalendarEngine.first
                            .atStartOfDay(zone)
                            .toInstant()
                            .toEpochMilli()

                    picker.datePicker.maxDate =
                        CalendarEngine.last
                            .atStartOfDay(zone)
                            .toInstant()
                            .toEpochMilli()

                    picker.show()
                }
            }
        ) {

            Text(
                if (lunarMode) {

                    "农历 ${info.month}${info.text}"

                } else {

                    "公历 $date"
                }
            )
        }

        Text(
            "公历 $date\n农历 ${info.month}${info.text}",
            color = MaterialTheme.colorScheme.primary
        )

        HorizontalDivider()

        ToggleRow(
            "每年农历生日提醒",
            note.cycle == Cycle.LUNAR_YEARLY
        ) { checked ->

            note = note.copy(
                cycle = if (checked) {
                    Cycle.LUNAR_YEARLY
                } else {
                    Cycle.ONCE
                }
            )

            if (checked) {

                lunarMode = true

                if (rules.isEmpty()) {

                    rules = listOf(
                        Rule(
                            id = newId(),
                            owner = note.id
                        )
                    )
                }
            }
        }

        Picker(
            "重复规则",
            note.cycle,
            Cycle.entries.toList(),
            { it.label() }
        ) {

            note = note.copy(cycle = it)
        }

        if (
            note.cycle == Cycle.LUNAR_YEARLY ||
            note.cycle == Cycle.LUNAR_MONTHLY
        ) {

            Picker(
                "闰月处理",
                note.leap,
                listOf(0, 1, 2),
                {
                    when (it) {
                        0 -> "仅正常月份"
                        1 -> "正常月和闰月"
                        else -> "仅闰月"
                    }
                }
            ) {

                note = note.copy(leap = it)
            }

            Text(
                when (note.leap) {

                    0 -> "默认跳过闰月，避免重复提醒。"

                    1 -> "存在对应闰月时也会提醒。"

                    else -> "只在对应闰月提醒，可能间隔多年。"
                },
                fontSize = 13.sp
            )
        }

        if (
            note.cycle == Cycle.MONTHLY ||
            note.cycle == Cycle.YEARLY ||
            note.cycle == Cycle.LUNAR_MONTHLY ||
            note.cycle == Cycle.LUNAR_YEARLY
        ) {

            ToggleRow(
                "日期不存在时调整至月末",
                note.lastDay
            ) {
                note = note.copy(lastDay = it)
            }
        }

        Text(
            "提醒时间",
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        if (
            rules.isNotEmpty() &&
            (!notifyAllowed || !exactAllowed)
        ) {

            Text(
                if (!notifyAllowed) {
                    "通知权限未开启"
                } else {
                    "精确闹钟未开启，可能延迟"
                },
                color = MaterialTheme.colorScheme.error
            )

            TextButton(
                onClick = openSettings
            ) {
                Text("打开权限设置")
            }
        }

        rules.forEach { rule ->

            key(rule.id) {

                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement =
                            Arrangement.spacedBy(8.dp)
                    ) {

                        Row(
                            modifier =
                                Modifier.fillMaxWidth(),
                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {

                            Button(
                                onClick = {

                                    android.app.TimePickerDialog(
                                        context,
                                        { _, h, m ->

                                            update(
                                                rule.copy(
                                                    minute =
                                                        h * 60 + m
                                                )
                                            )
                                        },
                                        rule.minute / 60,
                                        rule.minute % 60,
                                        true
                                    ).show()
                                }
                            ) {

                                Text(
                                    timeText(rule.minute),
                                    fontSize = 20.sp
                                )
                            }

                            Spacer(
                                Modifier.weight(1f)
                            )

                            TextButton(
                                onClick = {

                                    rules =
                                        rules.filterNot {
                                            it.id == rule.id
                                        }
                                }
                            ) {

                                Text("移除")
                            }
                        }

                        ToggleRow(
                            "铃声",
                            rule.sound
                        ) {

                            update(
                                rule.copy(sound = it)
                            )
                        }

                        ToggleRow(
                            "震动",
                            rule.vibration
                        ) {

                            update(
                                rule.copy(vibration = it)
                            )
                        }

                        if (rule.sound) {

                            OutlinedButton(
                                onClick = {

                                    ringtoneId = rule.id

                                    ringtonePicker.launch(
                                        arrayOf("audio/*")
                                    )
                                }
                            ) {

                                Text(
                                    if (rule.ringtone == null) {
                                        "选择自定义铃声"
                                    } else {
                                        "更换自定义铃声"
                                    }
                                )
                            }

                            if (rule.ringtone != null) {

                                TextButton(
                                    onClick = {

                                        update(
                                            rule.copy(
                                                ringtone = null
                                            )
                                        )
                                    }
                                ) {

                                    Text("使用系统默认铃声")
                                }
                            }
                        }

                        Text(
                            "下次提醒  " +
                                (
                                    previews[rule.id]
                                        ?: "计算中"
                                    ),
                            color =
                                MaterialTheme.colorScheme.primary,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = {

                rules = rules + Rule(
                    id = newId(),
                    owner = note.id
                )
            }
        ) {

            Text("＋ 添加提醒时间")
        }

        ToggleRow(
            "置顶",
            note.pinned
        ) {
            note = note.copy(pinned = it)
        }

        if (note.done) {

            Text(
                "该备忘已完成，目前不会发送提醒。",
                color = MaterialTheme.colorScheme.error
            )
        }

        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = {

                when {

                    note.title.isBlank() &&
                        note.body.isBlank() -> {

                        toast(
                            context,
                            "请输入标题或内容"
                        )
                    }

                    rules.map { it.minute }
                        .distinct().size != rules.size -> {

                        toast(
                            context,
                            "存在重复提醒时间"
                        )
                    }

                    !note.done &&
                        note.cycle == Cycle.ONCE &&
                        rules.any {
                            CalendarEngine.next(
                                note,
                                it
                            ) == null
                        } -> {

                        toast(
                            context,
                            "单次提醒时间已过，请修改时间"
                        )
                    }

                    else -> {

                        save(
                            Item(
                                note.copy(
                                    title = note.title.trim(),
                                    body = note.body.trim()
                                ),
                                rules
                            )
                        )
                    }
                }
            }
        ) {

            Text("保存备忘录")
        }
    }

    if (lunarDialog) {

        LunarPicker(
            date,
            close = {

                lunarDialog = false
            },
            choose = { selected ->

                note = note.copy(
                    day = selected.toEpochDay()
                )

                lunarDialog = false
            }
        )
    }
}

// -------------------- 农历日期选择 --------------------

@Composable
fun LunarPicker(
    date: LocalDate,
    close: () -> Unit,
    choose: (LocalDate) -> Unit
) {

    val origin = remember(date) {
        CalendarEngine.lunar(date)
    }

    var year by remember {
        mutableStateOf(origin.year.toString())
    }

    var month by remember {
        mutableIntStateOf(
            kotlin.math.abs(origin.month)
        )
    }

    var day by remember {
        mutableIntStateOf(origin.day)
    }

    var leap by remember {
        mutableStateOf(origin.month < 0)
    }

    val months = listOf(
        "正月", "二月", "三月", "四月",
        "五月", "六月", "七月", "八月",
        "九月", "十月", "冬月", "腊月"
    )

    val days = listOf(
        "初一", "初二", "初三", "初四", "初五",
        "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五",
        "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五",
        "廿六", "廿七", "廿八", "廿九", "三十"
    )

    val y = year.toIntOrNull() ?: 0

    val hasLeap = remember(y, month) {

        CalendarEngine.toSolar(
            y,
            month,
            1,
            true
        ) != null
    }

    val maxDay = remember(y, month, leap) {

        if (
            CalendarEngine.toSolar(
                y,
                month,
                30,
                leap && hasLeap
            ) != null
        ) {
            30
        } else {
            29
        }
    }

    val actualDay = minOf(day, maxDay)

    val result = remember(
        y,
        month,
        actualDay,
        leap
    ) {

        CalendarEngine.toSolar(
            y,
            month,
            actualDay,
            leap && hasLeap
        )
    }

    AlertDialog(
        onDismissRequest = close,
        title = {
            Text("选择农历日期")
        },
        text = {

            Column(
                modifier = Modifier
                    .verticalScroll(
                        rememberScrollState()
                    ),
                verticalArrangement =
                    Arrangement.spacedBy(10.dp)
            ) {

                OutlinedTextField(
                    value = year,
                    onValueChange = {

                        year = it
                            .filter { c -> c.isDigit() }
                            .take(4)

                        leap = false
                    },
                    label = {
                        Text("农历年份")
                    },
                    singleLine = true
                )

                Picker(
                    "月份",
                    month,
                    (1..12).toList(),
                    { months[it - 1] }
                ) {
                    month = it
                    leap = false
                }

                if (hasLeap) {

                    ToggleRow(
                        "选择闰月",
                        leap
                    ) {
                        leap = it
                    }
                }

                Picker(
                    "日期",
                    actualDay,
                    (1..maxDay).toList(),
                    { days[it - 1] }
                ) {
                    day = it
                }

                Text(
                    if (result == null) {

                        "请选择有效日期"

                    } else {

                        "对应公历 $result"
                    },
                    color =
                        MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {

            TextButton(
                enabled = result != null,
                onClick = {
                    result?.let(choose)
                }
            ) {
                Text("确定")
            }
        },
        dismissButton = {

            TextButton(onClick = close) {
                Text("取消")
            }
        }
    )
}

// -------------------- 权限及备份设置 --------------------

@Composable
fun SettingsPage(
    refresh: Int,
    rows: List<Item>,
    allowImport: Boolean,
    close: () -> Unit
) {

    val context = LocalContext.current

    val scope = rememberCoroutineScope()

    var permissionRefresh by remember {
        mutableIntStateOf(0)
    }

    var busy by remember {
        mutableStateOf(false)
    }

    var backup by remember {
        mutableStateOf<Backup?>(null)
    }

    val notify = remember(
        refresh,
        permissionRefresh
    ) {
        canNotify(context)
    }

    val exact = remember(refresh) {
        canExact(context)
    }

    val battery = remember(refresh) {

        context.getSystemService(
            PowerManager::class.java
        )!!.isIgnoringBatteryOptimizations(
            context.packageName
        )
    }

    fun task(
        operation: suspend () -> Unit
    ) {

        if (busy) return

        busy = true

        scope.launch {

            try {

                operation()

            } catch (e: CancellationException) {

                throw e

            } catch (e: Exception) {

                toast(
                    context,
                    e.message ?: "操作失败"
                )

            } finally {

                busy = false
            }
        }
    }

    val requestNotification =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) {

            permissionRefresh++

            if (!it) {

                toast(
                    context,
                    "未取得通知权限，可在系统设置中开启"
                )
            }
        }

    val exportFile =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument(
                "application/json"
            )
        ) { uri ->

            if (uri != null) {

                task {

                    val count = Store.export(
                        context,
                        uri
                    )

                    toast(
                        context,
                        "已备份 $count 条备忘录"
                    )
                }
            }
        }

    val importFile =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->

            if (uri != null) {

                task {

                    backup = Store.readBackup(
                        context,
                        uri
                    )
                }
            }
        }

    FullPage(
        "设置与备份",
        close = {
            if (!busy) close()
        }
    ) {

        Text(
            "提醒权限",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        Text(
            "通知权限　" +
                if (notify) "已开启" else "未开启"
        )

        Button(
            onClick = {

                if (
                    Build.VERSION.SDK_INT >= 33 &&
                    !notify
                ) {

                    requestNotification.launch(
                        Manifest.permission.POST_NOTIFICATIONS
                    )

                } else {

                    launchSetting(
                        context,
                        Intent(
                            Settings.ACTION_APP_NOTIFICATION_SETTINGS
                        ).putExtra(
                            Settings.EXTRA_APP_PACKAGE,
                            context.packageName
                        )
                    )
                }
            }
        ) {

            Text("申请通知权限")
        }

        OutlinedButton(
            onClick = {

                launchSetting(
                    context,
                    Intent(
                        Settings.ACTION_APP_NOTIFICATION_SETTINGS
                    ).putExtra(
                        Settings.EXTRA_APP_PACKAGE,
                        context.packageName
                    )
                )
            }
        ) {

            Text("打开系统通知设置")
        }

        HorizontalDivider()

        Text(
            "精确闹钟　" +
                if (exact) "已开启" else "未开启"
        )

        if (Build.VERSION.SDK_INT >= 31) {

            OutlinedButton(
                onClick = {

                    launchSetting(
                        context,
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse(
                                "package:${context.packageName}"
                            )
                        )
                    )
                }
            ) {

                Text("设置准时提醒")
            }
        }

        HorizontalDivider()

        Text(
            "电池优化豁免　" +
                if (battery) "已开启" else "未开启"
        )

        OutlinedButton(
            onClick = {

                launchSetting(
                    context,
                    Intent(
                        Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
                    )
                )
            }
        ) {

            Text("打开电池优化设置")
        }

        Text(
            "如使用小米、华为、荣耀、OPPO、vivo等手机，" +
                "请在系统应用管理中检查自启动、后台运行和省电限制。",
            fontSize = 14.sp
        )

        OutlinedButton(
            onClick = {

                launchSetting(
                    context,
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse(
                            "package:${context.packageName}"
                        )
                    )
                )
            }
        ) {

            Text("打开应用详情")
        }

        OutlinedButton(
            enabled = !busy,
            onClick = {

                task {

                    Store.rebuild(context)

                    toast(context, "提醒已重新安排")
                }
            }
        ) {

            Text("重新安排全部提醒")
        }

        HorizontalDivider()

        Text(
            "本地备份",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        Text("当前共 ${rows.size} 条备忘录")

        Text(
            "JSON备份为明文文件，请保存在可信的本地位置。",
            fontSize = 13.sp
        )

        if (busy) {

            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth()
            )
        }

        Button(
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            onClick = {

                exportFile.launch(
                    "万年历备忘录_${LocalDate.now()}.json"
                )
            }
        ) {

            Text("导出全部备忘录")
        }

        OutlinedButton(
            enabled = !busy && allowImport,
            modifier = Modifier.fillMaxWidth(),
            onClick = {

                importFile.launch(
                    arrayOf(
                        "application/json",
                        "text/plain",
                        "application/octet-stream"
                    )
                )
            }
        ) {

            Text("导入 JSON 备份")
        }

        HorizontalDivider()

        Text("万年历备忘录 V1.0.0")

        Text(
            "纯本地离线版 · 无广告 · 无需登录",
            fontSize = 13.sp
        )
    }

    backup?.let { data ->

        val ids = rows.map {
            it.note.id
        }.toSet()

        val conflicts = data.items.count {
            it.note.id in ids
        }

        fun restore(overwrite: Boolean) {

            backup = null

            task {

                val count = Store.restore(
                    context,
                    data,
                    overwrite
                )

                toast(
                    context,
                    "成功恢复 $count 条备忘录"
                )
            }
        }

        AlertDialog(
            onDismissRequest = {
                backup = null
            },
            title = {
                Text("确认恢复备份")
            },
            text = {

                Text(
                    "备份包含 ${data.items.size} 条备忘录。\n" +
                        "其中 $conflicts 条与本机ID重复。\n\n" +
                        "选择覆盖将替换重复记录及关联提醒。" +
                        "其他记录保留。"
                )
            },
            confirmButton = {

                Column {

                    TextButton(
                        onClick = {
                            restore(false)
                        }
                    ) {

                        Text("跳过重复记录")
                    }

                    TextButton(
                        onClick = {
                            restore(true)
                        }
                    ) {

                        Text("覆盖重复记录")
                    }
                }
            },
            dismissButton = {

                TextButton(
                    onClick = {
                        backup = null
                    }
                ) {

                    Text("取消")
                }
            }
        )
    }
}
