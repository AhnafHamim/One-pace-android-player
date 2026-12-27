package com.personal.paceplayer

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load

/** True on Android TV / Google TV, where the remote is the only input. Used to word hints for a remote or for touch. */
fun Context.isTv(): Boolean = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

/** Gentle zoom on the focused card, like TV streaming apps. */
fun View.zoomOnFocus(scale: Float = 1.06f, extra: ((Boolean) -> Unit)? = null) {
    setOnFocusChangeListener { v, has ->
        v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f).setDuration(140).start()
        v.translationZ = if (has) 8f else 0f
        extra?.invoke(has)
    }
}

fun ImageView.loadArt(url: String?) {
    if (url.isNullOrBlank()) { setImageDrawable(null); return }
    load(url) { crossfade(true) }
}

fun Arc.metaLine(): String = listOfNotNull(
    "${episodes.size} episode${if (episodes.size == 1) "" else "s"}",
    duration.takeIf { it.isNotBlank() },
    chapters.takeIf { it.isNotBlank() }?.let { "Chapters $it" },
).joinToString("  •  ").uppercase()

fun Episode.metaLine(): String = listOfNotNull(
    chapters.takeIf { it.isNotBlank() }?.let { "Chapters $it" },
    animeEps.takeIf { it.isNotBlank() }?.let { "Anime $it" },
).joinToString("   •   ")

fun versionLabel(store: Store) =
    "${Languages.name(store.language)} · ${Versions.name(store.version)} · ${store.resolution}p"

enum class SettingChange { LANGUAGE, VERSION, QUALITY, AUTOPLAY, INTRO }

val introModes = listOf(
    "off" to "Off",
    "button" to "Show a Skip button (press ▲)",
)
fun introModeName(m: String) = introModes.firstOrNull { it.first == m }?.second ?: m

private fun dialog(activity: Activity) =
    AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)

/** Settings: language, version, quality, autoplay. Calls [changed] after any change. */
fun showSettings(activity: Activity, changed: (SettingChange) -> Unit) {
    val store = App.store
    val items = arrayOf(
        "Language:  ${Languages.name(store.language)}",
        "Version:  ${Versions.name(store.version)}",
        "Quality:  ${store.resolution}p",
        "Autoplay next episode:  ${if (store.autoplayNext) "On" else "Off"}",
        "Skip opening:  ${introModeName(store.introMode)}",
        "Opening length:  ${store.introSeconds} s",
    ) + if (activity.isTv()) emptyArray<String>() else arrayOf("Playback gestures")
    val reopen = { c: SettingChange -> changed(c); showSettings(activity, changed) }
    dialog(activity)
        .setTitle("Settings")
        .setItems(items) { _, which ->
            when (which) {
                0 -> pickLanguage(activity) { reopen(SettingChange.LANGUAGE) }
                1 -> pickVersion(activity) { reopen(SettingChange.VERSION) }
                2 -> pickQuality(activity) { reopen(SettingChange.QUALITY) }
                3 -> { store.autoplayNext = !store.autoplayNext; reopen(SettingChange.AUTOPLAY) }
                4 -> pickIntroMode(activity) { reopen(SettingChange.INTRO) }
                5 -> pickIntroLength(activity) { reopen(SettingChange.INTRO) }
                6 -> gestureSettings(activity) { showSettings(activity, changed) }
            }
        }
        .setNegativeButton("Close", null)
        .show()
}

private fun gestureSettings(activity: Activity, back: () -> Unit) {
    val store = App.store
    val levels = listOf(0, 25, 50, 75, 100, 125, 150, 200)
    fun label(value: Int, unit: String) = if (value == 0) "Off" else "$value$unit"
    fun pick(title: String, options: List<Int>, current: Int, unit: String, save: (Int) -> Unit) {
        dialog(activity)
            .setTitle(title)
            .setSingleChoiceItems(options.map { label(it, unit) }.toTypedArray(), options.indexOf(current)) { d, i ->
                save(options[i])
                d.dismiss()
                gestureSettings(activity, back)
            }
            .setNegativeButton("Back") { _, _ -> gestureSettings(activity, back) }
            .show()
    }
    val entries = arrayOf(
        "Left swipe up/down · Brightness  " + label(store.brightnessSensitivity, "%"),
        "Right swipe up/down · Volume  " + label(store.volumeSensitivity, "%"),
        "Double-tap to seek  " + label(store.doubleTapSeconds, " s"),
    )
    dialog(activity)
        .setTitle("Playback gestures")
        .setItems(entries) { _, i ->
            when (i) {
                0 -> pick("Brightness sensitivity", levels, store.brightnessSensitivity, "%") { store.brightnessSensitivity = it }
                1 -> pick("Volume sensitivity", levels, store.volumeSensitivity, "%") { store.volumeSensitivity = it }
                2 -> pick("Double-tap left or right", listOf(0, 5, 10, 15, 20, 30, 45, 60), store.doubleTapSeconds, " s") { store.doubleTapSeconds = it }
            }
        }
        .setNegativeButton("Back") { _, _ -> back() }
        .show()
}

