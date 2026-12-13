package ru.zvonilka.prototype

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi as T
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class TgError(val hint: String): Exception()
internal data class TgPerson(val id: Long, val name: String, val phone: String, val photoId: Long, val small: Int, val big: Int)
internal enum class Stage { KEYS, START, PHONE, CODE, PASSWORD, EMAIL, EMAIL_CODE, READY, CLOSED, OTHER }

internal object Vault {
    private const val alias = "tg.contacts.v1"
    private val key: SecretKey by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias,null) as? SecretKey) ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }
    fun file(c: Context,name: String) = File(c.noBackupFilesDir,"tg-$name")
    @Synchronized fun write(c: Context,name: String,plain: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        cipher.updateAAD(name.toByteArray())
        val data = cipher.iv + cipher.doFinal(plain)
        val f = AtomicFile(file(c,name))
        val out = f.startWrite()
        try { out.write(data); f.finishWrite(out) }
        catch(e: Exception) { f.failWrite(out); throw e }
    }
    @Synchronized fun read(c: Context,name: String): ByteArray {
        val bytes = AtomicFile(file(c,name)).readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
        cipher.updateAAD(name.toByteArray())
        return cipher.doFinal(bytes,12,bytes.size-12)
    }
}

internal object Telegram {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    @Volatile private var client: Client? = null
    val stage = MutableStateFlow(Stage.KEYS)
    val error = MutableStateFlow("")
    private var parametersSent = false
    private lateinit var context: Context
    fun configured(c: Context) = Vault.file(c,"credentials").exists()

    fun configure(c: Context,id: String,hash: String) {
        if ((id.toIntOrNull() ?: 0)<=0 || !Regex("[0-9a-fA-F]{32}").matches(hash))
            throw TgError("Проверьте числовой api_id и api_hash из 32 символов.")
        Vault.write(c,"credentials","$id:$hash".toByteArray())
        start(c)
    }

    @Synchronized fun start(c: Context) {
        if (!configured(c)) return
        context = c.applicationContext
        if (client != null) {
            if (stage.value == Stage.KEYS) { parametersSent = false; parameters() }
            return
        }
        stage.value = Stage.START
        try {
            System.loadLibrary("tdjni")
            Client.execute(T.SetLogVerbosityLevel(0))
            client = Client.create({ obj ->
                if (obj is T.UpdateAuthorizationState) handle(obj.authorizationState)
            },null,null)
        } catch (_: LinkageError) {
            stage.value = Stage.OTHER
            error.value = "Библиотека Telegram недоступна на этом устройстве."
        } catch (_: Exception) {
            stage.value = Stage.OTHER
            error.value = "Не удалось запустить Telegram."
        }
    }

    @Synchronized private fun parameters() {
        if (parametersSent || client == null) return
        parametersSent = true
        stage.value = Stage.START
        scope.launch {
            try {
                val pair = String(Vault.read(context,"credentials")).split(':')
                if (!Vault.file(context,"dbkey").exists()) Vault.write(context,"dbkey",ByteArray(32).also { SecureRandom().nextBytes(it) })
                val root = File(context.noBackupFilesDir,"telegram").apply { mkdirs() }
                ask(T.SetTdlibParameters(false,root.absolutePath,File(root,"files").absolutePath,
                    Vault.read(context,"dbkey"),true,false,false,false,pair.first().toInt(),pair.last(),
                    "ru",android.os.Build.MODEL,android.os.Build.VERSION.RELEASE,BuildConfig.VERSION_NAME))
            } catch (e: Exception) {
                error.value = (e as? TgError)?.hint ?: "Ошибка открытия сеанса Telegram."
                stage.value = Stage.KEYS
            }
        }
    }

    @Synchronized private fun handle(state: T.AuthorizationState) {
        if (state is T.AuthorizationStateWaitTdlibParameters) { parameters(); return }
        error.value = ""
        stage.value = when (state) {
            is T.AuthorizationStateWaitPhoneNumber -> Stage.PHONE
            is T.AuthorizationStateWaitCode -> Stage.CODE
            is T.AuthorizationStateWaitPassword -> Stage.PASSWORD
            is T.AuthorizationStateWaitEmailAddress -> Stage.EMAIL
            is T.AuthorizationStateWaitEmailCode -> Stage.EMAIL_CODE
            is T.AuthorizationStateReady -> Stage.READY
            is T.AuthorizationStateClosed -> { client = null; parametersSent = false; Stage.CLOSED }
            is T.AuthorizationStateClosing, is T.AuthorizationStateLoggingOut -> Stage.START
            else -> { error.value = "Telegram запросил дополнительную проверку. Этот способ входа пока не поддерживается."; Stage.OTHER }
        }
    }

    private suspend fun <R:T.Object> ask(request: T.Function<R>): R = withTimeout(45000) {
        suspendCancellableCoroutine { continuation ->
            val api = client ?: throw TgError("Сеанс закрыт.")
            api.send(request) { obj ->
                if (obj is T.Error) {
                    val message = when {
                        obj.code == 429 -> "Telegram ограничил частоту запросов. Повторите позже."
                        obj.message.contains("API_ID") -> "Проверьте api_id и api_hash."
                        obj.message.contains("PHONE_NUMBER") -> "Проверьте номер вместе с кодом страны."
                        obj.message.contains("CODE") -> "Код неверный или устарел."
                        obj.message.contains("PASSWORD") -> "Проверьте облачный пароль."
                        else -> "Ошибка Telegram (${obj.code})."
                    }
                    continuation.resumeWithException(TgError(message))
                } else {
                    @Suppress("UNCHECKED_CAST")
                    continuation.resume(obj as R)
                }
            }
        }
    }

    suspend fun submit(input: String) {
        when(stage.value) {
            Stage.PHONE -> ask(T.SetAuthenticationPhoneNumber(input.trim(),null))
            Stage.CODE -> ask(T.CheckAuthenticationCode(input.trim()))
            Stage.PASSWORD -> ask(T.CheckAuthenticationPassword(input))
            Stage.EMAIL -> ask(T.SetAuthenticationEmailAddress(input.trim()))
            Stage.EMAIL_CODE -> ask(T.CheckAuthenticationEmailCode(T.EmailAddressAuthenticationCode(input.trim())))
            else -> return
        }
    }
    suspend fun disconnect(c: Context) {
        if (stage.value == Stage.READY) ask(T.LogOut()) else if (client!=null) ask(T.Close())
        Vault.file(c,"credentials").delete()
        if (client==null) stage.value=Stage.KEYS
    }

    suspend fun contacts(): List<TgPerson> {
        val ids = ask(T.GetContacts()).userIds
        return ids.asList().mapNotNull { id ->
            val u = ask(T.GetUser(id))
            if (u.type !is T.UserTypeRegular) return@mapNotNull null
            val p = u.profilePhoto
            TgPerson(id,(u.firstName+" "+u.lastName).trim().ifBlank { "Без имени" },
                u.phoneNumber,p?.id ?: 0L,p?.small?.id ?: 0,p?.big?.id ?: 0)
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun image(id: Int): ByteArray {
        if (id==0) throw TgError("Нет доступной фотографии.")
        val f = ask(T.DownloadFile(id,12,0,0,true))
        val file = File(f.local.path)
        if (!f.local.isDownloadingCompleted || !file.isFile || file.length() !in 1..8388608L)
            throw TgError("Не удалось загрузить фото.")
        return file.readBytes()
    }
}
