package ru.zvonilka.prototype

import android.content.*
import android.provider.CallLog
import android.provider.ContactsContract as CC
import android.net.Uri
import android.graphics.ImageDecoder
import java.io.ByteArrayOutputStream
import java.text.Collator
import java.util.Locale

// A record belongs to one local RawContact, never to an aggregated cloud contact.
data class PersonRecord(val id: Long, val name: String, val numbers: List<String>, val photo: ByteArray? = null, val simSources:List<SimSource> = emptyList(), val writableLocal:Boolean = true, val given:String="", val family:String="", val contactId:Long=0, val readOnly:Boolean=false, val writeFlagKnown:Boolean=true) {
    val primary get() = numbers.firstOrNull().orEmpty()
}
data class HistoryRecord(val id: Long, val number: String, val type: Int, val date: Long, val seconds: Long, val accountId: String?)

class PhoneData(private val context: Context) {
    val sim=SimContacts(context)
    private val cr get() = context.contentResolver
    private val local = "(${CC.RawContacts.ACCOUNT_TYPE} IS NULL OR ${CC.RawContacts.ACCOUNT_TYPE} = 'vnd.sec.contact.phone') AND ${CC.RawContacts.DELETED} = 0"
    fun allowed(permission: String) = context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun localContacts(): List<PersonRecord> = queryPeople(null)
    private fun queryPeople(one: Long?): List<PersonRecord> {
        if (!allowed(android.Manifest.permission.READ_CONTACTS)) return emptyList()
        val ids = mutableListOf<Long>()
        val writable = mutableSetOf<Long>()
        val aggregate=mutableMapOf<Long,Long>(); val readOnly=mutableSetOf<Long>()
        val simAccounts = if(android.os.Build.VERSION.SDK_INT >= 31)
            runCatching { CC.SimContacts.getSimAccounts(cr).map { it.accountName to it.accountType }.toSet() }.getOrDefault(emptySet())
        else emptySet()
        // Let each provider return its supported columns. Some OEMs reject an
        // explicit request for RAW_CONTACT_IS_READ_ONLY before returning a cursor.
        var writeFlagKnown=false
        cr.query(CC.RawContacts.CONTENT_URI, null, "${CC.RawContacts.DELETED} = 0" + if(one==null) "" else " AND ${CC.RawContacts._ID}=?", one?.let { arrayOf(it.toString()) }, null)?.use { c ->
            val idCol=c.getColumnIndexOrThrow(CC.RawContacts._ID)
            val nameCol=c.getColumnIndexOrThrow(CC.RawContacts.ACCOUNT_NAME)
            val typeCol=c.getColumnIndexOrThrow(CC.RawContacts.ACCOUNT_TYPE)
            val aggregateCol=c.getColumnIndexOrThrow(CC.RawContacts.CONTACT_ID)
            val flagCol=c.getColumnIndex(CC.RawContacts.RAW_CONTACT_IS_READ_ONLY)
            writeFlagKnown=flagCol>=0
            while(c.moveToNext()) {
                val id=c.getLong(idCol); val name=c.getString(nameCol); val type=c.getString(typeCol)
                if((name to type) in simAccounts || type in setOf("vnd.sec.contact.sim","vnd.sec.contact.sim2","com.android.sim")) continue
                aggregate[id]=c.getLong(aggregateCol); if(flagCol>=0 && c.getInt(flagCol)!=0) readOnly.add(id)
                ids.add(id)
                if(type==null || type=="vnd.sec.contact.phone") writable.add(id)
            }
        }
        val result = mutableListOf<PersonRecord>()
        ids.chunked(300).forEach { chunk ->
            data class Acc(var name: String = "", var given:String="",var family:String="", val nums: MutableList<Pair<Boolean,String>> = mutableListOf(), var photo: ByteArray? = null)
            val map = chunk.associateWith { Acc() }
            cr.query(CC.Data.CONTENT_URI, arrayOf(CC.Data.RAW_CONTACT_ID,CC.Data.MIMETYPE,CC.Data.DATA1,CC.Data.IS_SUPER_PRIMARY,CC.Data.DATA15,CC.Data.DATA2,CC.Data.DATA3),
                "${CC.Data.RAW_CONTACT_ID} IN (${chunk.joinToString(",") { "?" }}) AND ${CC.Data.MIMETYPE} IN (?,?,?)",
                (chunk.map { it.toString() } + listOf(CC.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,CC.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,CC.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)).toTypedArray(), null)?.use { c ->
                while(c.moveToNext()) {
                    val item=map[c.getLong(0)] ?: continue
                    when(c.getString(1)) {
                        CC.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE -> {item.name=c.getString(2).orEmpty();item.given=c.getString(5).orEmpty();item.family=c.getString(6).orEmpty()}
                        CC.CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> item.nums.add((c.getInt(3)==1) to c.getString(2).orEmpty())
                        CC.CommonDataKinds.Photo.CONTENT_ITEM_TYPE -> item.photo=if(c.isNull(4)) null else c.getBlob(4)
                    }
                }
            }
            map.forEach { (id,a) -> if(id in writable || a.nums.isNotEmpty()) result.add(PersonRecord(id,a.name.ifBlank { "Без имени" },a.nums.sortedByDescending { it.first }.map { it.second }.distinctBy(NumberTools::key),a.photo,writableLocal=id in writable,given=a.given,family=a.family,contactId=aggregate[id] ?: 0,readOnly=id in readOnly,writeFlagKnown=writeFlagKnown)) }
        }
        val collator=Collator.getInstance(Locale("ru"))
        return result.sortedWith { a,b -> collator.compare(a.name,b.name) }
    }
    fun mergeSim(localContacts:List<PersonRecord>):List<PersonRecord> {
        val collator=Collator.getInstance(Locale("ru"))
        return SimMerge.merge(localContacts,sim.read()).sortedWith { a,b -> collator.compare(a.name,b.name) }
    }
    fun contacts():List<PersonRecord> = mergeSim(localContacts())
    private fun requireLocal(id: Long) {
        cr.query(CC.RawContacts.CONTENT_URI,arrayOf(CC.RawContacts._ID),"${CC.RawContacts._ID}=? AND $local",arrayOf(id.toString()),null)?.use { require(it.moveToFirst()) { "Контакт недоступен или принадлежит другому аккаунту" } }
            ?: error("Не удалось проверить контакт")
    }
    fun tgThumbnail(id: Long) = thumbnail(id)