fun pickLanguage(activity: Activity, done: () -> Unit) {
    val store = App.store
    val names = Languages.all.map { it.second }.toTypedArray()
    val cur = Languages.all.indexOfFirst { it.first == store.language }.coerceAtLeast(0)
    dialog(activity)
        .setTitle("Language (episodes not available in it play in English)")
        .setSingleChoiceItems(names, cur) { d, which ->
            d.dismiss()
            val code = Languages.all[which].first
            if (code != store.language) { store.language = code; done() }
        }
        .show()
}

fun pickVersion(activity: Activity, done: () -> Unit) {
    val store = App.store
    val names = Versions.all.map { it.second }.toTypedArray()
    val cur = Versions.all.indexOfFirst { it.first == store.version }.coerceAtLeast(0)
    dialog(activity)
        .setTitle("Preferred version (falls back to subtitles if missing)")
        .setSingleChoiceItems(names, cur) { d, which ->
            store.version = Versions.all[which].first; d.dismiss(); done()
        }
        .show()
}

fun pickIntroMode(activity: Activity, done: () -> Unit) {
    val store = App.store
    dialog(activity)
        .setTitle("Skip opening")
        .setSingleChoiceItems(introModes.map { it.second }.toTypedArray(),
            introModes.indexOfFirst { it.first == store.introMode }.coerceAtLeast(0)) { d, which ->
            store.introMode = introModes[which].first; d.dismiss(); done()
        }
        .show()
}

fun pickIntroLength(activity: Activity, done: () -> Unit) {
    val store = App.store
    val opts = (30..180 step 5).toList()
    dialog(activity)
        .setTitle("Opening length (how far Skip jumps)")
        .setSingleChoiceItems(opts.map { "$it s" }.toTypedArray(), opts.indexOf(store.introSeconds)) { d, which ->
            store.introSeconds = opts[which]; d.dismiss(); done()
        }
        .show()
}

fun pickQuality(activity: Activity, done: () -> Unit) {
    val store = App.store
    val opts = arrayOf("1080", "720", "480")
    dialog(activity)
        .setTitle("Quality")
        .setSingleChoiceItems(opts.map { "${it}p" }.toTypedArray(), opts.indexOf(store.resolution).coerceAtLeast(0)) { d, which ->
            store.resolution = opts[which]; d.dismiss(); done()
        }
        .show()
}

/**
 * Lists every language/version this arc has. Picking one makes it the default
 * (language + version). Languages other than the current one are listed too, but
 * choosing one of those changes the app language, so it reports LANGUAGE.
 */
fun pickArcVersion(activity: Activity, arc: Arc, done: (SettingChange) -> Unit) {
    val store = App.store
    val keys = Versions.availableIn(arc)
    if (keys.isEmpty()) return
    val current = keys.indexOfFirst { Versions.langOf(it) == store.language && Versions.split(it).second == store.version }
    val labels = keys.map { k ->
        val eps = arc.episodes.count { it.links[k].orEmpty().isNotEmpty() }
        val count = if (arc.episodes.isEmpty() || eps == arc.episodes.size) "" else "  ($eps of ${arc.episodes.size} episodes)"
        Versions.label(k) + count
    }.toTypedArray()
    dialog(activity)
        .setTitle("Available for ${arc.title}")
        .setSingleChoiceItems(labels, current) { d, which ->
            d.dismiss()
            val lang = Versions.langOf(keys[which])
            val type = Versions.split(keys[which]).second
            store.version = type
            if (lang != store.language) { store.language = lang; done(SettingChange.LANGUAGE) }
            else done(SettingChange.VERSION)
        }
        .setNeutralButton("Quality…") { _, _ -> pickQuality(activity) { done(SettingChange.QUALITY) } }
        .show()
}

/** Short tags like "EN SUB · ES SUB · ES DUB" for an arc. */
fun availabilityLine(arc: Arc): String =
    Versions.availableIn(arc).joinToString("  ·  ") { k ->
        val (lang, type) = Versions.split(k)
        "${Languages.short(lang)} ${type.uppercase()}"
    }

// ---------------- Adapters ----------------

class CardHolder(v: View) : RecyclerView.ViewHolder(v) {
    val image: ImageView = v.findViewById(R.id.image)
    val title: TextView = v.findViewById(R.id.title)
    val sub: TextView = v.findViewById(R.id.sub)
    val badge: TextView = v.findViewById(R.id.badge)
    val progress: ProgressBar = v.findViewById(R.id.progress)
}

