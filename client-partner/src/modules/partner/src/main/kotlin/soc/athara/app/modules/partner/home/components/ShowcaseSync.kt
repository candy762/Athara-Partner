package soc.athara.app.modules.partner.home.components

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import soc.athara.app.modules.partner.location.PlaceSelection
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import soc.athara.app.core.network.ApiResult
import soc.athara.app.core.network.Core
import soc.athara.app.core.network.apiCall
import soc.athara.app.modules.partner.data.PartnerApi
import soc.athara.app.modules.partner.data.ShowcaseCardDto
import soc.athara.app.modules.partner.data.ShowcaseCardRequest

/**
 * Keeps [ShowcaseCardStore] (the on-phone cache) and the backend (PostgreSQL + MinIO) in step.
 *
 * A card that changed on this phone since its last sync is uploaded; an unchanged card takes the server's version.
 * Deletions are recorded explicitly, so a card missing from the cache never deletes anything on the server.
 * Every failure is silent and retried on the next save or the next time a showcase screen opens.
 */
internal object ShowcaseSync {
    /** Bumped whenever a sync changed the cache; screens reload their lists when it moves. */
    var revision by mutableIntStateOf(0)
        private set

    private val api: PartnerApi by lazy { Core.create(PartnerApi::class.java) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()

    private fun prefs(context: Context) = context.getSharedPreferences("partner_showcase_sync", Context.MODE_PRIVATE)

    fun request(context: Context, owner: String) {
        if (owner.isBlank() || owner == "null") return
        val app = context.applicationContext
        scope.launch { mutex.withLock { runCatching { sync(app, owner) } } }
    }

    /** Call before removing a card from the cache. */
    fun markDeleted(context: Context, owner: String, cardId: Long) {
        val ids = deletedIds(context, owner) + cardId.toString()
        prefs(context).edit().putStringSet("deleted_$owner", ids).apply()
    }

    /** Takes a card back off the deleted list (Undo), as long as the sync has not removed it on the server yet. */
    fun unmarkDeleted(context: Context, owner: String, cardId: Long) {
        prefs(context).edit().putStringSet("deleted_$owner", deletedIds(context, owner) - cardId.toString()).apply()
    }

    private fun deletedIds(context: Context, owner: String): Set<String> =
        prefs(context).getStringSet("deleted_$owner", emptySet()).orEmpty().toSet()

    private fun readMap(context: Context, key: String): MutableMap<String, String> = runCatching {
        val o = JSONObject(prefs(context).getString(key, "{}") ?: "{}")
        o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap()
    }.getOrDefault(mutableMapOf())

    private fun writeMap(context: Context, key: String, map: Map<String, String>) {
        prefs(context).edit().putString(key, JSONObject(map).toString()).apply()
    }

    private suspend fun sync(context: Context, owner: String) {
        // card id -> the card as last synced; local file path -> server image id
        val synced = readMap(context, "synced_$owner")
        val images = readMap(context, "images_$owner")

        for (id in deletedIds(context, owner)) {
            val cardId = id.toLongOrNull() ?: continue
            if (apiCall { api.deleteShowcaseCard(cardId) } !is ApiResult.Ok) return
            synced.remove(id)
            writeMap(context, "synced_$owner", synced)
            prefs(context).edit().putStringSet("deleted_$owner", deletedIds(context, owner) - id).apply()
        }

        for (card in ShowcaseCardStore.load(context, owner)) {
            if (synced[card.id.toString()] == card.toString()) continue
            if (push(context, owner, card, images)) {
                synced[card.id.toString()] = card.toString()
                writeMap(context, "synced_$owner", synced)
            }
        }

        val remote = when (val result = apiCall { api.showcaseCards() }) {
            is ApiResult.Ok -> result.value.cards
            is ApiResult.Failure -> return
        }
        val before = ShowcaseCardStore.load(context, owner).associateBy { it.id }
        val changed = mutableMapOf<Long, ShowcaseCard>()
        for (dto in remote) {
            if (dto.id.toString() in deletedIds(context, owner)) continue
            val local = before[dto.id]
            if (local != null && synced[dto.id.toString()] != local.toString()) continue // unsent local edit wins
            val card = fetch(context, owner, dto, images) ?: continue
            if (card != local) changed[card.id] = card
        }
        // Synced earlier, unchanged here, and no longer on the server: deleted elsewhere.
        val remoteIds = remote.map { it.id }.toSet()
        val gone = before.values.filter { it.id !in remoteIds && synced[it.id.toString()] == it.toString() }.map { it.id }.toSet()
        if (changed.isEmpty() && gone.isEmpty()) return

        // Runs on the main thread, like every screen's save, so nothing can slip in between read and write.
        val current = ShowcaseCardStore.load(context, owner).associateBy { it.id }.toMutableMap()
        val deleted = deletedIds(context, owner)
        changed.forEach { (id, card) ->
            if (current[id] == before[id] && id.toString() !in deleted) {
                current[id] = card
                synced[id.toString()] = card.toString()
            }
        }
        gone.forEach { id ->
            if (current[id] == before[id]) {
                current.remove(id)
                synced.remove(id.toString())
            }
        }
        ShowcaseCardStore.write(context, owner, current.values.sortedByDescending { it.createdAt })
        writeMap(context, "synced_$owner", synced)
        revision++
    }

    private suspend fun push(context: Context, owner: String, card: ShowcaseCard, images: MutableMap<String, String>): Boolean {
        suspend fun upload(path: String): String? {
            images[path]?.let { return it }
            val file = File(path)
            val part = MultipartBody.Part.createFormData("file", file.name, file.asRequestBody("image/jpeg".toMediaType()))
            val id = (apiCall { api.uploadShowcaseImage(part) } as? ApiResult.Ok)?.value?.id ?: return null
            images[path] = id
            writeMap(context, "images_$owner", images)
            return id
        }

        val cover = card.imagePath?.takeIf { File(it).isFile }?.let { upload(it) ?: return false }
        val pictures = mutableListOf<String>()
        for (path in card.showcasePaths.filter { File(it).isFile }) pictures += upload(path) ?: return false

        val result = apiCall { api.putShowcaseCard(card.id, ShowcaseCardRequest(toData(card), cover, pictures)) }
        if (result is ApiResult.Failure && result.code == "UNKNOWN_IMAGE") {
            // The server no longer has one of these pictures: upload them again next time.
            (listOfNotNull(card.imagePath) + card.showcasePaths).forEach { images.remove(it) }
            writeMap(context, "images_$owner", images)
        }
        return result is ApiResult.Ok
    }

    /** The server's card with its pictures present on the phone, or null if one could not be downloaded. */
    private suspend fun fetch(context: Context, owner: String, dto: ShowcaseCardDto, images: MutableMap<String, String>): ShowcaseCard? {
        suspend fun download(id: String): String? {
            images.entries.firstOrNull { it.value == id && File(it.key).isFile }?.let { return it.key }
            val body = (apiCall { api.showcaseImage(id) } as? ApiResult.Ok)?.value ?: return null
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.filesDir, "showcase_card_images").apply { mkdirs() }
                    val part = File(dir, "$id.part")
                    body.use { b -> part.outputStream().use { b.byteStream().copyTo(it) } }
                    val target = File(dir, "$id.jpg")
                    check(part.renameTo(target))
                    target.absolutePath
                }.getOrNull()
            } ?: return null
            images[path] = id
            writeMap(context, "images_$owner", images)
            return path
        }

        val cover = dto.coverImageId?.let { download(it) ?: return null }
        val pictures = mutableListOf<String>()
        for (id in dto.imageIds) pictures += download(id) ?: return null
        return fromData(dto.id, dto.data, cover, pictures)
    }

    private fun toData(card: ShowcaseCard): JsonObject = buildJsonObject {
        put("header", card.header)
        put("tagline", card.tagline)
        put("price", card.price)
        put("priceLabel", card.priceLabel)
        put("likes", card.likes)
        put("location", card.location)
        putJsonArray("categories") { card.categories.forEach { add(it) } }
        put("ctaType", card.ctaType)
        put("ctaLabel", card.ctaLabel)
        put("ctaValue", card.ctaValue)
        put("ctaIcon", card.ctaIcon)
        put("ctaStyle", card.ctaStyle)
        put("ctaColor", card.ctaColor)
        put("ctaExternal", card.ctaExternal)
        put("createdAt", card.createdAt)
        put("remoteId", card.remoteId)
        put("scope", card.scope)
        putJsonArray("places") {
            card.places.forEach { pl ->
                add(buildJsonObject { put("name", pl.name); put("latitude", pl.latitude); put("longitude", pl.longitude) })
            }
        }
    }

    private fun fromData(id: Long, data: JsonObject, cover: String?, pictures: List<String>): ShowcaseCard {
        fun primitive(key: String) = data[key] as? JsonPrimitive
        fun text(key: String) = primitive(key)?.contentOrNull.orEmpty()
        return ShowcaseCard(
            id = id, header = text("header"), tagline = text("tagline"),
            price = primitive("price")?.doubleOrNull,
            priceLabel = text("priceLabel"),
            likes = primitive("likes")?.intOrNull ?: 0,
            imagePath = cover,
            location = text("location"),
            showcasePaths = pictures,
            categories = (data["categories"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            ctaType = text("ctaType"), ctaLabel = text("ctaLabel"), ctaValue = text("ctaValue"),
            ctaIcon = text("ctaIcon"),
            ctaStyle = text("ctaStyle").ifBlank { "filled" },
            ctaColor = text("ctaColor").ifBlank { DefaultCtaColor },
            ctaExternal = primitive("ctaExternal")?.booleanOrNull ?: false,
            createdAt = primitive("createdAt")?.longOrNull ?: 0L,
            remoteId = primitive("remoteId")?.contentOrNull,
            scope = text("scope"),
            places = (data["places"] as? JsonArray).orEmpty().mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                val name = (o["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val lat = (o["latitude"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val lng = (o["longitude"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                PlaceSelection(name, lat, lng)
            },
        )
    }
}
