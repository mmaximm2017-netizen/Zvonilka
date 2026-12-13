package ru.zvonilka.prototype

import android.os.Bundle
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import android.net.Uri
import android.view.WindowManager
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class TelegramPhotosActivity : ComponentActivity() {
    private val book by lazy { PhoneData(this) }
    private val updates by lazy { PhotoUpdates(this) }
    private val downloads=Semaphore(3)
    private var contacts by mutableStateOf(emptyList<PersonRecord>())
    private var friends by mutableStateOf(emptyList<TgPerson>())
    private var selected by mutableStateOf<TgPerson?>(null)
    private var target by mutableStateOf<PersonRecord?>(null)
    private var source by mutableStateOf<ByteArray?>(null)
    private var status by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var backups by mutableStateOf(emptyList<PersonRecord>())

    private fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy=true
        status=""
        lifecycleScope.launch {
            try { action() }
            catch (_: TimeoutCancellationException) { status="Telegram не ответил вовремя. Повторите попытку." }
            catch (e: CancellationException) { throw e }
            catch (e: TgError) { status=e.hint }
            catch (_: Exception) { status="Действие не выполнено. Проверьте сеть и доступ к контактам." }
            finally { busy=false }
        }
    }

    private suspend fun refreshBook() {
        val (all,copies)=withContext(Dispatchers.IO) {
            val people=book.localContacts()
            people to people.filter { updates.saved(it) }
        }
        contacts=all
        backups=copies
    }

    private fun loadContacts() = perform {
        status="Загружаем контакты Telegram…"
        val rows=withContext(Dispatchers.IO) { Telegram.contacts() }
        refreshBook()
        friends=rows
        status=if(rows.isEmpty()) "Список контактов Telegram пуст." else ""
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent { PhoneTheme { Surface(Modifier.fillMaxSize()) { Screen() } } }
        lifecycleScope.launch(Dispatchers.IO) { Telegram.start(applicationContext) }
    }

    @Composable private fun Login(stage: Stage) {
        var id by remember { mutableStateOf("") }
        var input by remember(stage) { mutableStateOf("") }
        val label=when(stage) {
            Stage.KEYS -> "api_hash"
            Stage.PHONE -> "Номер с кодом страны (+7…)"
            Stage.CODE -> "Код входа из Telegram или SMS"
            Stage.PASSWORD -> "Облачный пароль Telegram"
            Stage.EMAIL -> "Электронная почта"
            Stage.EMAIL_CODE -> "Код из письма"
            else -> ""
        }
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (stage==Stage.KEYS) {
                Text("Подключение Telegram",style=MaterialTheme.typography.headlineSmall)
                Text("Создайте приложение в API development tools на my.telegram.org. Введите его данные здесь. Они сохраняются на устройстве в зашифрованном виде.")
                Text("Будет создан отдельный сеанс Telegram с доступом к аккаунту. Звонилка запрашивает контакты и фото. Телефонную книгу в Telegram не отправляет.")
                TextButton(onClick={ startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://my.telegram.org/apps"))) }) { Text("Открыть my.telegram.org") }
                OutlinedTextField(id,{ id=it.filter(Char::isDigit).take(10) },label={Text("api_id")},singleLine=true,modifier=Modifier.fillMaxWidth())
            }
            if (stage==Stage.START) { LinearProgressIndicator(); Text("Подключение…") }
            if (label.isNotEmpty()) {
                OutlinedTextField(input,{input=it},label={Text(label)},singleLine=true,modifier=Modifier.fillMaxWidth(),
                    visualTransformation=if(stage in listOf(Stage.PHONE,Stage.EMAIL)) VisualTransformation.None else PasswordVisualTransformation())
                Button(enabled=!busy && input.isNotBlank(),onClick={
                    val value=input
                    input=""
                    perform { withContext(Dispatchers.IO) {
                        if (stage==Stage.KEYS) Telegram.configure(applicationContext,id.trim(),value.trim())
                        else Telegram.submit(value)
                    } }
                }) { Text("Продолжить") }
            }
            if (stage!=Stage.KEYS && stage!=Stage.CLOSED) TextButton(enabled=!busy,onClick={ disconnect() }) { Text("Отменить вход") }
            if (stage==Stage.CLOSED) TextButton(onClick={ if (Telegram.configured(this@TelegramPhotosActivity)) Telegram.start(applicationContext) else Telegram.stage.value=Stage.KEYS }) { Text("Подключить заново") }
        }
    }

    private fun disconnect() = perform {
        TelegramPhotoJob.set(this,false)
        withContext(Dispatchers.IO) { Telegram.disconnect(applicationContext) }
        friends=emptyList()
        selected=null
        status="Сеанс закрыт. Фотографии контактов сохранены."
    }

    @Composable private fun Screen() {
        val stage by Telegram.stage.collectAsState()
        val failure by Telegram.error.collectAsState()
        LaunchedEffect(stage) {
            if (stage!=Stage.READY) { friends=emptyList(); selected=null; source=null; target=null }
        }
        var query by remember { mutableStateOf("") }
        var showBackups by remember { mutableStateOf(false) }
        var undo by remember { mutableStateOf<PersonRecord?>(null) }
        var batch by remember { mutableStateOf(emptyList<Pair<TgPerson,PersonRecord>>()) }
        var options by remember { mutableStateOf(false) }
        var auto by remember { mutableStateOf(TelegramPhotoJob.enabled(this)) }
        val friend=selected
        val matches=remember(friends,contacts) { pairs(friends,contacts) }
        val writable=remember(friends,matches) { friends.mapNotNull { u ->
            matches[u.id]?.takeIf { it.editablePhoto && u.big!=0 }?.let { u to it }
        } }
        fun back() {
            if (selected!=null || showBackups) { selected=null; showBackups=false; query=""; status="" }
            else finish()
        }
        androidx.activity.compose.BackHandler(enabled=source==null) { if (!busy) back() }
        Column(Modifier.safeDrawingPadding().padding(horizontal=16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(enabled=!busy,onClick={back()}) { Text("Назад") }
                Text(if (showBackups) "Исходные фото" else friend?.name ?: "Фото Telegram",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                if (friend==null && !showBackups) Box {
                    TextButton(enabled=!busy,onClick={options=true}) { Text("Ещё") }
                    DropdownMenu(expanded=options,onDismissRequest={options=false}) {
                        DropdownMenuItem(text={Text("Исходные фото")},onClick={options=false; perform {refreshBook(); showBackups=true;query=""} })
                        if (stage==Stage.READY) {
                            DropdownMenuItem(text={Text("Загрузить заново")},onClick={options=false;loadContacts()})
                            DropdownMenuItem(text={Text(if(auto) "Отключить автообновление" else "Автообновление · раз в сутки")},onClick={
                                options=false
                                TelegramPhotoJob.set(this@TelegramPhotosActivity,!auto)
                                auto=TelegramPhotoJob.enabled(this@TelegramPhotosActivity)
                                status=if(auto) "Включено для уже перенесённых фото с точным номером по безлимитной сети. Ручные изменения пропускаются." else "Автообновление выключено."
                            })
                            DropdownMenuItem(text={Text("Завершить сеанс")},onClick={options=false;disconnect()})
                        }
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (status.isNotEmpty()) Text(status,Modifier.padding(vertical=6.dp))
            if (failure.isNotEmpty() && !showBackups) Text(failure)
            if (showBackups) {
                if (backups.isEmpty()) Text("Исходных фото для восстановления нет.")
                LazyColumn { items(backups,key={it.id}) { p ->
                    ListItem(headlineContent={Text(p.name)},supportingContent={Text(p.primary)},
                        trailingContent={TextButton(enabled=!busy,onClick={undo=p}) {Text("Вернуть")}})
                } }
                return@Column
            }
            if (stage!=Stage.READY) { Login(stage);return@Column }
            if (friends.isEmpty()) {
                Text("Вход выполнен. Сравнение номеров происходит на телефоне. Изменения фото могут синхронизироваться с аккаунтом контакта.")
                Button(enabled=!busy,onClick={loadContacts()}) {Text("Загрузить контакты Telegram")}
                return@Column
            }
            if (friend==null) {
                Text("Контактов: ${friends.size} · Совпадений: ${matches.size}")
                val empty=writable.filter { it.second.photo==null }
                Row {
                    TextButton(enabled=!busy && empty.isNotEmpty(),onClick={batch=empty}) {Text("Без фото (${empty.size})")}
                    TextButton(enabled=!busy && writable.isNotEmpty(),onClick={batch=writable}) {Text("Обновить все (${writable.size})")}
                }
            } else Text("Выберите контакт для переноса")
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("Имя или номер")})
            key(friend?.id) {
                if (friend==null) {
                    val rows=remember(query,friends,matches) {
                        friends.filter { it.name.contains(query.trim(),true) || it.phone.contains(query.trim()) }
                            .sortedByDescending { it.id in matches }
                    }
                    LazyColumn {
                        items(rows,key={it.id}) { u ->
                            val match=matches[u.id]
                            val hint=when {
                                u.big==0 -> "Нет доступного фото"
                                match==null -> "Выбрать вручную"
                                else -> "→ ${match.name} · ${match.primary}"
                            }
                            ListItem(headlineContent={Text(u.name)},supportingContent={Text(hint)},
                                leadingContent={Avatar(u)},trailingContent={match?.photo?.let { Preview(it,42) }},
                                modifier=Modifier.clickable(enabled=!busy && u.big!=0) {selected=u;query="";status=""})
                        }
                    }
                } else {
                    val rows=remember(query,contacts,friend) {
                        contacts.filter { p -> p.name.contains(query.trim(),true) || p.numbers.any {it.contains(query.trim())} }
                            .sortedByDescending { it.id==matches[friend.id]?.id }
                    }
                    LazyColumn {
                        items(rows,key={it.id}) { p ->
                            ListItem(headlineContent={Text(p.name)},supportingContent={Text(p.primary)},
                                trailingContent={Text(if (!p.editablePhoto) "Только чтение" else if(p.photo==null) "Добавить" else "Заменить")},
                                modifier=Modifier.clickable(enabled=!busy && p.editablePhoto) {
                                    perform {val bytes=withContext(Dispatchers.IO) {Telegram.image(friend.big)};target=p;source=bytes}
                                })
                        }
                    }
                }
            }
        }
        if (stage==Stage.READY && batch.isNotEmpty()) AlertDialog(onDismissRequest={batch=emptyList()},
            title={Text("Перенести фото · ${batch.size}?")},
            text={Text("По всем точным совпадениям списка, независимо от поиска. Будет заменено существующих фото: ${batch.count { it.second.photo!=null }}. Исходные фото сохранятся на телефоне. Изменения могут синхронизироваться с аккаунтом контактов.")},
            dismissButton={TextButton(onClick={batch=emptyList()}){Text("Отмена")}},
            confirmButton={TextButton(onClick={
                val requested=batch
                batch=emptyList()
                perform {
                    val count=withContext(Dispatchers.IO) {updates.batch(requested) { i -> withContext(Dispatchers.Main) {status="Фото $i из ${requested.size}"} }}
                    refreshBook()
                    status="Сохранено $count из ${requested.size}"
                }
            }) {Text("Перенести")}})
        undo?.let { person ->
            AlertDialog(onDismissRequest={undo=null},title={Text("Вернуть исходное фото?")},
                text={Text("${person.name} · ${person.primary}. Если фото не было, текущее будет удалено.")},
                dismissButton={TextButton(onClick={undo=null}) {Text("Отмена")}},
                confirmButton={TextButton(onClick={undo=null;perform {withContext(Dispatchers.IO){updates.restore(person)};refreshBook();status="Исходное состояние восстановлено."}}) {Text("Вернуть")}})
        }
        val p = target
        val img = source
        if (p != null && img != null) key(p.id) {
            var cropped by remember { mutableStateOf<ByteArray?>(null) }
            val ready = cropped
            if (ready == null) PhotoCropEditor(img,p.name,onSave={cropped=it},onDismiss={source=null})
            else AlertDialog(onDismissRequest={source=null},
                title={Text(if(p.photo==null) "Установить фото?" else "Заменить текущее фото?")},
                text={ Column {
                    Text("${friend?.name} → ${p.name}\n${p.primary}")
                    Row { p.photo?.let { Preview(it) }; Preview(ready) }
                } },
                dismissButton={TextButton(onClick={source=null}) {Text("Отмена")}},
                confirmButton={TextButton(onClick={
                    source=null
                    perform {
                        withContext(Dispatchers.IO) { updates.apply(p,requireNotNull(friend),img,ready) }
                        selected=null
                        query=""
                        refreshBook()
                        status="Фото сохранено · ${p.name}"
                    }
                }) {Text("Сохранить")}})
        }
    }

    @Composable private fun Preview(bytes: ByteArray,size:Int=84) {
        remember(bytes) { BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap() }?.let {
            Image(it,null,Modifier.padding(4.dp).size(size.dp).clip(CircleShape),contentScale=ContentScale.Crop)
        }
    }

    @Composable private fun Avatar(u:TgPerson) {
        val image by produceState<android.graphics.Bitmap?>(null,u.photoId) {
            if (u.small!=0) value=withContext(Dispatchers.IO) {
                downloads.withPermit { runCatching { val bytes=Telegram.image(u.small);BitmapFactory.decodeByteArray(bytes,0,bytes.size) }.getOrNull() }
            }
        }
        Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),contentAlignment=Alignment.Center) {
            Text(u.name.take(1))
            image?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
        }
    }
}
