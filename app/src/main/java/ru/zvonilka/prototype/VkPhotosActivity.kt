package ru.zvonilka.prototype

import android.os.Bundle
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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

class VkPhotosActivity : ComponentActivity() {
    private val downloads = Dispatchers.IO.limitedParallelism(2)
    private val book by lazy { PhoneData(this) }
    private var contacts by mutableStateOf(emptyList<PersonRecord>())
    private var friends by mutableStateOf(emptyList<VkFriend>())
    private var selected by mutableStateOf<VkFriend?>(null)
    private var target by mutableStateOf<PersonRecord?>(null)
    private var source by mutableStateOf<ByteArray?>(null)
    private var status by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var attempted by mutableStateOf(false)
    private val shots = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) perform {
            val rows = withContext(Dispatchers.IO) {
                VkShots.load(applicationContext,uris) { n ->
                    withContext(Dispatchers.Main) { status = "Снимок $n из ${uris.size}" }
                }
            }
            if (rows.isEmpty()) throw VkError("Строки не найдены. Нужен снимок списка друзей VK с кнопками сообщений справа.")
            val combined = (friends.filter { it.localPhoto != null } + rows).distinctBy { it.localPhoto.contentHashCode() }
            showFriends(combined.take(500))
            status = if (combined.size > 500) "Показаны первые 500 записей" else "Проверьте имена и фотографии перед сохранением."
        }
    }
    private val fullPhoto = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform {
            val photo = withContext(Dispatchers.IO) { book.photo(uri) }
            selected = VkFriend(Long.MIN_VALUE,"Фото из галереи",null,photo)
        }
    }
    private val file = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform {
            val rows = withContext(Dispatchers.IO) {
                VkApi.parse(requireNotNull(contentResolver.openInputStream(uri)).vkBytes()).second.distinctBy { it.id }
            }
            showFriends(rows)
        }
    }

    private fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = ""
        lifecycleScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: VkError) { status = e.hint }
            catch (_: Exception) { status = "Не удалось выполнить действие. Проверьте сеть, файл и доступ к контактам." }
            finally { busy = false }
        }
    }

    private suspend fun showFriends(rows: List<VkFriend>) {
        contacts = withContext(Dispatchers.IO) { book.localContacts() }
        friends = rows
        status = if (rows.isEmpty()) "Список друзей пуст" else ""
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        attempted = savedInstanceState?.getBoolean("attempted") ?: false
        setContent { PhoneTheme { Surface(Modifier.fillMaxSize()) { Screen() } } }
        handleResult(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("attempted",attempted)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleResult(intent)
    }

    private fun openVk(extra: Boolean) {
        attempted = true
        status = "Завершите вход в браузере. Если VK не вернул вас в приложение, повторите вход."
        try {
            startActivity(Intent(Intent.ACTION_VIEW,VkBrowser.begin(extra)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: Exception) { status = "Не удалось открыть браузер." }
    }

    private fun handleResult(result: Intent) {
        val outcome = result.getStringExtra("vk_result") ?: return
        result.removeExtra("vk_result")
        attempted = true
        if (outcome != "ok") {
            status = when(outcome) {
                "access_denied" -> "Вход отменён или отклонён."
                "invalid_scope" -> "VK ID отклонил запрошенные права. Попробуйте обычный вход."
                "expired" -> "Время входа истекло."
                "invalid_request" -> "VK ID отклонил запрос входа (invalid_request)."
                else -> "VK ID не завершил вход. Повторите попытку."
            }
            return
        }
        val grant = VkBrowser.consume() ?: run { status = "Повторите вход в VK ID."; return }
        perform {
            status = "Проверяем ответ VK ID…"
            val token = try { withContext(Dispatchers.IO) { VkBrowser.exchange(grant) } }
                catch (_: java.io.IOException) { throw VkError("Нет ответа от VK ID при обмене кода.") }
            status = "Вход выполнен. Загружаем друзей…"
            val rows = try { withContext(Dispatchers.IO) { VkApi.load(token) } }
                catch (e: VkError) { throw VkError("Вход выполнен. " + e.hint) }
                catch (_: java.io.IOException) { throw VkError("Вход выполнен. Нет ответа от API друзей.") }
            showFriends(rows)
        }
    }

    @Composable private fun Screen() {
        var query by remember { mutableStateOf("") }
        val friend = selected
        val matches = remember(friends,contacts) { vkPairs(friends,contacts) }
        fun back() {
            if (friend == null) finish() else { selected = null; query = ""; status = "" }
        }
        androidx.activity.compose.BackHandler(enabled = source == null) { if (!busy) back() }
        Column(Modifier.safeDrawingPadding().padding(horizontal=16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(enabled=!busy,onClick={back()}) { Text("Назад") }
                Text(friend?.name ?: "Друзья ВКонтакте",style=MaterialTheme.typography.titleLarge)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (status.isNotEmpty()) Text(status,Modifier.padding(vertical=8.dp))
            if (friend == null) {
                Button(enabled=!busy,onClick={shots.launch(arrayOf("image/*"))}) {
                    Text(if (friends.isEmpty()) "Выбрать скриншоты VK" else "Добавить скриншоты")
                }
                if (friends.isEmpty()) {
                    Text("Откройте список друзей в VK и сделайте снимки экрана. Выберите сразу несколько. Имена и фото распознаются на телефоне.")
                    TextButton(enabled=!busy,onClick={fullPhoto.launch(arrayOf("image/*"))}) { Text("Выбрать отдельное фото") }
                    TextButton(enabled=!busy,onClick={file.launch(arrayOf("application/json","text/plain","application/octet-stream"))}) { Text("Открыть список из JSON") }
                    TextButton(enabled=!busy,onClick={openVk(attempted)}) { Text("Вход через VK ID") }
                    return@Column
                }
                Text("Друзей: ${friends.size} · Совпадений: ${matches.size}")
            } else {
                Text("Выберите контакт. Фото может синхронизироваться с его аккаунтом.")
            }
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
                placeholder={ Text(if (friend==null) "Найти друга" else "Имя или номер контакта") })
            key(friend?.id) {
                if (friend == null) {
                    val rows = remember(query,friends,matches) {
                        friends.filter { it.name.contains(query.trim(),true) }.sortedByDescending { it.id in matches }
                    }
                    LazyColumn {
                        items(rows,key={it.id}) { f ->
                            val match = matches[f.id]
                            val hint = when {
                                f.url == null && f.localPhoto == null -> "Нет доступного фото"
                                match == null -> "Выбрать контакт вручную"
                                else -> "Совпадение · ${match.name} ${match.primary}"
                            }
                            ListItem(headlineContent={Text(f.name)},supportingContent={Text(hint)},
                                leadingContent={Avatar(f)},
                                modifier=Modifier.clickable(enabled=!busy && (f.url!=null || f.localPhoto!=null)) { selected=f; query=""; status="" })
                        }
                    }
                } else {
                    val rows = remember(query,contacts,friend) {
                        contacts.filter { p -> p.name.contains(query.trim(),true) || p.numbers.any { it.contains(query.trim()) } }
                            .sortedByDescending { it.id == matches[friend.id]?.id }
                    }
                    if (rows.isEmpty()) Text("Нет доступных контактов")
                    LazyColumn {
                        items(rows,key={it.id}) { p ->
                            val allowed = !p.readOnly && (p.writableLocal || p.writeFlagKnown)
                            val label = when {
                                !allowed -> "Только чтение"
                                p.photo != null -> "Заменить фото"
                                else -> "Добавить фото"
                            }
                            ListItem(headlineContent={Text(p.name)},supportingContent={Text(p.primary)},
                                trailingContent={Text(label)},modifier=Modifier.clickable(enabled=allowed && !busy) {
                                    perform {
                                        val bytes = withContext(Dispatchers.IO) { friend.localPhoto ?: book.importPhoto(VkApi.photo(requireNotNull(friend.url))) }
                                        target=p
                                        source=bytes
                                    }
                                })
                        }
                    }
                }
            }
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
                        withContext(Dispatchers.IO) { book.setVkPhoto(p,ready,img) }
                        selected=null
                        query=""
                        contacts=withContext(Dispatchers.IO) { book.localContacts() }
                        status="Фото сохранено · ${p.name}"
                    }
                }) {Text("Сохранить")}})
        }
    }

    @Composable private fun Preview(bytes: ByteArray) {
        remember(bytes) { BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap() }?.let {
            Image(it,null,Modifier.padding(4.dp).size(84.dp).clip(CircleShape),contentScale=ContentScale.Crop)
        }
    }

    @Composable private fun Avatar(f: VkFriend) {
        val bitmap by produceState<android.graphics.Bitmap?>(null,f.id) {
            f.localPhoto?.let { value=BitmapFactory.decodeByteArray(it,0,it.size); return@produceState }
            val url = f.url ?: return@produceState
            value=withContext(downloads) {
                runCatching {
                    val bytes=book.importPhoto(VkApi.photo(url))
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply { inSampleSize=4 })
                }.getOrNull()
            }
        }
        Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment=Alignment.Center) {
            Text(f.name.take(1))
            bitmap?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
        }
    }
}