    fun setTelegramPhoto(target: PersonRecord, image: ByteArray?, original: ByteArray?) {
        val raw = ContentUris.withAppendedId(CC.RawContacts.CONTENT_URI, target.id)
        val version = cr.query(raw, arrayOf(CC.RawContacts.VERSION),null,null,null)?.use {
            if (it.moveToFirst()) it.getLong(0) else null
        } ?: error("Контакт недоступен")
        val current = queryPeople(target.id).singleOrNull { it.id == target.id }
        if (current == null || current.contactId != target.contactId || current.name != target.name ||
            current.numbers != target.numbers || !current.photo.contentEquals(target.photo) ||
            current.readOnly || !(current.writableLocal || current.writeFlagKnown))
            throw TgError("Контакт изменился или доступен только для чтения. Откройте список заново.")
        val mime = CC.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
        val where = "${CC.Data.RAW_CONTACT_ID}=? AND ${CC.Data.MIMETYPE}=?"
        val args = arrayOf(target.id.toString(),mime)
        val count = cr.query(CC.Data.CONTENT_URI,arrayOf(CC.Data._ID),where,args,null)?.use { it.count }
            ?: error("Нет доступа")
        require(count <= 1)
        val guard = ContentProviderOperation.newAssertQuery(raw)
            .withValue(CC.RawContacts.VERSION,version).withExpectedCount(1).build()
        if (image==null) {
            if (count==1) cr.applyBatch(CC.AUTHORITY,arrayListOf(guard,ContentProviderOperation.newDelete(CC.Data.CONTENT_URI).withSelection(where,args).withExpectedCount(1).build()))
            CallPhotoStore.remove(context,target.id)
            return
        }
        val change = if (count == 0) ContentProviderOperation.newInsert(CC.Data.CONTENT_URI)
            .withValue(CC.Data.RAW_CONTACT_ID,target.id).withValue(CC.Data.MIMETYPE,mime)
        else ContentProviderOperation.newUpdate(CC.Data.CONTENT_URI).withSelection(where,args).withExpectedCount(1)
        cr.applyBatch(CC.AUTHORITY,arrayListOf(guard,change.withValue(CC.CommonDataKinds.Photo.PHOTO,image).build()))
        runCatching { CallPhotoStore.write(context,target.id,image,original ?: image,thumbnail(target.id)) }
    }