// Every row contributes its actual height to the home ScrollView. Reuse cards on
// resume so updating progress doesn't discard focus or the scroll position.
class ArcGrid(
    private val container: LinearLayout,
    private val columns: Int,
    private val onFocus: (Arc) -> Unit,
    private val onClick: (Arc) -> Unit,
) {
    private val cards = mutableListOf<CardHolder>()

    fun focusFirst() { cards.firstOrNull()?.itemView?.requestFocus() }

    fun show(arcs: List<Arc>) {
        if (cards.size != arcs.size) {
            container.removeAllViews()
            cards.clear()
            val inflater = LayoutInflater.from(container.context)
            for (start in arcs.indices step columns) {
                val row = LinearLayout(container.context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    clipChildren = false
                }
                container.addView(row, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                repeat(columns) { offset ->
                    val card = inflater.inflate(R.layout.item_card, row, false)
                    val params = card.layoutParams as LinearLayout.LayoutParams
                    params.width = 0
                    params.weight = 1f
                    card.findViewById<View>(R.id.cardContent).layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
                    if (start + offset < arcs.size) cards.add(CardHolder(card))
                    else card.visibility = View.INVISIBLE
                    row.addView(card, params)
                }
            }
        }
        arcs.forEachIndexed { pos, arc -> bind(cards[pos], pos, arc) }
    }

    private fun bind(h: CardHolder, pos: Int, arc: Arc) {
        val store = App.store
        h.image.loadArt(arc.image ?: arc.episodes.firstOrNull()?.image)
        h.title.text = arc.title
        val lang = store.language
        val hasLang = lang != "en" && Versions.availableIn(arc).any { Versions.langOf(it) == lang }
        h.sub.text = "ARC ${pos + 1}" + if (hasLang) "  ·  ${Languages.short(lang)}" else ""
        val watched = arc.episodes.count { store.isWatched(it.slug) }
        h.badge.visibility = View.VISIBLE
        h.badge.text = if (arc.episodes.isNotEmpty() && watched == arc.episodes.size) "✓ DONE" else "${arc.episodes.size} EP"
        h.progress.visibility = if (watched > 0) View.VISIBLE else View.GONE
        h.progress.progress = if (arc.episodes.isEmpty()) 0 else watched * 1000 / arc.episodes.size
        h.itemView.zoomOnFocus { if (it) onFocus(arc) }
        h.itemView.setOnClickListener { onClick(arc) }
    }
}

class ContinueAdapter(
    private val onFocus: (Episode) -> Unit,
    private val onClick: (Episode) -> Unit,
) : RecyclerView.Adapter<CardHolder>() {
    var items: List<Episode> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    override fun onCreateViewHolder(p: ViewGroup, t: Int) =
        CardHolder(LayoutInflater.from(p.context).inflate(R.layout.item_card, p, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: CardHolder, pos: Int) {
        val ep = items[pos]
        val pm = App.store.progressPermille(ep.slug)
        h.image.loadArt(ep.image)
        h.title.text = ep.title
        h.sub.text = "${ep.arcTitle} · ${ep.label}".uppercase()
        h.badge.visibility = if (pm == 0) View.VISIBLE else View.GONE
        h.badge.text = "UP NEXT"
        h.progress.visibility = if (pm > 0) View.VISIBLE else View.GONE
        h.progress.progress = pm
        h.itemView.zoomOnFocus { if (it) onFocus(ep) }
        h.itemView.setOnClickListener { onClick(ep) }
    }
}

class EpisodeHolder(v: View) : RecyclerView.ViewHolder(v) {
    val image: ImageView = v.findViewById(R.id.image)
    val num: TextView = v.findViewById(R.id.num)
    val title: TextView = v.findViewById(R.id.title)
    val desc: TextView = v.findViewById(R.id.desc)
    val meta: TextView = v.findViewById(R.id.meta)
    val badge: TextView = v.findViewById(R.id.badge)
    val progress: ProgressBar = v.findViewById(R.id.progress)
}

class EpisodeAdapter(
    private val onClick: (Episode) -> Unit,
    private val onLongClick: (Episode) -> Unit,
) : RecyclerView.Adapter<EpisodeHolder>() {
    var items: List<Episode> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    override fun onCreateViewHolder(p: ViewGroup, t: Int) =
        EpisodeHolder(LayoutInflater.from(p.context).inflate(R.layout.item_episode, p, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: EpisodeHolder, pos: Int) {
        val ep = items[pos]
        val store = App.store
        val watched = store.isWatched(ep.slug)
        val pm = store.progressPermille(ep.slug)
        h.image.loadArt(ep.image)
        h.num.text = listOfNotNull("EPISODE ${ep.number}", ep.duration.takeIf { it.isNotBlank() }?.uppercase()).joinToString("  •  ")
        h.title.text = ep.title
        h.desc.text = ep.description
        h.desc.visibility = if (ep.description.isBlank()) View.GONE else View.VISIBLE
        h.meta.text = ep.metaLine()
        h.badge.visibility = if (watched) View.VISIBLE else View.GONE
        h.progress.visibility = if (!watched && pm > 0) View.VISIBLE else View.GONE
        h.progress.progress = pm
        h.itemView.alpha = if (watched) 0.75f else 1f
        h.itemView.zoomOnFocus(1.02f)
        h.itemView.setOnClickListener { onClick(ep) }
        h.itemView.setOnLongClickListener { onLongClick(ep); true }
    }
}
