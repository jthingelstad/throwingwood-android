package com.throwingwood.pitch

import com.throwingwood.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.*
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * The site's badge pictures, kept beside the ones the app carries (docs/PORTING.md "Served
 * emotes and badges"). A view draws [kept], else the carried picture, at once; [ask] then
 * checks with the site, at most once a day for each picture, and [changes] tells every view
 * of it to draw again. Nothing here throws or says anything: a failure leaves what is drawn.
 *
 * The copies belong to one [version] of the app: another version's are deleted, so that an
 * old copy never hides newer carried art.
 */
class BadgeArt(private val site:Transport,root:File,version:String,
               private val now:()->Long=System::currentTimeMillis,private val most:Long=MOST,
               /** Whether this platform's own decoder takes a picture, asked before it replaces a good one. */
               private val draws:(ByteArray)->Boolean={true}) {
    private class Picture { val changes=MutableStateFlow(0);val asking=Mutex() }
    private val pictures=ConcurrentHashMap<String,Picture>()
    private val few=Semaphore(4)
    /** After no answer at all (offline), nothing is asked for a minute: a page of badges would each wait it out. */
    @Volatile private var quiet=0L
    private val dir by lazy {
        val all=File(root,"badge-pictures")
        val mine=version.encodeToByteArray().sha().take(16)
        all.listFiles()?.filter { it.name!=mine }?.forEach { it.deleteRecursively() }
        File(all,mine).apply { mkdirs() }
    }
    private fun of(path:String)=pictures.computeIfAbsent(path) { Picture() }
    private fun file(path:String)=File(dir,path.encodeToByteArray().sha())
    private fun noteFile(path:String)=File(dir,file(path).name+".json")
    private fun note(path:String)=runCatching { JSONObject(noteFile(path).readText()) }.getOrDefault(obj())

    fun changes(path:String):StateFlow<Int> = of(path).changes

    /** The kept copy of the site's picture, or null. One cut short by a crash is not a copy. */
    fun kept(path:String):ByteArray?=runCatching {
        file(path).takeIf { it.exists() }?.readBytes()?.takeIf { it.sha()==note(path).str("sha256") }
    }.getOrNull()

    private fun due(path:String,note:JSONObject):Boolean {
        val time=now()
        // (a clock set back does not hold the next ask off)
        return time-note.optLong("asked",Long.MIN_VALUE/2) !in 0 until DAY && time !in quiet-QUIET until quiet
    }

    /** Asks the site for [path] (Catalogs.icon) if it is due. Askers of one picture share one request. */
    suspend fun ask(path:String)=withContext(Dispatchers.IO) {
        val picture=of(path)
        picture.asking.withLock {
            if(due(path,note(path)))few.withPermit {
                val note=note(path)
                if(due(path,note))try { fetch(path,note,picture) }
                catch(e:CancellationException) { throw e }
                catch(_:IOException) { quiet=now()+QUIET }
                catch(_:Exception) { /* what is drawn stays */ }
            }
        }
    }

    private fun fetch(path:String,note:JSONObject,picture:Picture) {
        val old=kept(path)
        val answer=site.picture(path,if(old==null)"" else note.str("etag"),LIMIT)
        note.put("asked",now())
        val bytes=answer.bytes?.takeIf { readable(it) && draws(it) }
        if(bytes!=null) {
            writeAtomic(file(path),bytes)
            note.put("sha256",bytes.sha()).put("etag",answer.etag)
        }
        writeAtomic(noteFile(path),note.toString().encodeToByteArray())
        if(bytes!=null) {
            trim(path)
            if(old==null || !old.contentEquals(bytes))picture.changes.value++
        }
    }

    /** Past [most] bytes the pictures asked for longest ago go, never the one just kept. */
    private fun trim(path:String)=synchronized(this) {
        val files=dir.listFiles().orEmpty().filter { it.name.length==64 }
        var total=files.sumOf { it.length() }
        for(f in files.sortedBy { File(dir,it.name+".json").lastModified() }) {
            if(total<=most)break
            if(f.name==file(path).name)continue
            total-=f.length()
            f.delete();File(dir,f.name+".json").delete()
        }
    }

    companion object {
        const val LIMIT=1024*1024
        const val DAY=86_400_000L
        const val QUIET=60_000L
        private const val MOST=24L*1024*1024
        private val HEAD=byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a)

        /** A whole PNG of a sensible size: every chunk's checksum holds, and its pixels unpack to every row. */
        fun readable(bytes:ByteArray):Boolean {
            if(bytes.size !in 57..LIMIT || !bytes.copyOf(8).contentEquals(HEAD))return false
            val data=ByteBuffer.wrap(bytes)
            var at=8
            val pixels=Inflater()
            var unpacked=0L
            val room=ByteArray(16384)
            try {
                while(at+12<=bytes.size) {
                    val length=data.getInt(at)
                    if(length<0 || length>bytes.size-at-12)return false
                    val kind=String(bytes,at+4,4,Charsets.ISO_8859_1)
                    val sum=CRC32().apply { update(bytes,at+4,length+4) }.value.toInt()
                    if(sum!=data.getInt(at+8+length))return false
                    if(at==8 && (kind!="IHDR" || length!=13 || data.getInt(16) !in 1..1024 || data.getInt(20) !in 1..1024))return false
                    if(kind=="IDAT") {
                        pixels.setInput(bytes,at+8,length)
                        while(true) {
                            val n=pixels.inflate(room)
                            unpacked+=n
                            if(n==0 || unpacked>MOST)break
                        }
                    }
                    if(kind=="IEND") {
                        val bits=when(bytes[25].toInt()) { 0,3->1;2->3;4->2;6->4;else->return false }*bytes[24].toLong()
                        val rows=data.getInt(20)*(1+(data.getInt(16)*bits+7)/8)
                        // (an interlaced picture has a few more row starts)
                        return pixels.finished() && if(bytes[28].toInt()==0)unpacked==rows else unpacked>=rows
                    }
                    at+=length+12
                }
                return false
            } catch(_:DataFormatException) { return false } finally { pixels.end() }
        }
    }
}
