package ru.zvonilka.prototype

import android.Manifest
import android.app.role.RoleManager
import android.content.*
import android.os.Bundle
import android.net.Uri
import android.provider.CallLog
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.*
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.Locale

private object HistoryCache {
    @Volatile var items:List<HistoryRecord> = emptyList()
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(ThemeSettings.wrap(base)) }
    private var pendingDelete=emptySet<Long>()
    private val deletePermission=registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val ids=pendingDelete;pendingDelete=emptySet()
        if(granted) deleteCalls(ids) else error="Удаление недоступно: разрешите изменение журнала в настройках приложения."
    }
    private fun deleteCalls(ids:Set<Long>) {
        if(ids.isEmpty()) return
        if(!data.allowed(Manifest.permission.WRITE_CALL_LOG)) { pendingDelete=ids;deletePermission.launch(Manifest.permission.WRITE_CALL_LOG);return }
        lifecycleScope.launch {
            loading=true
            try {
                runCatching { withContext(Dispatchers.IO) { data.deleteHistory(ids) } }
                    .onSuccess {
                        history=history.filterNot{it.id in ids};HistoryCache.items=history
                        withContext(Dispatchers.IO){HistorySnapshot.save(this@MainActivity,history)}
                        toast("Записи удалены")
                    }
                    .onFailure { error="Не удалось удалить записи: ${it.message}" }
            } finally { loading=false }
            refresh()
        }
    }
    private fun confirmDelete(ids:Set<Long>) {
        confirmation=(if(ids.size==1) "Удалить этот вызов из журнала телефона?" else "Удалить выбранные вызовы (${ids.size}) из журнала телефона?") to { deleteCalls(ids) }
    }
    private val data by lazy { PhoneData(this) }
    private var people by mutableStateOf(emptyList<PersonRecord>())
    private var source by mutableStateOf("Все вместе")
    private var history by mutableStateOf(HistoryCache.items)
    private var error by mutableStateOf<String?>(null)
    private var loading by mutableStateOf(false)
    private var tab by mutableIntStateOf(0)
    private var number by mutableStateOf("")
    private var settings by mutableStateOf(false)
    private var edit by mutableStateOf<PersonRecord?>(null)
    private var editing by mutableStateOf(false)
    private var photoPreviewName by mutableStateOf("")
    private var cropSource by mutableStateOf<ByteArray?>(null)
    private var photoOriginal:ByteArray?=null
    private var photoDraft by mutableStateOf<ByteArray?>(null)
    private var changedPhoto by mutableStateOf(false)
    private var selected by mutableStateOf<PersonRecord?>(null)
    private var confirmation by mutableStateOf<Pair<String,()->Unit>?>(null)
    private var simEditing by mutableStateOf<Pair<SimBook,SimSource?>?>(null)
    private var simStatus by mutableStateOf("")
    private var missedCount by mutableIntStateOf(0)
    private val missedListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_->missedCount=MissedCalls.count(this) }
    private var callScreenIssue by mutableStateOf<String?>(null)
    private var simRevision by mutableIntStateOf(0)
    private var refreshJob:Job?=null
    private val photoPicker=registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null) lifecycleScope.launch { runCatching { withContext(Dispatchers.IO) { data.photo(uri) } }.onSuccess { cropSource=it }.onFailure { error="Не удалось прочитать фото" } }
    }
    private val export=registerForActivityResult(ActivityResultContracts.CreateDocument("text/vcard")) { uri ->
        if(uri!=null) work { val bytes=Vcf.encode(data.exportContacts(people)).toByteArray(Charsets.UTF_8);contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Файл недоступен") }
    }
    private val importFile=registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { contentResolver.openInputStream(uri)?.use { input ->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(true) { val n=input.read(buffer);if(n<0) break;require(out.size()+n<=32_000_000){"Файл больше 32 МБ"};out.write(buffer,0,n) }
                var photoBytes=0
                Vcf.decode(out.toByteArray().toString(Charsets.UTF_8)).map { p->val photo=p.photo?.let(data::importPhoto);photoBytes+=photo?.size ?: 0;require(photoBytes<=Vcf.MAX_PHOTOS){"В VCF слишком много фотографий"};p.copy(photo=photo) }
            } ?: error("Файл недоступен") } }.onSuccess { entries ->
                val existing=people.filter{it.id>=0}.map(Vcf::contactKey).toSet()
                val fresh=entries.distinctBy(Vcf::contactKey).filter{Vcf.contactKey(it) !in existing}
                if(fresh.isEmpty()){toast("Все контакты уже есть в телефоне");return@onSuccess}
                confirmation="Добавить ${fresh.size} контактов с фото в память телефона? Пропущено совпадений: ${entries.size-fresh.size}. Существующие не заменяются." to {
                    work { var added=0; try { fresh.forEach { data.save(null,it.name,it.numbers,it.photo,it.photo!=null);added++ } } catch(e:Exception) { error("Добавлено $added из ${fresh.size}. ${e.message}") } }
                }
            }.onFailure { error=it.message }
        }
    }
    private val permissions=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        number=savedInstanceState?.getString("number").orEmpty()
        tab=savedInstanceState?.getInt("tab") ?: if(BuildConfig.DEBUG) 1 else 0
        source=getSharedPreferences("settings",0).getString("contactSource","Все вместе") ?: "Все вместе"
        settings=savedInstanceState?.getBoolean("settings") ?: false
        pendingDelete=savedInstanceState?.getLongArray("pendingDelete")?.toSet().orEmpty()
        if(history.isEmpty()) { history=HistorySnapshot.load(this);HistoryCache.items=history }
        if(savedInstanceState==null) handle(intent)
        setContent { PhoneTheme { App() } }
    }
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent);setIntent(intent);handle(intent) }
    private fun handle(intent:Intent) {
        if(intent.action=="recent") { tab=0;settings=false;selected=null }
        if(intent.action==Intent.ACTION_DIAL) { tab=2;number=NumberTools.clean(intent.data?.schemeSpecificPart.orEmpty()) }
    }
    override fun onSaveInstanceState(outState:Bundle) { outState.putString("number",number);outState.putInt("tab",tab);outState.putBoolean("settings",settings);outState.putLongArray("pendingDelete",pendingDelete.toLongArray());super.onSaveInstanceState(outState) }
    override fun onStart() {super.onStart();getSharedPreferences("missed",0).registerOnSharedPreferenceChangeListener(missedListener);missedCount=MissedCalls.count(this)}
    override fun onStop() {getSharedPreferences("missed",0).unregisterOnSharedPreferenceChangeListener(missedListener);super.onStop()}
    override fun onResume() { super.onResume();callScreenIssue=CallScreenAccess.issue(this);refresh() }
    private fun refresh() {
        refreshJob?.cancel()
        refreshJob=lifecycleScope.launch {
            val historyLoad=async(Dispatchers.IO) { runCatching { data.history() } }
            val contactsLoad=async(Dispatchers.IO) { runCatching { data.contacts() } }

            historyLoad.await()
                .onSuccess { h->
                    history=h;HistoryCache.items=h
                    withContext(Dispatchers.IO){HistorySnapshot.save(this@MainActivity,h)}
                    if(tab==0) MissedCalls.clear(this@MainActivity)
                }
                .onFailure { if(it !is CancellationException) error="Не удалось загрузить журнал: ${it.message}" }

            contactsLoad.await()
                .onSuccess { p-> people=p;simStatus=data.sim.status;ContactCache.people=p;selected=selected?.let { old->p.find { it.id==old.id } } }
                .onFailure { if(it !is CancellationException) error="Не удалось загрузить контакты: ${it.message}" }
        }
    }
    private fun work(action:()->Unit) {
        lifecycleScope.launch {
            loading=true
            try { runCatching { withContext(Dispatchers.IO) { action() } }.onFailure { error=it.message ?: "Операция не выполнена" } }
            finally { loading=false }
            refresh()
        }
    }
    private fun toast(s:String)=android.widget.Toast.makeText(this,s,android.widget.Toast.LENGTH_SHORT).show()
    private fun setup() {
        if(BuildConfig.DEBUG) {
            if(!data.allowed(Manifest.permission.READ_CONTACTS)) permissions.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            else toast("Доступ к контактам разрешён")
            return
        }
        val roles=getSystemService(RoleManager::class.java)
        if(!roles.isRoleHeld(RoleManager.ROLE_DIALER)) {
            if(roles.isRoleAvailable(RoleManager.ROLE_DIALER)) startActivity(roles.createRequestRoleIntent(RoleManager.ROLE_DIALER))
            return
        }
        val list=mutableListOf(Manifest.permission.CALL_PHONE,Manifest.permission.READ_CONTACTS,Manifest.permission.WRITE_CONTACTS,Manifest.permission.READ_CALL_LOG,Manifest.permission.WRITE_CALL_LOG,Manifest.permission.READ_PHONE_STATE)
        if(android.os.Build.VERSION.SDK_INT>=33) list.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing=list.filter { !data.allowed(it) }
        if(missing.isNotEmpty()) { permissions.launch(missing.toTypedArray());return }
        val manager=getSystemService(android.app.NotificationManager::class.java)
        if(android.os.Build.VERSION.SDK_INT>=34 && !manager.canUseFullScreenIntent()) startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,Uri.parse("package:$packageName")))
        else toast("Разрешения настроены")
    }
    private fun dial(value:String)=Dialing.place(this,value) { setup() }
    private fun editorLocal(p:PersonRecord?) { edit=p;photoDraft=p?.photo;photoOriginal=null;cropSource=null;changedPhoto=false;editing=true }
    private var pendingContactWrite:(()->Unit)?=null
    private val contactPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ granted->
        val action=pendingContactWrite;pendingContactWrite=null
        if(granted) action?.invoke() else toast("Для изменения контакта разрешите доступ к контактам в настройках приложения")
    }
    private fun canWrite(action:()->Unit):Boolean {
        if(data.allowed(Manifest.permission.WRITE_CONTACTS)) return true
        pendingContactWrite=action;contactPermission.launch(Manifest.permission.WRITE_CONTACTS);return false
    }
    private fun editAccount(p:PersonRecord){
        if(p.readOnly){toast("Этот аккаунт разрешает только чтение");return}
        val uri=ContentUris.withAppendedId(android.provider.ContactsContract.Contacts.CONTENT_URI,p.contactId)
        try { startActivity(Intent(Intent.ACTION_EDIT,uri).putExtra("finishActivityOnSaveCompleted",true)) } catch(_:ActivityNotFoundException){toast("Нет системного редактора контактов")}
    }
    private fun editor(p:PersonRecord?) {
        if(!canWrite { editor(p) })return
        if(p?.readOnly==true && p.simSources.isEmpty()){toast("Запись доступна только для чтения");return}
        if(p==null) {
            lifecycleScope.launch {
                val books=withContext(Dispatchers.IO){data.sim.books()}
                if(books.isEmpty()) editorLocal(null)
                else android.app.AlertDialog.Builder(this@MainActivity).setTitle("Где сохранить контакт?")
                    .setItems((listOf("Телефон")+books.map{it.label}).toTypedArray()){_,i->if(i==0)editorLocal(null) else simEditing=books[i-1] to null}.setNegativeButton("Отмена",null).show()
            };return
        }
        if(p.simSources.isEmpty()) {if(p.writableLocal)editorLocal(p) else editAccount(p);return}
        val local=p.id>=0
        val labels=(if(local)listOf("Телефон")else emptyList())+p.simSources.map{it.book.label+" · "+it.name}
        android.app.AlertDialog.Builder(this).setTitle("Какую запись изменить?").setItems(labels.toTypedArray()){_,i->
            if(local && i==0){if(!p.writableLocal || p.readOnly) editAccount(p) else editorLocal(p)} else p.simSources[i-(if(local)1 else 0)].let{simEditing=it.book to it}
        }.setNegativeButton("Отмена",null).show()
    }
    private fun deletePerson(p:PersonRecord) {
        if(!canWrite { deletePerson(p) })return
        fun local(){if(!p.writableLocal && !p.writeFlagKnown){
            confirmation="Телефон не сообщает права аккаунта. Открыть системную карточку для удаления?" to {
                try { startActivity(Intent(Intent.ACTION_VIEW,ContentUris.withAppendedId(android.provider.ContactsContract.Contacts.CONTENT_URI,p.contactId))) } catch(_:ActivityNotFoundException){toast("Системная карточка недоступна")}
            };return
        };if(p.readOnly){toast("Запись доступна только для чтения");return};confirmation= if(p.writableLocal) "Удалить ${p.name} из памяти телефона?" to {selected=null;work{data.deleteContact(p.id)}} else "Удалить ${p.name} из аккаунта? Удаление может синхронизироваться с другими устройствами." to {selected=null;work{data.deleteAccountRecord(p)}}}
        fun sim(source:SimSource){confirmation="Удалить ${source.name} с ${source.book.label}?" to {selected=null;work{data.sim.delete(source)}}}
        if(p.simSources.isEmpty()){local();return}
        val hasLocal=p.id>=0
        val labels=(if(hasLocal)listOf("Телефон")else emptyList())+p.simSources.map{it.book.label+" · "+it.name}
        android.app.AlertDialog.Builder(this).setTitle("Какую запись удалить?").setItems(labels.toTypedArray()){_,i->if(hasLocal && i==0)local() else sim(p.simSources[i-(if(hasLocal)1 else 0)])}.setNegativeButton("Отмена",null).show()
    }
    @Composable private fun SimEditor(book:SimBook,source:SimSource?) {
        var name by remember(book,source){mutableStateOf(source?.name.orEmpty())}
        var num by remember(book,source){mutableStateOf(source?.number.orEmpty())}
        AlertDialog(onDismissRequest={if(!loading)simEditing=null},title={Text(book.label+" · контакт")},text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("На SIM сохраняются имя и один номер. Фото хранится только в телефоне.")
            OutlinedTextField(name,{name=it},label={Text("Имя")},enabled=!loading)
            OutlinedTextField(num,{num=NumberTools.clean(it)},label={Text("Номер")},enabled=!loading,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone))
        }},confirmButton={TextButton(enabled=!loading && name.isNotBlank() && num.isNotBlank(),onClick={
            lifecycleScope.launch {loading=true;runCatching{withContext(Dispatchers.IO){data.sim.save(book,source,name.trim(),num)}}.onSuccess{simEditing=null}.onFailure{error=it.message ?: "SIM не сохранила контакт"};loading=false;refresh()}
        }){Text("Сохранить")}},dismissButton={TextButton(enabled=!loading,onClick={simEditing=null}){Text("Отмена")}})
    }
    private fun copy(value:String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Номер",value));toast("Номер скопирован")
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable private fun App() {
        val prefs=remember { getSharedPreferences("settings",0) }
        var surname by remember { mutableStateOf(prefs.getBoolean("sortFamily",false)) }
        var query by rememberSaveable { mutableStateOf("") }
        val scope=rememberCoroutineScope()
        val glassBackdrop=rememberLayerBackdrop()
        val showGlassBar=!settings && selected==null
        BackHandler(settings || selected!=null) { settings=false;selected=null }
        Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar={ if(!showGlassBar || tab==2) TopAppBar(
                colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.background),
                title={ Text(if(settings) "Настройки" else if(selected!=null) "Контакт" else listOf("Недавние","Контакты","Клавиши")[tab],fontSize=if(showGlassBar) 30.sp else 24.sp,fontWeight=FontWeight.Bold) },
                navigationIcon={ if(settings||selected!=null) IconButton(onClick={settings=false;selected=null}) { Icon(Icons.Default.ArrowBack,"Назад") } },
                actions={
                    if(tab==1 && selected==null && !settings) IconButton(onClick={editor(null)}) { Icon(Icons.Default.Add,"Создать контакт") }
                    if(selected!=null && !settings) TextButton(onClick={selected?.let(::editor)}){Text("Править")} else IconButton(onClick={settings=!settings}) { Icon(Icons.Outlined.Settings,"Настройки") }
                }
            ) },
            bottomBar={if(showGlassBar) ClassicTabBar()}
        ) { padding->
            Column(Modifier.padding(padding).fillMaxSize().layerBackdrop(glassBackdrop)) {
                if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(!data.allowed(Manifest.permission.READ_CONTACTS) || (!BuildConfig.DEBUG && !data.allowed(Manifest.permission.CALL_PHONE))) TextButton(onClick={setup()}) { Text(if(BuildConfig.DEBUG) "Разрешить чтение контактов" else "Настроить звонки и доступ к данным") }
                if(!settings) callScreenIssue?.let { message->TextButton(onClick={CallScreenAccess.openSettings(this@MainActivity)}) { Icon(Icons.Default.NotificationsActive,null);Spacer(Modifier.width(8.dp));Text(message) } }
                when {
                    settings -> Settings()
                    selected!=null -> ContactCard(selected!!)
                    tab==0 -> HistoryList(history,surname)
                    tab==1 -> {
                        val accent=if(isSystemInDarkTheme()) Color(0xFF55CFA7) else Color(0xFF007E61)
                        var options by remember {mutableStateOf(false)}
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Box {IconButton(onClick={options=true}){Icon(Icons.Default.Tune,"Сортировка и источники",tint=accent)}
                                DropdownMenu(options,{options=false}){
                                    listOf(false to "По имени",true to "По фамилии").forEach{(value,label)->DropdownMenuItem(text={Text((if(value==surname)"✓ " else "")+label)},onClick={surname=value;prefs.edit().putBoolean("sortFamily",value).apply();options=false})}
                                    HorizontalDivider()
                                    listOf("Телефон","SIM","Все вместе").forEach{label->DropdownMenuItem(text={Text((if(source==label)"✓ " else "")+label)},onClick={source=label;prefs.edit().putString("contactSource",label).apply();options=false})}
                                }
                            }
                            Text(if(source=="Все вместе")"Все" else source,Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.Center,fontSize=20.sp,fontWeight=FontWeight.SemiBold)
                            IconButton(onClick={editor(null)}){Icon(Icons.Default.Add,"Создать контакт",Modifier.size(30.dp),tint=accent)}
                        }
                        Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp)){
                            androidx.compose.foundation.text.BasicTextField(query,{query=it},Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface).padding(8.dp),singleLine=true,textStyle=androidx.compose.ui.text.TextStyle(fontSize=17.sp,color=MaterialTheme.colorScheme.onSurface),decorationBox={inner->Box(Modifier.fillMaxWidth(),contentAlignment=if(query.isEmpty()) Alignment.Center else Alignment.CenterStart){if(query.isEmpty()) Row(verticalAlignment=Alignment.CenterVertically){Icon(Icons.Default.Search,null,Modifier.size(18.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant);Text(" Поиск",color=MaterialTheme.colorScheme.onSurfaceVariant)};inner()}})
                        }
                        val directory=remember(people,source){directoryRows()}
                        val visible=remember(directory){directory.map { it.first() }}
                        val searchable=remember(directory){directory.associateBy {it.first().id}}
                        val labels=remember(directory,surname){directory.flatten().associate{it.id to ContactDirectory.label(it,surname)}}
                        fun sortName(p:PersonRecord)=labels.getValue(p.id).first
                        val groups=remember(directory,query,surname){
                            val collator=java.text.Collator.getInstance(Locale("ru"))
                            visible.filter{row->searchable[row.id].orEmpty().any{NumberTools.matches(it.name,it.numbers,query) || NumberTools.matches(labels.getValue(it.id).text,it.numbers,query)}}.sortedWith {a,b->val cmp=collator.compare(sortName(a),sortName(b));if(cmp==0) collator.compare(a.name,b.name) else cmp}.groupBy{sortName(it).trim().firstOrNull()?.takeIf(Char::isLetter)?.uppercaseChar() ?: '#'}
                        }
                        val state=rememberLazyListState()
                        LaunchedEffect(query,surname,source){state.scrollToItem(0)}
                        Row(Modifier.weight(1f)){
                            LazyColumn(state=state,modifier=Modifier.weight(1f)){
                                if(groups.isEmpty()) item{EmptySection("Нет контактов",if(query.isBlank()) "Добавьте контакт кнопкой +" else "Измените запрос")}
                                groups.forEach{(letter,records)->
                                    item(key="letter$letter"){Text(letter.toString(),Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal=16.dp,vertical=2.dp),fontSize=16.sp,fontWeight=FontWeight.Bold)}
                                    items(records,key={it.id}){p->
                                        SwipeCall(shape=RoundedCornerShape(0.dp),onTap={selected=p},onCall={dial(p.primary)}){
                                            Column(Modifier.fillMaxWidth().padding(start=16.dp)){
                                                val label=labels.getValue(p.id)
                                                Text(androidx.compose.ui.text.buildAnnotatedString{append(label.text);addStyle(androidx.compose.ui.text.SpanStyle(fontWeight=FontWeight.Bold),0,label.first.length)},Modifier.padding(vertical=11.dp),fontSize=18.sp)
                                                HorizontalDivider(thickness=.5.dp,color=MaterialTheme.colorScheme.outlineVariant)
                                            }
                                        }
                                    }
                                }
                            }
                            Column(Modifier.width(28.dp).verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally){
                                var start=0
                                groups.forEach{(letter,records)->val target=start;start+=records.size+1
                                    Text(letter.toString(),Modifier.clickable{scope.launch{state.scrollToItem(target)}}.padding(horizontal=6.dp,vertical=1.dp),fontSize=12.sp,lineHeight=15.sp,color=accent,fontWeight=FontWeight.Bold)
                                }
                            }
                        }
                    }
                    else -> Keypad()
                }
            }
        }

        }
        if(editing) Editor()
        simEditing?.let{(book,source)->SimEditor(book,source)}
        cropSource?.let { source -> PhotoCropEditor(source,photoPreviewName,onSave={photoDraft=it;photoOriginal=source;changedPhoto=true;cropSource=null},onDismiss={cropSource=null}) }
        confirmation?.let { (title,action)->Confirm(title,{confirmation=null}) { confirmation=null;action() } }
        error?.let { message->AlertDialog(onDismissRequest={error=null},title={Text("Звонилка")},text={Text(message)},confirmButton={TextButton(onClick={error=null}){Text("Понятно")}}) }
    }

    @Composable private fun ClassicTabBar() {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
            HorizontalDivider(thickness=.5.dp,color=MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().height(54.dp)) {
                listOf(Icons.Default.Schedule,Icons.Default.AccountCircle,Icons.Default.Dialpad).forEachIndexed { i,icon ->
                    val label=listOf("Недавние","Контакты","Клавиши")[i]
                    val tint=if(tab==i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    Column(Modifier.weight(1f).fillMaxHeight().clickable { tab=i;if(i==0) MissedCalls.clear(this@MainActivity) },horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        BadgedBox(badge={if(i==0 && missedCount>0) Badge {Text(if(missedCount>99)"99+" else missedCount.toString())}}) { Icon(icon,null,Modifier.size(25.dp),tint=tint) }
                        Text(label,color=tint,fontSize=10.sp,lineHeight=14.sp,maxLines=1)
                    }
                }
            }
        }
    }

    @Composable private fun SimBadge(p:PersonRecord) {
        if(p.simSources.isEmpty()) return
        val label=p.simSources.map{it.book.label}.distinct().joinToString()
        Surface(shape=RoundedCornerShape(5.dp),color=MaterialTheme.colorScheme.primaryContainer.copy(alpha=.28f)) {
            Row(Modifier.padding(horizontal=4.dp,vertical=1.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Default.SimCard,null,Modifier.size(9.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(2.dp));Text(label,fontSize=8.sp,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1)
            }
        }
    }
    @Composable private fun PersonRow(p:PersonRecord,number:String=p.primary) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Photo(p,Modifier.size(40.dp).clip(CircleShape));Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(p.name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if(p.simSources.isNotEmpty()) { Spacer(Modifier.width(6.dp));SimBadge(p) }
                }
                Spacer(Modifier.height(2.dp));Text(NumberTools.display(number),fontSize=12.sp,letterSpacing=0.sp,fontWeight=FontWeight.Normal,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    @Composable private fun HistoryList(rows:List<HistoryRecord>,surname:Boolean) {
        var expanded by remember { mutableStateOf<Long?>(null) }
        var chosen by remember { mutableStateOf(emptySet<Long>()) }
        var editMode by remember { mutableStateOf(false) }
        var missedOnly by remember { mutableStateOf(false) }
        var contextCall by remember { mutableStateOf<HistoryRecord?>(null) }
        val visible=if(missedOnly) rows.filter{it.type==CallLog.Calls.MISSED_TYPE} else rows
        LaunchedEffect(rows) { chosen=chosen.intersect(rows.map{it.id}.toSet()) }
        val zone=java.time.ZoneId.systemDefault()
        val today=java.time.LocalDate.now(zone)
        val dates=remember(visible,zone) { visible.map { java.time.Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate() } }
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { if(editMode) TextButton(enabled=chosen.isNotEmpty() && !loading,onClick={confirmDelete(chosen.toSet())}){Text("Удалить",fontSize=13.sp)} else IconButton(onClick={settings=true}){Icon(Icons.Outlined.Settings,"Настройки",tint=MaterialTheme.colorScheme.primary)} }
                Row(Modifier.clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(2.dp)) {
                    listOf("Все","Пропущ.").forEachIndexed { index,label ->
                        val active=missedOnly==(index==1)
                        Surface(onClick={missedOnly=index==1},shape=RoundedCornerShape(7.dp),color=if(active) MaterialTheme.colorScheme.surface else Color.Transparent,shadowElevation=if(active) 1.dp else 0.dp) {
                            Box(Modifier.width(68.dp).height(30.dp),contentAlignment=Alignment.Center){Text(label,fontSize=13.sp,fontWeight=FontWeight.Medium)}
                        }
                    }
                }
                Box(Modifier.weight(1f),contentAlignment=Alignment.CenterEnd){TextButton(onClick={editMode=!editMode;chosen=emptySet()}){Text(if(editMode) "Готово" else "Править",fontSize=13.sp)}}
            }
            Text("Недавние",Modifier.padding(start=16.dp,top=6.dp,bottom=8.dp),fontSize=34.sp,lineHeight=40.sp,letterSpacing=(-.8).sp,fontWeight=FontWeight.Bold)
            if(editMode) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={chosen=visible.map{it.id}.toSet()}){Text("Выбрать все")}
                Text("Выбрано: ${chosen.size}",fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(start=16.dp,end=16.dp,top=5.dp,bottom=10.dp),verticalArrangement=Arrangement.spacedBy(0.dp)) {
                if(visible.isEmpty()) item { EmptySection(if(missedOnly) "Нет пропущенных" else "Пока ни одного вызова","Здесь будет ваша история звонков") }
                itemsIndexed(visible,key={_,h->h.id}) { index,h->
                    val day=dates[index]
        
        
                    Column {
                    val p=people.firstOrNull { it.numbers.any { n->NumberTools.key(n)==NumberTools.key(h.number) } }
                    val displayName=p?.let{ContactDirectory.label(it,surname).text}
                    val color=historyColor(h.type)
                    val cancelled=h.type==CallLog.Calls.OUTGOING_TYPE && h.seconds==0L && CancelledCalls.contains(this@MainActivity,h.date,h.number)
                    val kind=if(cancelled) "Отменённый" else when(h.type) { CallLog.Calls.MISSED_TYPE->"Пропущенный";CallLog.Calls.OUTGOING_TYPE->"Исходящий";CallLog.Calls.REJECTED_TYPE->"Отклонённый";else->"Входящий" }
                    fun selectRow() { chosen=if(h.id in chosen) chosen-h.id else chosen+h.id }
                    SwipeCall(shape=RoundedCornerShape(0.dp),containerColor=MaterialTheme.colorScheme.background,enabled=!editMode,onCall={dial(h.number)},onTap={if(editMode) selectRow() else expanded=if(expanded==h.id) null else h.id},onLong={contextCall=h}) {
                        Column(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().then(if(editMode) Modifier.clickable {selectRow()} else Modifier).background(if(h.id in chosen) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(horizontal=4.dp,vertical=7.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                if(editMode) IconButton(onClick={confirmDelete(setOf(h.id))}){Icon(Icons.Default.RemoveCircle,"Удалить вызов",tint=Red)}
                                val neutral=MaterialTheme.colorScheme.onSurfaceVariant
                                val arrowColor=if(cancelled) neutral else when(h.type) {
                                    CallLog.Calls.OUTGOING_TYPE -> Color(0xFF219653)
                                    CallLog.Calls.INCOMING_TYPE -> Color(0xFF2684EA)
                                    CallLog.Calls.MISSED_TYPE -> Color(0xFFEA4545)
                                    else -> neutral
                                }
                                Box(Modifier.size(24.dp)) {
                                    Icon(Icons.Filled.Call,null,Modifier.size(18.dp).align(Alignment.BottomStart),tint=neutral)
                                    Icon(when(h.type) {
                                        CallLog.Calls.OUTGOING_TYPE -> Icons.Default.CallMade
                                        CallLog.Calls.MISSED_TYPE -> Icons.Default.CallMissed
                                        else -> Icons.Default.CallReceived
                                    },null,Modifier.size(12.dp).align(Alignment.TopEnd),tint=arrowColor)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(displayName ?: NumberTools.display(h.number).ifBlank { "Скрытый номер" },color=color,style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    Text(kind,fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1)
                                }
                                Text(if(day==today) SimpleDateFormat("HH:mm",Locale.getDefault()).format(h.date) else if(day==today.minusDays(1)) "Вчера" else day.format(java.time.format.DateTimeFormatter.ofPattern(if(day.isAfter(today.minusDays(7))) "EEEE" else "dd.MM.yy",Locale("ru"))),Modifier.padding(start=6.dp),fontSize=13.sp,fontWeight=FontWeight.Normal,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                if(!editMode) IconButton(onClick={expanded=if(expanded==h.id) null else h.id},modifier=Modifier.size(40.dp)){Icon(Icons.Outlined.Info,"Сведения о вызове",tint=MaterialTheme.colorScheme.primary.copy(alpha=.8f),modifier=Modifier.size(19.dp))}
                            }
                            if(expanded==h.id) {
                                HorizontalDivider(Modifier.padding(vertical=8.dp),color=MaterialTheme.colorScheme.outlineVariant)
                                Text("$kind · ${NumberTools.duration(h.seconds)} · "+SimpleDateFormat("dd.MM.yyyy HH:mm:ss",Locale.getDefault()).format(h.date),style=MaterialTheme.typography.bodySmall)
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    TextButton(onClick={dial(h.number)}) { Text("Позвонить") }
                                    TextButton(onClick={copy(h.number)}){Text("Копировать")}
                                    if(p!=null)TextButton(onClick={selected=p}){Text("Контакт")}
                                }
                                TextButton(enabled=!loading,onClick={confirmDelete(setOf(h.id))}) { Icon(Icons.Default.Delete,null,Modifier.size(18.dp),tint=MaterialTheme.colorScheme.error);Spacer(Modifier.width(6.dp));Text("Удалить вызов",color=MaterialTheme.colorScheme.error) }
                            }
                        }
                        HorizontalDivider(Modifier.padding(start=if(editMode)52.dp else 4.dp),thickness=.5.dp,color=MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                    }
                }
            }
        }
        contextCall?.let { h ->
            AlertDialog(onDismissRequest={contextCall=null},title={Text("Действия с вызовом")},text={Text(NumberTools.display(h.number))},
                confirmButton={TextButton(onClick={contextCall=null;confirmDelete(setOf(h.id))}){Text("Удалить",color=MaterialTheme.colorScheme.error)}},
                dismissButton={TextButton(onClick={contextCall=null}){Text("Отмена")}})
        }
    }
    private fun simLabel(id:String?) = Dialing.accounts(this).firstOrNull { it.id==id }?.let { Dialing.label(this,it) } ?: "SIM не указана"

    @OptIn(ExperimentalFoundationApi::class)
    @Composable private fun Keypad() {
        var picked by remember { mutableStateOf(false) }
        val matches=remember(number,people,picked) { if(number.isBlank()||picked) emptyList() else people.flatMap { p->p.numbers.filter { NumberTools.key(it).contains(NumberTools.key(number)) || NumberTools.t9(p.name).contains(number) }.map { p to it } } }
        val exact=people.firstOrNull { it.numbers.any { n->NumberTools.key(n)==NumberTools.key(number) } }
        val labels=mapOf(
            '2' to "АБВГ\nABC", '3' to "ДЕЁЖЗ\nDEF", '4' to "ИЙКЛ\nGHI",
            '5' to "МНОП\nJKL", '6' to "РСТУ\nMNO", '7' to "ФХЦЧ\nPQRS",
            '8' to "ШЩЪЫ\nTUV", '9' to "ЬЭЮЯ\nWXYZ", '0' to "+"
        )
        Column(Modifier.fillMaxSize().padding(horizontal=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().height(54.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable {
                        if(number.isBlank()) toast("Сначала введите номер") else editor(PersonRecord(-1,"",listOf(number)))
                    },
                    contentAlignment=Alignment.Center
                ) { Icon(Icons.Default.AddCircleOutline,"Добавить контакт",Modifier.size(28.dp),tint=MaterialTheme.colorScheme.primary) }
                Text(
                    NumberTools.display(number).ifBlank { "Введите номер" },
                    Modifier.weight(1f).padding(horizontal=6.dp).combinedClickable(onClick={},onLongClick={
                        val clip=getSystemService(ClipboardManager::class.java).primaryClip
                        if(clip!=null && clip.itemCount>0) { number=NumberTools.clean(clip.getItemAt(0).coerceToText(this@MainActivity).toString());picked=false }
                    }),
                    fontSize=if(number.isBlank())22.sp else 27.sp,
                    fontWeight=FontWeight.Normal,
                    color=if(number.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines=1,
                    textAlign=androidx.compose.ui.text.style.TextAlign.Center
                )
                Box(
                    Modifier.size(44.dp).combinedClickable(onClick={number=number.dropLast(1);picked=false},onLongClick={number="";picked=false}),
                    contentAlignment=Alignment.Center
                ) { Icon(Icons.Default.Backspace,"Удалить; удерживать для очистки",Modifier.size(25.dp),tint=MaterialTheme.colorScheme.primary) }
            }
            if(matches.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=104.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface),contentPadding=PaddingValues(vertical=2.dp)) {
                    items(matches,key={"${it.first.id}:${it.second}"}) { (p,n)->Box(Modifier.clickable { number=NumberTools.clean(n);picked=true }) { PersonRow(p,n) } }
                }
            } else if(exact!=null) {
                Row(Modifier.padding(top=2.dp,bottom=2.dp),verticalAlignment=Alignment.CenterVertically) {
                    Photo(exact,Modifier.size(26.dp).clip(CircleShape));Spacer(Modifier.width(7.dp));Text(exact.name,style=MaterialTheme.typography.titleMedium)
                }
            } else if(number.isNotBlank()) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick={editor(PersonRecord(-1,"",listOf(number)))}) { Text("Создать контакт") }
                    TextButton(onClick={
                        if(people.isEmpty()) toast("Сначала создайте контакт") else android.app.AlertDialog.Builder(this@MainActivity).setTitle("Добавить номер к контакту")
                            .setItems(people.map { it.name }.toTypedArray()) { _,i->editor(people[i].copy(numbers=people[i].numbers+number)) }.show()
                    }) { Text("Добавить к существующему") }
                }
            }
            Spacer(Modifier.height(if(matches.isEmpty() && exact==null && number.isBlank())46.dp else 18.dp))
            listOf("123","456","789","*0#").forEach { line->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    line.forEach { digit->
                        Surface(
                            Modifier.padding(vertical=4.dp).size(74.dp)
                                .clip(CircleShape)
                                .combinedClickable(onClick={
                                    number+=digit;picked=false
                                    if(getSharedPreferences("settings",0).getBoolean("haptic",true)) window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                },onLongClick={if(digit=='0') { number+="+";picked=false }}),
                            shape=CircleShape,
                            color=MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                                Text(digit.toString(),fontSize=36.sp,fontWeight=FontWeight.Normal,color=MaterialTheme.colorScheme.onSurface)
                                Text(labels[digit].orEmpty(),fontSize=10.sp,lineHeight=11.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center,color=MaterialTheme.colorScheme.onSurfaceVariant,fontWeight=FontWeight.Medium)
                            }
                        }
                    }
                }
            }
            val ignored=simRevision
            Spacer(Modifier.height(14.dp))
            Box(Modifier.size(68.dp).clip(CircleShape).background(Green).combinedClickable(onClick={dial(number)},onLongClick={Dialing.choose(this@MainActivity,number.ifBlank { null }){simRevision++}}),contentAlignment=Alignment.Center) {
                Icon(Icons.Default.Call,"Позвонить; удерживать для выбора SIM",Modifier.size(33.dp),tint=Color.White)
            }
            TextButton(onClick={Dialing.choose(this@MainActivity,number.ifBlank{null}){simRevision++}},contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp)) {
                Icon(Icons.Default.SimCard,null,Modifier.size(17.dp));Spacer(Modifier.width(5.dp));Text(Dialing.selectedLabel(this@MainActivity,number),style=MaterialTheme.typography.labelMedium);Icon(Icons.Default.ExpandMore,null,Modifier.size(17.dp))
            }
            Spacer(Modifier.weight(1f))
        }
    }

    private fun directoryRows():List<List<PersonRecord>> {
        val rows=when(source){
            "Телефон" -> people.filter{it.id>=0}
            "SIM" -> SimMerge.merge(emptyList(),people.flatMap{it.simSources}.distinct())
            else -> people
        }
        return ContactDirectory.group(rows)
    }
    @Composable private fun ContactCard(p:PersonRecord) {
        var photoInfo by remember(p.id,p.photo) { mutableStateOf("") }
        var menu by remember { mutableStateOf(false) }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Box(Modifier.padding(horizontal=16.dp,vertical=8.dp).fillMaxWidth().height(300.dp).clip(RoundedCornerShape(28.dp))) { Photo(p,Modifier.fillMaxSize(),true,onInfo={photoInfo=it});Text(p.name,Modifier.align(Alignment.BottomStart).background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xDD071A31)))).fillMaxWidth().padding(20.dp),fontSize=30.sp,color=Color.White) }
            val related=remember(people,source,p.id){directoryRows().firstOrNull{group->group.any{it.id==p.id}}.orEmpty()}
            if(related.size>1){
                Text("Связанные записи",Modifier.padding(horizontal=16.dp),style=MaterialTheme.typography.titleMedium)
                related.forEachIndexed{index,row->TextButton(onClick={selected=row}){Text((if(row.id==p.id)"✓ " else "")+"Запись ${index+1} · "+row.numbers.joinToString { NumberTools.display(it) })}}
            }
            if(photoInfo.isNotEmpty()) Text(photoInfo,Modifier.padding(horizontal=16.dp),style=MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
                FilledTonalIconButton(onClick={dial(p.primary)}){Icon(Icons.Default.Call,"Позвонить")}
                FilledTonalIconButton(onClick={try { startActivity(Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",p.primary,null))) } catch(_:ActivityNotFoundException){toast("Приложение SMS недоступно")}}){Icon(Icons.Default.Sms,"SMS")}
                FilledTonalIconButton(onClick={copy(p.primary)}){Icon(Icons.Default.ContentCopy,"Скопировать")}
                FilledTonalIconButton(onClick={editor(p)}){Icon(Icons.Default.Edit,"Редактировать")}
                Box { FilledTonalIconButton(onClick={menu=true}){Icon(Icons.Default.MoreVert,"Меню")};DropdownMenu(menu,{menu=false}){DropdownMenuItem(text={Text("Удалить контакт")},onClick={menu=false;deletePerson(p)})} }
            }
            if(p.simSources.isNotEmpty()) Text("Источники: "+(if(p.id>=0)"Телефон · " else "")+p.simSources.joinToString{it.book.label},Modifier.padding(horizontal=16.dp),style=MaterialTheme.typography.bodySmall)
            val simState=simRevision
            TextButton(onClick={Dialing.choose(this@MainActivity,p.primary){simRevision++}},modifier=Modifier.padding(horizontal=16.dp)) { Icon(Icons.Default.SimCard,null);Spacer(Modifier.width(8.dp));Text(Dialing.selectedLabel(this@MainActivity,p.primary));Icon(Icons.Default.ExpandMore,null) }
            p.numbers.forEachIndexed { i,n->TextButton(onClick={
                android.app.AlertDialog.Builder(this@MainActivity).setTitle(NumberTools.display(n)).setItems(arrayOf("Позвонить","Сделать основным","Скопировать")) { _,action->when(action){0->dial(n);1->if(p.id>=0)work{data.save(p.id,p.name,listOf(n)+p.numbers.filter{it!=n},null,false)} else toast("На SIM хранится один номер");2->copy(n)} }.show()
            }) { Text(NumberTools.display(n)+(if(i==0) " · основной" else "")) } }
            Text("История",Modifier.padding(16.dp),style=MaterialTheme.typography.titleLarge)
            history.filter { h->p.numbers.any { NumberTools.key(it)==NumberTools.key(h.number) } }.forEach { h->
                val color=historyColor(h.type)
                Text((if(h.type==CallLog.Calls.OUTGOING_TYPE) "↗ " else "↙ ")+SimpleDateFormat("dd.MM.yyyy HH:mm",Locale.getDefault()).format(h.date)+" · "+NumberTools.duration(h.seconds)+" · "+simLabel(h.accountId),Modifier.padding(horizontal=16.dp,vertical=8.dp),color=color)
            }
        }
    }
    @Composable private fun Editor() {
        var name by remember(edit) { mutableStateOf(edit?.name.orEmpty()) }
        var nums by remember(edit) { mutableStateOf(edit?.numbers?.ifEmpty { listOf("") } ?: listOf("")) }
        AlertDialog(onDismissRequest={editing=false},title={Text(if(edit==null||edit!!.id<0) "Новый контакт" else "Редактирование")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Photo(PersonRecord(-1,name,nums,photoDraft),Modifier.size(120.dp).clip(CircleShape))
                TextButton(onClick={photoPreviewName=name;photoPicker.launch("image/*")}) { Text("Выбрать фото") }
                if(photoDraft!=null) TextButton(onClick={
                    photoPreviewName=name
                    lifecycleScope.launch {
                        runCatching { withContext(Dispatchers.IO) { photoOriginal ?: edit?.id?.takeIf{it>=0}?.let{data.editPhoto(it)} ?: photoDraft } }
                            .onSuccess { if(it!=null){cropSource=it} }.onFailure{error="Не удалось открыть фото"}
                    }
                }) { Text("Настроить кадр звонка") }
                if(photoDraft!=null) TextButton(onClick={photoDraft=null;photoOriginal=null;changedPhoto=true}){Text("Удалить фото",color=MaterialTheme.colorScheme.error)}
                OutlinedTextField(name,{name=it},label={Text("Имя")},singleLine=true)
                nums.forEachIndexed { i,n->Row(verticalAlignment=Alignment.CenterVertically) {
                    OutlinedTextField(n,{value->nums=nums.toMutableList().also{it[i]=NumberTools.clean(value)}},Modifier.weight(1f),label={Text(if(i==0) "Основной номер" else "Номер")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone))
                    IconButton(onClick={nums=nums.filterIndexed{j,_->i!=j}.ifEmpty{listOf("")}}) { Icon(Icons.Default.Remove,"Удалить номер") }
                } }
                TextButton(onClick={nums=nums+""}) { Text("Добавить номер") }
                Text("Хранение: телефон",style=MaterialTheme.typography.bodySmall)
            }
        },confirmButton={TextButton(enabled=!loading && name.isNotBlank() && nums.any{it.isNotBlank()},onClick={
            val id=edit?.id?.takeIf{it>=0};val photo=photoDraft;val change=changedPhoto
            lifecycleScope.launch { loading=true;runCatching{withContext(Dispatchers.IO){data.save(id,name,nums,photo,change,photoOriginal)}}.onSuccess{editing=false}.onFailure{error=it.message};loading=false;refresh() }
        }){Text("Сохранить")}},dismissButton={TextButton(onClick={editing=false}){Text("Отмена")}})
    }

    @Composable private fun SettingsRow(title:String,value:String?=null,ok:Boolean?=null,enabled:Boolean=true,onClick:(()->Unit)?=null) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).then(if(onClick!=null) Modifier.clickable(enabled=enabled,onClick=onClick) else Modifier).padding(horizontal=2.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title,style=MaterialTheme.typography.bodyLarge,color=if(enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                value?.let { Text(it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2) }
            }
            ok?.let { Icon(if(it) Icons.Default.CheckCircle else Icons.Default.Error,null,Modifier.size(20.dp),tint=if(it) Green else MaterialTheme.colorScheme.error) }
            if(onClick!=null) { Spacer(Modifier.width(6.dp));Icon(Icons.Default.ChevronRight,null,Modifier.size(20.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    @Composable private fun Settings() {
        var callerId by remember { mutableStateOf(CallerId.enabled(this)) }
        var haptic by remember { mutableStateOf(getSharedPreferences("settings",0).getBoolean("haptic",true)) }
        var advanced by rememberSaveable { mutableStateOf(false) }
        val roleOk=getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)
        val contactsOk=data.allowed(Manifest.permission.READ_CONTACTS)
        val historyOk=data.allowed(Manifest.permission.READ_CALL_LOG)
        val callScreenOk=callScreenIssue==null
        val needsSetup=!roleOk || !contactsOk || !historyOk || !data.allowed(Manifest.permission.CALL_PHONE) || !callScreenOk
        Column(Modifier.padding(horizontal=16.dp).verticalScroll(rememberScrollState()).padding(bottom=20.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            SectionLabel("ОФОРМЛЕНИЕ")
            SettingsGroup {
                Text("Тема",style=MaterialTheme.typography.titleMedium)
                listOf("system" to "Как в системе","light" to "Светлая","dark" to "Тёмная").forEach { (mode,label) ->
                    Row(Modifier.fillMaxWidth().heightIn(min=44.dp).clickable { if(ThemeSettings.mode(this@MainActivity)!=mode) { ThemeSettings.set(this@MainActivity,mode);recreate() } },verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(selected=ThemeSettings.mode(this@MainActivity)==mode,onClick={if(ThemeSettings.mode(this@MainActivity)!=mode) { ThemeSettings.set(this@MainActivity,mode);recreate()}})
                        Text(label,style=MaterialTheme.typography.bodyLarge)
                    }
                }
                Row(Modifier.heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically) { Text("Вибрация клавиш",Modifier.weight(1f));Switch(haptic,{haptic=it;getSharedPreferences("settings",0).edit().putBoolean("haptic",it).apply()}) }
            }
            SectionLabel("ЗВОНКИ И ДОСТУП")
            SettingsGroup {
                if(needsSetup) Button(onClick={setup()},modifier=Modifier.fillMaxWidth()) { Text("Настроить звонки и разрешения") }
                SettingsRow("Телефон по умолчанию",if(roleOk)"Звонилка" else "Нужно назначить",roleOk,onClick=if(roleOk)null else ::setup)
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                SettingsRow("Контакты",if(contactsOk)"Доступ разрешён" else "Нет доступа",contactsOk,onClick=if(contactsOk)null else ::setup)
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                SettingsRow("История вызовов",if(historyOk)"Доступ разрешён" else "Нет доступа",historyOk,onClick=if(historyOk)null else ::setup)
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                SettingsRow("Входящие на экране блокировки",callScreenIssue ?: "Разрешены",callScreenOk,onClick={CallScreenAccess.openSettings(this@MainActivity)})
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                val ignored=simRevision
                SettingsRow("SIM по умолчанию",Dialing.selectedLabel(this@MainActivity,""),onClick={Dialing.choose(this@MainActivity,null){simRevision++}})
            }
            SectionLabel("КОНТАКТЫ И КОПИИ")
            SettingsGroup {
                SettingsRow("Экспорт контактов","Сохранить копию в VCF",enabled=people.isNotEmpty(),onClick={export.launch("Zvonilka-contacts.vcf")})
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                SettingsRow("Фото из Telegram","Сопоставить с контактами",onClick={
                    if (contactsOk && data.allowed(Manifest.permission.WRITE_CONTACTS))
                        startActivity(Intent(this@MainActivity,TelegramPhotosActivity::class.java))
                    else permissions.launch(arrayOf(Manifest.permission.READ_CONTACTS,Manifest.permission.WRITE_CONTACTS))
                })
                SettingsRow("Импорт контактов","Добавить контакты из VCF",enabled=data.allowed(Manifest.permission.WRITE_CONTACTS),onClick={importFile.launch(arrayOf("text/*","application/octet-stream"))})
            }
            SectionLabel("ВОЗМОЖНОСТИ")
            SettingsGroup {
                Row(Modifier.heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("PhoneBlock",style=MaterialTheme.typography.bodyLarge);Text("Бесплатная проверка неизвестных номеров на спам",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
                    Switch(callerId,{ enabled -> callerId=enabled;CallerId.setEnabled(this@MainActivity,enabled) })
                }
                Text("Неизвестный номер проверяется через PhoneBlock. Контакты и журнал не передаются; звонки не блокируются.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick={startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://phoneblock.net/phoneblock/")))},contentPadding=PaddingValues(horizontal=10.dp,vertical=2.dp)) { Text("О сервисе PhoneBlock",fontSize=12.sp) }
            }
            SectionLabel("ДОПОЛНИТЕЛЬНО")
            SettingsGroup {
                SettingsRow("Дополнительно",if(advanced)"Скрыть технические параметры" else "Диагностика и состояние SIM",onClick={advanced=!advanced})
                if(advanced) {
                    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                    SettingsRow("Диагностика звонков","Технический отчёт для поиска проблем",onClick={
                        val report=CallDiagnostics.report(this@MainActivity)
                        android.app.AlertDialog.Builder(this@MainActivity).setTitle("Диагностика звонков").setMessage(report).setPositiveButton("Копировать") { _,_->
                            getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Звонилка: диагностика",report));toast("Диагностика скопирована")
                        }.setNegativeButton("Закрыть",null).show()
                    })
                    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                    SettingsRow("SIM-книга",simStatus.ifBlank{"Ещё не проверена"})
                }
            }
        }
    }
}
