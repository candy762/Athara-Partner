package soc.athara.app.shared.authentication.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import okhttp3.OkHttpClient
import okhttp3.Request
import soc.athara.app.shared.designsystem.BrandImages
import soc.athara.app.shared.designsystem.ImageDecoding
import kotlin.math.max





internal class ProfilePhotoStore(private val context: Context) {
    private val dir get() = File(context.filesDir, "profile_photos")

    
    enum class Kind(val suffix: String, val maxSide: Int, val png: Boolean = false) {
        PROFILE("", 1024),
        COVER("_cover", 1600),
        LOGO("_logo", 1024, png = true),
        LABEL("_label", 1600, png = true);

        val ext get() = if (png) "png" else "jpg"
        val mime get() = if (png) "image/png" else "image/jpeg"
    }

    



    private fun fileFor(userId: String, kind: Kind): File =
        if (kind.png) File(dir, "$userId${kind.suffix}_${System.currentTimeMillis()}.${kind.ext}")
        else File(dir, "$userId${kind.suffix}.${kind.ext}")

    
    private fun latest(userId: String, kind: Kind): File? =
        if (kind.png) {
            dir.listFiles { f -> f.isFile && f.name.startsWith("$userId${kind.suffix}_") && f.name.endsWith(".${kind.ext}") }
                ?.maxByOrNull { it.name }
        } else {
            File(dir, "$userId${kind.suffix}.${kind.ext}").takeIf { it.isFile }
        }

    
    private fun prune(userId: String, kind: Kind, keep: File? = null) {
        if (!kind.png) return
        dir.listFiles { f -> f.name.startsWith("$userId${kind.suffix}_") && f.name.endsWith(".${kind.ext}") }
            ?.filter { it != keep }?.forEach { it.delete() }
    }

    
    fun save(userId: String, uri: String, kind: Kind = Kind.PROFILE): String? = runCatching {
        val decoded = ImageDecoding.decode(context.contentResolver, Uri.parse(uri), kind.maxSide) ?: return@runCatching null
        
        val bitmap = when (kind) {
            Kind.LOGO -> BrandImages.normalizeLogo(decoded)
            Kind.LABEL -> BrandImages.normalizeLabel(decoded)
            else -> decoded
        }
        dir.mkdirs()
        val file = fileFor(userId, kind)
        file.outputStream().use {
            if (kind.png) bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            else bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)
        }
        prune(userId, kind, keep = file)
        file.absolutePath
    }.getOrNull()

    
    fun existingPath(userId: String, kind: Kind): String? = latest(userId, kind)?.absolutePath

    
    fun download(userId: String, url: String, kind: Kind, http: OkHttpClient): String? = runCatching {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return@use null
            dir.mkdirs()
            if (kind.png) {
                
                val bytes = response.body.bytes()
                val current = latest(userId, kind)
                if (current != null && current.readBytes().contentEquals(bytes)) return@use current.absolutePath
                val file = fileFor(userId, kind)
                file.writeBytes(bytes)
                prune(userId, kind, keep = file)
                file.absolutePath
            } else {
                val file = fileFor(userId, kind)
                response.body.byteStream().use { input -> file.outputStream().use { input.copyTo(it) } }
                file.absolutePath
            }
        }
    }.getOrNull()

    
    fun deleteAll() {
        dir.deleteRecursively()
    }

    
    fun delete(userId: String, kind: Kind? = null) {
        (kind?.let { listOf(it) } ?: Kind.values().toList()).forEach {
            if (it.png) prune(userId, it) else File(dir, "$userId${it.suffix}.${it.ext}").delete()
        }
    }
}
