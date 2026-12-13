package ru.zvonilka.prototype

import android.app.job.*
import android.content.ComponentName
import android.content.Context
import java.security.MessageDigest
import java.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun phoneKey(value: String): String? {
    if (value.any { !it.isDigit() && it !in " -()+." }) return null
    val n = value.filter { it in '0'..'9' }
    return when {
        n.length == 11 && n.startsWith("8") && !value.trim().startsWith("+") -> "7"+n.drop(1)
        n.length in 10..15 -> n
        else -> null
    }
}
internal fun pairs(users: List<TgPerson>, book: List<PersonRecord>): Map<Long, PersonRecord> {
    val index = book.flatMap { p -> p.numbers.mapNotNull(::phoneKey).distinct().map { it to p } }.groupBy({it.first},{it.second})
    val byNumber = users.groupBy { phoneKey(it.phone) }
    val raw = users.mapNotNull { u ->
        val key = phoneKey(u.phone) ?: return@mapNotNull null
        if (byNumber[key]?.size!=1) return@mapNotNull null
        u.id to (index[key]?.singleOrNull() ?: return@mapNotNull null)
    }
    val counts = raw.groupingBy { it.second.id }.eachCount()
    return raw.filter { counts[it.second.id] == 1 }.toMap()
}
internal val PersonRecord.editablePhoto get() = id>=0 && !readOnly && (writableLocal || writeFlagKnown)
internal fun digest(data: ByteArray?) = MessageDigest.getInstance("SHA-256").digest(data ?: byteArrayOf()).joinToString("") { "%02x".format(it) }
internal fun identity(p: PersonRecord) = digest("${p.contactId}|${p.name}|${p.numbers.sorted()}".toByteArray())

internal class PhotoUpdates(private val c: Context) {
    private val book = PhoneData(c)
    private fun backup(p: PersonRecord) = "backup-${p.id}-${identity(p)}"
    private fun link(p: PersonRecord) = "link-${p.id}-${identity(p)}"
    fun saved(p: PersonRecord) = Vault.file(c,backup(p)).exists()
    fun linked(p: PersonRecord) = Vault.file(c,link(p)).exists()
    private fun state(p: PersonRecord) = String(Vault.read(c,link(p))).split(':')
    suspend fun apply(p: PersonRecord,u: TgPerson,original: ByteArray,photo: ByteArray,auto: Boolean=false) = lock.withLock {
        if (auto && !eligible(p,u)) throw TgError("Контакт изменился.")
        if (!saved(p)) {
            val old = p.photo?.let { runCatching { book.editPhoto(p.id) }.getOrNull() ?: it }
            Vault.write(c,backup(p),old ?: byteArrayOf())
        }
        book.setTelegramPhoto(p,photo,original)
        val hash = digest(book.tgThumbnail(p.id))
        Vault.write(c,link(p),"${u.id}:${u.photoId}:$hash".toByteArray())
    }
    private fun eligible(p: PersonRecord,u: TgPerson): Boolean {
        if (!linked(p) || p.photo==null) return false
        val s = state(p)
        return s.size==3 && s[0]==u.id.toString() && s[1]!=u.photoId.toString() && s[2]==digest(p.photo)
    }
    suspend fun restore(p: PersonRecord) = lock.withLock {
        val old = Vault.read(c,backup(p)).takeIf { it.isNotEmpty() }
        book.setTelegramPhoto(p,old?.let { book.importPhoto(it) },old)
        Vault.file(c,link(p)).delete()
        Vault.file(c,backup(p)).delete()
        Unit
    }
    suspend fun batch(items: List<Pair<TgPerson,PersonRecord>>,auto: Boolean=false, progress: suspend (Int)->Unit={}): Int {
        var count=0
        for ((i,item) in items.withIndex()) {
            currentCoroutineContext().ensureActive()
            progress(i+1)
            val (u,p) = item
            try {
                if (auto && !eligible(p,u)) continue
                val raw = Telegram.image(u.big)
                apply(p,u,raw,book.importPhoto(raw),auto)
                count++
            } catch (_: TimeoutCancellationException) { break }
              catch (e: CancellationException) { throw e }
              catch (_: Exception) { continue }
        }
        return count
    }
    companion object { private val lock=Mutex() }
}

class TelegramPhotoJob : JobService() {
    private var running: Job?=null
    override fun onStartJob(params: JobParameters): Boolean {
        running = CoroutineScope(Dispatchers.IO).launch {
            try {
                if (!Telegram.configured(this@TelegramPhotoJob)) return@launch
                Telegram.start(this@TelegramPhotoJob)
                withTimeout(60000) { Telegram.stage.first { it==Stage.READY } }
                val users=Telegram.contacts()
                val map=pairs(users,PhoneData(this@TelegramPhotoJob).localContacts())
                val updates=PhotoUpdates(this@TelegramPhotoJob)
                updates.batch(users.filter { it.big!=0 }.mapNotNull { u ->
                    map[u.id]?.takeIf { it.editablePhoto && updates.linked(it) }?.let { u to it }
                },true)
            } catch (_: Exception) { /* A later scheduled run can retry. */ }
            finally { if (isActive) jobFinished(params,false) }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { running?.cancel(); return false }
    companion object {
        private const val ID=42517
        fun enabled(c: Context) = c.getSystemService(JobScheduler::class.java).getPendingJob(ID)!=null
        fun set(c: Context,on: Boolean) {
            val scheduler=c.getSystemService(JobScheduler::class.java)
            if (!on) scheduler.cancel(ID) else scheduler.schedule(JobInfo.Builder(ID,ComponentName(c,TelegramPhotoJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPeriodic(86400000L).setPersisted(true).build())
        }
    }
}
