package com.lunarmemo.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.util.Log

import androidx.room.*
import androidx.work.*

import com.nlf.calendar.Lunar
import com.nlf.calendar.LunarYear
import com.nlf.calendar.Solar

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit

// -------------------- 数据模型 --------------------

@Serializable
enum class Cycle {
    ONCE,
    DAILY,
    WEEKLY,
    MONTHLY,
    YEARLY,
    LUNAR_MONTHLY,
    LUNAR_YEARLY
}

fun Cycle.label(): String = when (this) {
    Cycle.ONCE -> "单次"
    Cycle.DAILY -> "每天"
    Cycle.WEEKLY -> "每周"
    Cycle.MONTHLY -> "每月公历"
    Cycle.YEARLY -> "每年公历"
    Cycle.LUNAR_MONTHLY -> "每月农历"
    Cycle.LUNAR_YEARLY -> "每年农历"
}

@Serializable
@Entity(tableName = "notes")
data class Note(
    @PrimaryKey
    val id: String,

    val title: String,
    val body: String,
    val day: Long,

    val cycle: Cycle = Cycle.ONCE,

    // 0正常月，1正常月和闰月，2仅闰月
    val leap: Int = 0,

    val lastDay: Boolean = false,

    val pinned: Boolean = false,

    val done: Boolean = false,

    val updated: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "rules",
    foreignKeys = [
        ForeignKey(
            entity = Note::class,
            parentColumns = ["id"],
            childColumns = ["owner"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("owner")]
)
data class Rule(
    @PrimaryKey
    val id: String,

    val owner: String,

    // 从当天00:00开始计算的分钟数
    val minute: Int = 540,

    val sound: Boolean = true,

    val vibration: Boolean = true,

    val ringtone: String? = null
)

@Entity(
    tableName = "fires",
    foreignKeys = [
        ForeignKey(
            entity = Rule::class,
            parentColumns = ["id"],
            childColumns = ["ruleId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class Fire(
    @PrimaryKey
    val ruleId: String,

    val nextAt: Long,

    val zone: String,

    val lastAt: Long = 0,

    val status: String = "PENDING"
)

@Serializable
data class Item(
    @Embedded
    val note: Note,

    @Relation(
        parentColumn = "id",
        entityColumn = "owner"
    )
    val rules: List<Rule>
)

@Serializable
data class Backup(
    val version: Int,
    val exportedAt: String,
    val items: List<Item>
)

fun newId(): String = UUID.randomUUID().toString()

// -------------------- Room数据库 --------------------

@Dao
interface MemoDao {

    @Transaction
    @Query(
        """
        SELECT * FROM notes
        ORDER BY pinned DESC, done ASC, updated DESC
        """
    )
    fun watch(): Flow<List<Item>>

    @Transaction
    @Query("SELECT * FROM notes")
    suspend fun all(): List<Item>

    @Query("SELECT * FROM fires")
    suspend fun fires(): List<Fire>

    @Insert
    suspend fun insertNote(note: Note)

    @Insert
    suspend fun insertRules(rules: List<Rule>)

    @Upsert
    suspend fun putFire(fire: Fire)

    @Query("DELETE FROM notes WHERE id=:id")
    suspend fun delete(id: String)

    @Query(
        """
        UPDATE notes
        SET pinned=:pin, updated=:now
        WHERE id=:id
        """
    )
    suspend fun pin(
        id: String,
        pin: Boolean,
        now: Long
    )

    @Query(
        """
        UPDATE notes
        SET done=:done, updated=:now
        WHERE id=:id
        """
    )
    suspend fun complete(
        id: String,
        done: Boolean,
        now: Long
    )

    @Query(
        """
        DELETE FROM fires
        WHERE ruleId IN (
            SELECT id FROM rules WHERE owner=:owner
        )
        """
    )
    suspend fun clearFires(owner: String)
}

@Database(
    entities = [
        Note::class,
        Rule::class,
        Fire::class
    ],
    version = 1,
    exportSchema = false
)
abstract class MemoDatabase : RoomDatabase() {
    abstract fun dao(): MemoDao
}

class MemoApp : Application() {

    override fun onCreate() {
        super.onCreate()

        Store.db = Room.databaseBuilder(
            applicationContext,
            MemoDatabase::class.java,
            "lunar_memo_v1.db"
        ).build()
    }
}

// -------------------- 农历计算 --------------------

data class DayInfo(
    val text: String,
    val month: String,
    val zodiac: String,
    val ganzhi: String,
    val term: String,
    val festival: String
)

object CalendarEngine {

    val first: LocalDate = LocalDate.of(1900, 1, 1)

    val last: LocalDate = LocalDate.of(2100, 12, 31)

    fun lunar(day: LocalDate): Lunar {
        return Solar.fromYmd(
            day.year,
            day.monthValue,
            day.dayOfMonth
        ).lunar
    }

    fun info(day: LocalDate): DayInfo {

        val solar = Solar.fromYmd(
            day.year,
            day.monthValue,
            day.dayOfMonth
        )

        val l = solar.lunar

        val festivals =
            (l.festivals + solar.festivals)
                .distinct()
                .joinToString("·")

        return DayInfo(
            text = l.dayInChinese,
            month = l.monthInChinese + "月",
            zodiac = l.yearShengXiao,
            ganzhi = l.yearInGanZhi,
            term = l.jieQi.orEmpty(),
            festival = festivals
        )
    }

    fun toSolar(
        year: Int,
        month: Int,
        day: Int,
        leap: Boolean
    ): LocalDate? {

        if (year !in 1899..2100) return null
        if (month !in 1..12) return null
        if (day !in 1..30) return null

        return runCatching {

            val m = if (leap) -month else month

            val lunarMonth = LunarYear
                .fromYear(year)
                .getMonth(m)
                ?: return null

            if (day > lunarMonth.dayCount) {
                return null
            }

            val s = Lunar.fromYmd(
                year,
                m,
                day
            ).solar

            LocalDate.of(
                s.year,
                s.month,
                s.day
            ).takeIf {
                it >= first && it <= last
            }

        }.getOrNull()
    }

    fun dates(
        note: Note,
        from: LocalDate,
        end: LocalDate
    ): Sequence<LocalDate> = sequence {

        val base = LocalDate.ofEpochDay(note.day)

        val start = maxOf(
            base,
            from,
            first
        )

        val limit = minOf(end, last)

        if (start > limit) return@sequence

        when (note.cycle) {

            Cycle.ONCE -> {
                if (base in start..limit) {
                    yield(base)
                }
            }

            Cycle.DAILY -> {

                var d = start

                while (d <= limit) {
                    yield(d)
                    d = d.plusDays(1)
                }
            }

            Cycle.WEEKLY -> {

                val offset = Math.floorMod(
                    base.dayOfWeek.value -
                        start.dayOfWeek.value,
                    7
                )

                var d = start.plusDays(
                    offset.toLong()
                )

                while (d <= limit) {
                    yield(d)
                    d = d.plusWeeks(1)
                }
            }

            Cycle.MONTHLY,
            Cycle.YEARLY -> {

                var month = YearMonth.from(start)

                val lastMonth = YearMonth.from(limit)

                while (month <= lastMonth) {

                    val allowed =
                        note.cycle == Cycle.MONTHLY ||
                        month.monthValue ==
                        base.monthValue

                    if (allowed) {

                        val requested =
                            base.dayOfMonth

                        val maximum =
                            month.lengthOfMonth()

                        if (
                            requested <= maximum ||
                            note.lastDay
                        ) {

                            val date = month.atDay(
                                minOf(requested, maximum)
                            )

                            if (date in start..limit) {
                                yield(date)
                            }
                        }
                    }

                    month = month.plusMonths(1)
                }
            }

            Cycle.LUNAR_MONTHLY,
            Cycle.LUNAR_YEARLY -> {

                val original = lunar(base)

                val targetMonth =
                    kotlin.math.abs(original.month)

                val targetDay = original.day

                val beginYear = lunar(start).year

                val endYear = lunar(limit).year

                for (year in beginYear..endYear) {

                    val months =
                        if (
                            note.cycle ==
                            Cycle.LUNAR_YEARLY
                        ) {
                            targetMonth..targetMonth
                        } else {
                            1..12
                        }

                    for (month in months) {

                        for (leap in listOf(false, true)) {

                            if (note.leap == 0 && leap) {
                                continue
                            }

                            if (note.leap == 2 && !leap) {
                                continue
                            }

                            val signedMonth =
                                if (leap) -month else month

                            val lm = LunarYear
                                .fromYear(year)
                                .getMonth(signedMonth)
                                ?: continue

                            if (
                                targetDay > lm.dayCount &&
                                !note.lastDay
                            ) {
                                continue
                            }

                            val d = toSolar(
                                year,
                                month,
                                minOf(targetDay, lm.dayCount),
                                leap
                            ) ?: continue

                            if (d in start..limit) {
                                yield(d)
                            }
                        }
                    }
                }
            }
        }
    }

    fun next(
        note: Note,
        rule: Rule,
        after: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Long? {

        if (note.done) return null

        val today = Instant
            .ofEpochMilli(after)
            .atZone(zone)
            .toLocalDate()

        return dates(
            note,
            today,
            last
        ).map { date ->

            date.atTime(
                rule.minute / 60,
                rule.minute % 60
            )
                .atZone(zone)
                .toInstant()
                .toEpochMilli()

        }.firstOrNull {
            it > after
        }
    }

    fun preview(
        note: Note,
        rule: Rule
    ): String {

        val next = next(note, rule)
            ?: return "没有未来提醒"

        return Instant
            .ofEpochMilli(next)
            .atZone(ZoneId.systemDefault())
            .format(
                DateTimeFormatter.ofPattern(
                    "yyyy年M月d日 HH:mm"
                )
            )
    }
}

// -------------------- 权限检查 --------------------

fun canNotify(context: Context): Boolean {

    if (
        Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(
            Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        return false
    }

    return context.getSystemService(
        NotificationManager::class.java
    )!!.areNotificationsEnabled()
}

fun canExact(context: Context): Boolean {

    val manager = context.getSystemService(
        AlarmManager::class.java
    )!!

    return Build.VERSION.SDK_INT < 31 ||
        manager.canScheduleExactAlarms()
}

// -------------------- 提醒通知 --------------------

object Notices {

    fun cancel(
        context: Context,
        ruleId: String
    ) {

        context.getSystemService(
            NotificationManager::class.java
        )!!.cancel(ruleId, 1)
    }

    @SuppressLint("MissingPermission")
    fun show(
        context: Context,
        note: Note,
        rule: Rule,
        at: Long
    ): Boolean {

        if (!canNotify(context)) return false

        val manager = context.getSystemService(
            NotificationManager::class.java
        )!!

        val defaultSound =
            RingtoneManager.getDefaultUri(
                RingtoneManager.TYPE_NOTIFICATION
            )

        val custom = rule.ringtone?.let {

            val uri = Uri.parse(it)

            if (
                uri.scheme == "content" &&
                context.contentResolver
                    .persistedUriPermissions
                    .any { permission ->
                        permission.uri == uri &&
                        permission.isReadPermission
                    }
            ) {
                runCatching {

                    context.contentResolver
                        .openAssetFileDescriptor(
                            uri,
                            "r"
                        )?.use { }

                    uri

                }.getOrNull()
            } else {
                null
            }
        }

        val sound = if (rule.sound) {
            custom ?: defaultSound
        } else {
            null
        }

        val profile = "$sound-${rule.vibration}"

        val channelId = "memo-" +
            UUID.nameUUIDFromBytes(
                profile.toByteArray()
            ).toString()

        if (
            manager.getNotificationChannel(
                channelId
            ) == null
        ) {

            val channel = NotificationChannel(
                channelId,
                "备忘提醒 ${channelId.takeLast(4)}",
                NotificationManager.IMPORTANCE_HIGH
            )

            channel.description = "万年历定时提醒"

            channel.enableVibration(rule.vibration)

            if (rule.vibration) {
                channel.vibrationPattern =
                    longArrayOf(
                        0, 350, 200, 350
                    )
            }

            if (sound != null) {

                val attributes =
                    AudioAttributes.Builder()
                        .setUsage(
                            AudioAttributes.USAGE_NOTIFICATION_EVENT
                        )
                        .build()

                channel.setSound(
                    sound,
                    attributes
                )

            } else {

                channel.setSound(null, null)
            }

            manager.createNotificationChannel(
                channel
            )
        }

        if (
            manager.getNotificationChannel(
                channelId
            )?.importance ==
            NotificationManager.IMPORTANCE_NONE
        ) {
            return false
        }

        val intent = Intent(
            context,
            MainActivity::class.java
        ).apply {

            data = Uri.Builder()
                .scheme("lunarmemo")
                .authority("open")
                .appendPath(note.id)
                .build()

            putExtra("noteId", note.id)

            flags =
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        val click = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        val safeVersion = Notification.Builder(
            context,
            channelId
        )
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("万年历备忘录")
            .setContentText("您有一条新的提醒")
            .build()

        val notification = Notification.Builder(
            context,
            channelId
        )
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(
                note.title.ifBlank {
                    "备忘提醒"
                }
            )
            .setContentText(
                note.body.ifBlank {
                    "点击查看详情"
                }
            )
            .setStyle(
                Notification.BigTextStyle()
                    .bigText(note.body.take(3000))
            )
            .setCategory(
                Notification.CATEGORY_REMINDER
            )
            .setVisibility(
                Notification.VISIBILITY_PRIVATE
            )
            .setPublicVersion(safeVersion)
            .setWhen(at)
            .setContentIntent(click)
            .setAutoCancel(true)
            .build()

        manager.notify(
            rule.id,
            1,
            notification
        )

        return true
    }
}

// -------------------- 数据及提醒调度 --------------------

object Store {

    lateinit var db: MemoDatabase

    private val gate = Mutex()

    val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    private fun alarmIntent(
        context: Context,
        backup: Boolean
    ): PendingIntent {

        val intent = Intent(
            context,
            AlarmReceiver::class.java
        ).apply {

            action = if (backup) {
                "com.lunarmemo.app.BACKUP"
            } else {
                "com.lunarmemo.app.ALARM"
            }
        }

        return PendingIntent.getBroadcast(
            context,
            if (backup) 2 else 1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
    }

    @SuppressLint("ScheduleExactAlarm")
    private fun installAlarm(
        context: Context,
        at: Long?
    ) {

        val manager = context.getSystemService(
            AlarmManager::class.java
        )!!

        val exact = alarmIntent(context, false)

        val backup = alarmIntent(context, true)

        manager.cancel(exact)
        manager.cancel(backup)

        if (at == null) return

        if (canExact(context)) {

            manager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                at + 300_000L,
                backup
            )

            try {

                manager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    at,
                    exact
                )

                return

            } catch (_: SecurityException) {
                // 使用非精确提醒
            }
        }

        manager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            at,
            backup
        )
    }

    private suspend fun rebuildLocked(
        context: Context
    ) {

        val dao = db.dao()

        val now = System.currentTimeMillis()

        val zone = ZoneId.systemDefault()

        val records = dao.fires()
            .associateBy { it.ruleId }

        var earliest: Long? = null

        for (item in dao.all()) {

            val note = item.note

            if (note.done) continue

            for (rule in item.rules) {

                val old = records[rule.id]

                var lastAt = old?.lastAt ?: 0L

                var status = old?.status ?: "PENDING"

                if (
                    old != null &&
                    old.zone == zone.id &&
                    old.nextAt > 0 &&
                    old.nextAt <= now &&
                    old.nextAt > lastAt
                ) {

                    val late = now - old.nextAt

                    status = if (
                        late <= 6L * 60L * 60L * 1000L
                    ) {

                        val sent = runCatching {
                            Notices.show(
                                context,
                                note,
                                rule,
                                old.nextAt
                            )
                        }.getOrDefault(false)

                        if (sent) {
                            "FIRED"
                        } else {
                            "BLOCKED"
                        }

                    } else {
                        "MISSED"
                    }

                    lastAt = old.nextAt
                }

                val next = CalendarEngine.next(
                    note,
                    rule,
                    maxOf(now, lastAt),
                    zone
                )

                dao.putFire(
                    Fire(
                        ruleId = rule.id,
                        nextAt = next ?: 0L,
                        zone = zone.id,
                        lastAt = lastAt,
                        status = status
                    )
                )

                if (next != null) {

                    earliest = minOf(
                        earliest ?: Long.MAX_VALUE,
                        next
                    )
                }
            }
        }

        installAlarm(context, earliest)
    }

    suspend fun rebuild(context: Context) {

        withContext(Dispatchers.IO) {

            gate.withLock {

                rebuildLocked(
                    context.applicationContext
                )
            }
        }
    }

    suspend fun save(
        context: Context,
        item: Item
    ) {

        withContext(Dispatchers.IO) {

            gate.withLock {

                val dao = db.dao()

                val previous = dao.all()
                    .find {
                        it.note.id == item.note.id
                    }

                db.withTransaction {

                    dao.delete(item.note.id)

                    dao.insertNote(
                        item.note.copy(
                            updated =
                                System.currentTimeMillis()
                        )
                    )

                    if (item.rules.isNotEmpty()) {
                        dao.insertRules(item.rules)
                    }
                }

                previous?.rules?.forEach {

                    Notices.cancel(context, it.id)
                }

                rebuildLocked(context)
            }
        }
    }

    suspend fun remove(
        context: Context,
        item: Item
    ) {

        withContext(Dispatchers.IO) {

            gate.withLock {

                db.dao().delete(item.note.id)

                item.rules.forEach {

                    Notices.cancel(context, it.id)
                }

                rebuildLocked(context)
            }
        }
    }

    suspend fun toggleDone(
        context: Context,
        item: Item
    ) {

        withContext(Dispatchers.IO) {

            gate.withLock {

                db.withTransaction {

                    db.dao().complete(
                        item.note.id,
                        !item.note.done,
                        System.currentTimeMillis()
                    )

                    db.dao().clearFires(
                        item.note.id
                    )
                }

                item.rules.forEach {

                    Notices.cancel(context, it.id)
                }

                rebuildLocked(context)
            }
        }
    }

    suspend fun togglePin(item: Item) {

        gate.withLock {

            db.dao().pin(
                item.note.id,
                !item.note.pinned,
                System.currentTimeMillis()
            )
        }
    }

    // -------------------- JSON备份 --------------------

    suspend fun export(
        context: Context,
        uri: Uri
    ): Int = withContext(Dispatchers.IO) {

        val data = Backup(
            version = 1,
            exportedAt = Instant.now().toString(),
            items = db.dao().all()
        )

        val bytes = json.encodeToString(data)
            .toByteArray(Charsets.UTF_8)

        require(bytes.size <= 32 * 1024 * 1024) {
            "备份超过32MB"
        }

        val stream = context.contentResolver
            .openOutputStream(uri, "wt")
            ?: error("无法创建文件")

        stream.use {
            it.write(bytes)
            it.flush()
        }

        data.items.size
    }

    suspend fun readBackup(
        context: Context,
        uri: Uri
    ): Backup = withContext(Dispatchers.IO) {

        val stream = context.contentResolver
            .openInputStream(uri)
            ?: error("无法打开文件")

        val output = ByteArrayOutputStream()

        stream.use { input ->

            val buffer = ByteArray(8192)

            while (true) {

                val n = input.read(buffer)

                if (n < 0) break

                require(
                    output.size() + n <= 32 * 1024 * 1024
                ) {
                    "文件超过32MB"
                }

                output.write(buffer, 0, n)
            }
        }

        val text = output
            .toByteArray()
            .toString(Charsets.UTF_8)
            .removePrefix("\uFEFF")

        val data = json.decodeFromString<Backup>(
            text
        )

        require(data.version == 1) {
            "不支持此备份版本"
        }

        Instant.parse(data.exportedAt)

        val noteIds = hashSetOf<String>()

        val ruleIds = hashSetOf<String>()

        for (item in data.items) {

            val n = item.note

            require(
                n.id.isNotBlank() &&
                n.id.length <= 128 &&
                noteIds.add(n.id)
            ) {
                "备忘录ID无效或重复"
            }

            require(
                n.title.isNotBlank() ||
                n.body.isNotBlank()
            )

            require(
                LocalDate.ofEpochDay(n.day).year
                    in 1900..2100
            )

            require(n.leap in 0..2)

            for (rule in item.rules) {

                require(
                    rule.id.isNotBlank() &&
                    rule.id.length <= 128 &&
                    ruleIds.add(rule.id)
                )

                require(rule.owner == n.id)

                require(rule.minute in 0..1439)

                if (rule.ringtone != null) {

                    require(
                        Uri.parse(rule.ringtone)
                            .scheme == "content"
                    )
                }
            }
        }

        data
    }

    suspend fun restore(
        context: Context,
        backup: Backup,
        overwrite: Boolean
    ): Int = withContext(Dispatchers.IO) {

        gate.withLock {

            val dao = db.dao()

            val existing = dao.all()
                .associateBy { it.note.id }

            val cancelled = mutableListOf<String>()

            var count = 0

            db.withTransaction {

                for (item in backup.items) {

                    val note = item.note

                    val old = existing[note.id]

                    if (old != null && !overwrite) {
                        continue
                    }

                    old?.rules?.forEach {
                        cancelled.add(it.id)
                    }

                    dao.delete(note.id)

                    dao.insertNote(note)

                    val rules = item.rules.map { rule ->

                        val usable =
                            rule.ringtone?.takeIf { value ->

                                context.contentResolver
                                    .persistedUriPermissions
                                    .any { permission ->

                                        permission.isReadPermission &&
                                        permission.uri.toString() ==
                                            value
                                    }
                            }

                        rule.copy(
                            id = newId(),
                            owner = note.id,
                            ringtone = usable
                        )
                    }

                    if (rules.isNotEmpty()) {
                        dao.insertRules(rules)
                    }

                    count++
                }
            }

            cancelled.forEach {
                Notices.cancel(context, it)
            }

            rebuildLocked(context)

            count
        }
    }
}

// -------------------- 后台恢复 --------------------

class RestoreWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {

        return try {

            Store.rebuild(applicationContext)

            Result.success()

        } catch (e: CancellationException) {

            throw e

        } catch (e: Exception) {

            Log.e("LunarMemo", "恢复失败", e)

            if (runAttemptCount < 5) {
                Result.retry()
            } else {
                Result.failure()
            }
        }
    }
}

fun enqueueRestore(context: Context) {

    val request =
        OneTimeWorkRequestBuilder<RestoreWorker>()
            .build()

    WorkManager.getInstance(
        context.applicationContext
    ).enqueueUniqueWork(
        "lunar-memo-restore",
        ExistingWorkPolicy.APPEND_OR_REPLACE,
        request
    )
}

class RestoreReceiver : BroadcastReceiver() {

    override fun onReceive(
        context: Context,
        intent: Intent
    ) {

        enqueueRestore(
            context.applicationContext
        )
    }
}

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(
        context: Context,
        intent: Intent
    ) {

        val pending = goAsync()

        val app = context.applicationContext

        CoroutineScope(
            SupervisorJob() + Dispatchers.IO
        ).launch {

            try {

                withTimeout(7000L) {
                    Store.rebuild(app)
                }

            } catch (e: Exception) {

                Log.e(
                    "LunarMemo",
                    "提醒处理失败",
                    e
                )

                enqueueRestore(app)

            } finally {

                pending.finish()
            }
        }
    }
}