    fun save(id: Long?, name: String, numbers: List<String>, photo: ByteArray?, replacePhoto: Boolean, sourcePhoto: ByteArray? = null): Long {
        require(name.isNotBlank()) { "Введите имя" }
        val nums=numbers.map(NumberTools::clean).filter { it.isNotBlank() }.distinctBy(NumberTools::key)
        require(nums.isNotEmpty()) { "Добавьте номер" }
        if(id!=null) requireLocal(id)
        val ops= arrayListOf<ContentProviderOperation>()
        if(id==null) ops.add(ContentProviderOperation.newInsert(CC.RawContacts.CONTENT_URI)
            .withValue(CC.RawContacts.ACCOUNT_TYPE,null).withValue(CC.RawContacts.ACCOUNT_NAME,null).build())
        else {
            ops.add(ContentProviderOperation.newDelete(CC.Data.CONTENT_URI).withSelection("${CC.Data.RAW_CONTACT_ID}=? AND ${CC.Data.MIMETYPE} IN (?,?)",arrayOf(id.toString(),CC.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,CC.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)).build())
            if(replacePhoto) ops.add(ContentProviderOperation.newDelete(CC.Data.CONTENT_URI).withSelection("${CC.Data.RAW_CONTACT_ID}=? AND ${CC.Data.MIMETYPE}=?",arrayOf(id.toString(),CC.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)).build())
        }
        fun row(mime:String):ContentProviderOperation.Builder {
            val b=ContentProviderOperation.newInsert(CC.Data.CONTENT_URI).withValue(CC.Data.MIMETYPE,mime)
            return if(id==null) b.withValueBackReference(CC.Data.RAW_CONTACT_ID,0) else b.withValue(CC.Data.RAW_CONTACT_ID,id)
        }
        ops.add(row(CC.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE).withValue(CC.CommonDataKinds.StructuredName.DISPLAY_NAME,name.trim()).build())
        nums.forEachIndexed { index,num -> ops.add(row(CC.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
            .withValue(CC.CommonDataKinds.Phone.NUMBER,num).withValue(CC.CommonDataKinds.Phone.TYPE,CC.CommonDataKinds.Phone.TYPE_MOBILE)
            .withValue(CC.Data.IS_PRIMARY,if(index==0) 1 else 0).withValue(CC.Data.IS_SUPER_PRIMARY,if(index==0) 1 else 0).build()) }
        if(photo!=null && (id==null || replacePhoto)) ops.add(row(CC.CommonDataKinds.Photo.CONTENT_ITEM_TYPE).withValue(CC.CommonDataKinds.Photo.PHOTO,photo).build())
        val results=cr.applyBatch(CC.AUTHORITY,ops)
        val savedId=id ?: ContentUris.parseId(requireNotNull(results[0].uri))
        if(photo!=null && (id==null || replacePhoto)) CallPhotoStore.write(context,savedId,photo,sourcePhoto ?: photo,thumbnail(savedId))
        if(replacePhoto && photo==null) CallPhotoStore.remove(context,savedId)
        return savedId
    }
    fun deleteAccountRecord(p:PersonRecord) {
        require(p.writeFlagKnown && !p.writableLocal && !p.readOnly && p.id>=0)
        check(cr.delete(CC.RawContacts.CONTENT_URI,"${CC.RawContacts._ID}=? AND ${CC.RawContacts.CONTACT_ID}=? AND ${CC.RawContacts.RAW_CONTACT_IS_READ_ONLY}=0",arrayOf(p.id.toString(),p.contactId.toString()))==1){"Аккаунт не разрешил удалить контакт"}
        CallPhotoStore.remove(context,p.id)
    }
    fun deleteContact(id:Long) {
        requireLocal(id)
        check(cr.delete(CC.RawContacts.CONTENT_URI,"${CC.RawContacts._ID}=? AND $local",arrayOf(id.toString()))==1) { "Контакт не удалён" }
        CallPhotoStore.remove(context,id)
    }
    fun history():List<HistoryRecord> {
        if(!allowed(android.Manifest.permission.READ_CALL_LOG)) return emptyList()
        val out=mutableListOf<HistoryRecord>()
        cr.query(CallLog.Calls.CONTENT_URI,arrayOf(CallLog.Calls._ID,CallLog.Calls.NUMBER,CallLog.Calls.TYPE,CallLog.Calls.DATE,CallLog.Calls.DURATION,CallLog.Calls.PHONE_ACCOUNT_ID),null,null,"${CallLog.Calls.DATE} DESC")?.use { c ->
            while(c.moveToNext()) out.add(HistoryRecord(c.getLong(0),c.getString(1).orEmpty(),c.getInt(2),c.getLong(3),c.getLong(4),c.getString(5)))
        }
        return out
    }
    fun deleteHistory(ids:Set<Long>) {
        require(allowed(android.Manifest.permission.WRITE_CALL_LOG)) { "Нет разрешения на изменение журнала" }
        if(ids.isEmpty()) return
        // Bound both binder payload and selection parameters. Never use an unfiltered delete.
        ids.toList().chunked(200).forEach { chunk ->
            val selection="${CallLog.Calls._ID} IN (${chunk.joinToString(",") { "?" }})"
            val args=chunk.map { it.toString() }.toTypedArray()
            cr.delete(CallLog.Calls.CONTENT_URI,selection,args)
            cr.query(CallLog.Calls.CONTENT_URI,arrayOf(CallLog.Calls._ID),selection,args,null)?.use {
                check(!it.moveToFirst()) { "Телефон не удалил выбранные записи" }
            } ?: error("Не удалось проверить удаление")
        }
    }
    // Read access follows READ_CONTACTS. Mutations retain their separate local-account guard.
    // Called on Dispatchers.IO only, and only for a large photo surface.
    fun displayPhoto(id:Long):android.graphics.Bitmap? = resolvePhoto(id).first
    fun resolvePhoto(id:Long):Pair<android.graphics.Bitmap?,String> {
        if(id<0 || !allowed(android.Manifest.permission.READ_CONTACTS)) return null to "Большое фото недоступно"
        val thumb=runCatching { thumbnail(id) }.getOrNull()
        val saved=runCatching { CallPhotoStore.read(context,id,thumb) }.getOrNull()
        val raw=ContentUris.withAppendedId(CC.RawContacts.CONTENT_URI,id)
        val aggregate=runCatching {
            val key=cr.query(raw,arrayOf(CC.RawContacts.CONTACT_ID),null,null,null)?.use { if(it.moveToFirst()) it.getLong(0) else null }
            key?.let { cr.query(ContentUris.withAppendedId(CC.Contacts.CONTENT_URI,it),arrayOf(CC.Contacts.PHOTO_URI),null,null,null)?.use { c->if(c.moveToFirst()) c.getString(0)?.let(Uri::parse) else null } }
        }.getOrNull()
        data class Source(val name:String,val open:()->java.io.InputStream?,val w:Int,val h:Int)
        val sources=mutableListOf<Source>()
        fun add(name:String, open:()->java.io.InputStream?) {
            val bounds=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
            runCatching { open()?.use { android.graphics.BitmapFactory.decodeStream(it,null,bounds) } }
            if(bounds.outWidth>0 && bounds.outHeight>0) sources+=Source(name,open,bounds.outWidth,bounds.outHeight)
        }
        if(saved!=null) add("Фото звонилки"){saved.inputStream()}
        add("Запись контакта"){cr.openInputStream(Uri.withAppendedPath(raw,CC.RawContacts.DisplayPhoto.CONTENT_DIRECTORY))}
        if(aggregate!=null) add("Карточка Android"){cr.openInputStream(aggregate)}
        if(thumb!=null) add("Миниатюра"){thumb.inputStream()}
        for(src in sources.sortedByDescending { it.w.toLong()*it.h }) {
            val opts=android.graphics.BitmapFactory.Options()
            var sample=1
            while(maxOf(src.w,src.h)/sample>3072) sample*=2
            opts.inSampleSize=sample
            val bitmap=runCatching { src.open()?.use { android.graphics.BitmapFactory.decodeStream(it,null,opts) } }.getOrNull()
            if(bitmap!=null) return bitmap to "${src.name}: ${src.w} × ${src.h} пикс."
        }
        return null to "Большое фото не найдено"
    }
    private fun thumbnail(id:Long):ByteArray? = cr.query(CC.Data.CONTENT_URI,arrayOf(CC.CommonDataKinds.Photo.PHOTO),"${CC.Data.RAW_CONTACT_ID}=? AND ${CC.Data.MIMETYPE}=?",arrayOf(id.toString(),CC.CommonDataKinds.Photo.CONTENT_ITEM_TYPE),null)?.use { if(it.moveToFirst() && !it.isNull(0)) it.getBlob(0) else null }
    fun editPhoto(id:Long):ByteArray? {
        requireLocal(id)
        CallPhotoStore.read(context,id,thumbnail(id),true)?.let{return it}
        val bitmap=displayPhoto(id) ?: return null
        return ByteArrayOutputStream().use { out->try{bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,95,out);out.toByteArray()}finally{bitmap.recycle()} }
    }
    fun exportContacts(people:List<PersonRecord>):List<PersonRecord> {
        var total=0
        return people.filter{it.id>=0 && it.writableLocal}.map { p->
            val full=displayPhoto(p.id)
            val bytes=if(full!=null) try { compactPhoto(full) } finally {full.recycle()} else p.photo
            total+=bytes?.size ?: 0
            require(total<=Vcf.MAX_PHOTOS){"Фотографии превышают лимит одного VCF (12 МБ)"}
            p.copy(photo=bytes,simSources=emptyList())
        }
    }
    private fun compactPhoto(bitmap:android.graphics.Bitmap):ByteArray {
        val scale=minOf(1f,720f/maxOf(bitmap.width,bitmap.height))
        val resized=android.graphics.Bitmap.createScaledBitmap(bitmap,(bitmap.width*scale).toInt().coerceAtLeast(1),(bitmap.height*scale).toInt().coerceAtLeast(1),true)
        return try {
            var quality=85;var bytes:ByteArray
            do {bytes=ByteArrayOutputStream().use{out->resized.compress(android.graphics.Bitmap.CompressFormat.JPEG,quality,out);out.toByteArray()};quality-=10}while(bytes.size>500000 && quality>=15)
            require(bytes.size<=500000){"Не удалось уменьшить фото"};bytes
        } finally {if(resized!==bitmap)resized.recycle()}
    }
    fun importPhoto(bytes:ByteArray):ByteArray {
        val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
        android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        require(bounds.outWidth>0 && bounds.outHeight>0 && bounds.outWidth.toLong()*bounds.outHeight<=50_000_000){"Повреждённое или слишком большое фото VCF"}
        val options=android.graphics.BitmapFactory.Options();while(maxOf(bounds.outWidth,bounds.outHeight)/options.inSampleSize.coerceAtLeast(1)>1440) options.inSampleSize=options.inSampleSize.coerceAtLeast(1)*2
        val bitmap=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,options) ?: error("Не удалось прочитать фото VCF")
        return try{compactPhoto(bitmap)}finally{bitmap.recycle()}
    }
    fun photo(uri:Uri):ByteArray {
        val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr,uri)) { decoder, info, _ ->
            val scale=minOf(1f,2048f/maxOf(info.size.width,info.size.height))
            decoder.setTargetSize((info.size.width*scale).toInt().coerceAtLeast(1),(info.size.height*scale).toInt().coerceAtLeast(1))
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return ByteArrayOutputStream().use { out -> bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,88,out); bitmap.recycle();out.toByteArray() }
    }
}
