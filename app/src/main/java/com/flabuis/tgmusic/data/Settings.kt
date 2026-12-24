package com.flabuis.tgmusic.data

import android.content.Context
import com.flabuis.tgmusic.td.Td
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

enum class AppTheme(val title: String) {
    SYSTEM("Как в системе"),
    LIGHT("Светлая"),
    DARK("Тёмная"),
    AMOLED("Очень тёмная (AMOLED)"),
}

/** Look of the live background. */
enum class LiveStyle(val title: String, val hint: String) {
    GLOW("Свечение", "Цветные пятна плавают по тёмному фону"),
    FLOW("Заливка", "Весь фон в цветах обложки, они перетекают и перемешиваются под бит"),
}

/** How playlists look on the home screen. */
enum class HomeLayout(val title: String) {
    GRID("Большие плитки"),
    LIST("Список"),
}

/** In what order playlists go on the home screen. */
enum class HomeSort(val title: String) {
    TITLE("По названию"),
    CUSTOM("Свой порядок"),
}

/** How one track flows into the next when Mix is on. */
enum class MixStyle(val title: String, val hint: String) {
    AUTO("Авто", "Плеер сам выбирает переход под темп и тональность треков"),
    FADE("Fade", "Один трек мягко затухает, другой нарастает"),
    RISE("Rise", "Старый трек «улетает» вверх через фильтр, новый проявляется из глухого звука"),
    BLEND("Blend", "Как у диджеев: треки играют вместе в такт, а посередине меняются басами"),
    ECHO("Echo", "Старый трек обрывается эхом в такт, новый заходит поверх"),
    /** Only in the transition editor: lines drawn by hand. */
    CUSTOM("Своё", "Нарисованные вручную линии громкости, басов и верхов"),
}

object Settings {
    private lateinit var ctx: Context

    private val _homeLayout = MutableStateFlow(HomeLayout.GRID)
    val homeLayout: StateFlow<HomeLayout> = _homeLayout
    fun setHomeLayout(v: HomeLayout) { _homeLayout.value = v; prefs().edit().putString("home_layout", v.name).apply() }

    private val _homeSort = MutableStateFlow(HomeSort.TITLE)
    val homeSort: StateFlow<HomeSort> = _homeSort
    fun setHomeSort(v: HomeSort) { _homeSort.value = v; prefs().edit().putString("home_sort", v.name).apply() }
    private val _theme = MutableStateFlow(AppTheme.SYSTEM)
    val theme: StateFlow<AppTheme> = _theme

    private val _liveBackground = MutableStateFlow(true)
    /** Animated background that reacts to the bass. */
    val liveBackground: StateFlow<Boolean> = _liveBackground

    fun setLiveBackground(on: Boolean) {
        _liveBackground.value = on
        prefs().edit().putBoolean("live_bg", on).apply()
    }

    private val _coverBeat = MutableStateFlow(true)
    /** Cover in the player bounces to the beat, like the player buttons. */
    val coverBeat: StateFlow<Boolean> = _coverBeat
    fun setCoverBeat(on: Boolean) { _coverBeat.value = on; prefs().edit().putBoolean("cover_beat", on).apply() }

    private val _vinylMode = MutableStateFlow(false)
    /** В плеере вместо обложки крутится виниловая пластинка (свайп по обложке). */
    val vinylMode: StateFlow<Boolean> = _vinylMode
    fun setVinylMode(on: Boolean) { _vinylMode.value = on; prefs().edit().putBoolean("vinyl_mode", on).apply() }

    private val _liveStyle = MutableStateFlow(LiveStyle.GLOW)
    val liveStyle: StateFlow<LiveStyle> = _liveStyle

    fun setLiveStyle(style: LiveStyle) {
        _liveStyle.value = style
        prefs().edit().putString("live_style", style.name).apply()
    }

    private val _crossfadeSec = MutableStateFlow(6)
    /** Seconds the end of one track overlaps the start of the next; 0 = off. */
    val crossfadeSec: StateFlow<Int> = _crossfadeSec

    fun setCrossfade(sec: Int) {
        _crossfadeSec.value = sec
        prefs().edit().putInt("crossfade", sec).apply()
    }

    private val _mixOn = MutableStateFlow(false)
    /** Mix: DJ-style transitions in tempo, like Mix in Spotify. */
    val mixOn: StateFlow<Boolean> = _mixOn
    fun setMixOn(on: Boolean) { _mixOn.value = on; prefs().edit().putBoolean("mix_on", on).apply() }

    private val _mixStyle = MutableStateFlow(MixStyle.AUTO)
    val mixStyle: StateFlow<MixStyle> = _mixStyle
    fun setMixStyle(v: MixStyle) { _mixStyle.value = v; prefs().edit().putString("mix_style", v.name).apply() }

    private val _liveBrightness = MutableStateFlow(1f)
    /** Brightness of the live background in the app (0.3..1.8, 1 = default). */
    val liveBrightness: StateFlow<Float> = _liveBrightness
    private val _idleBrightness = MutableStateFlow(1f)
    /** Same for the idle screen. */
    val idleBrightness: StateFlow<Float> = _idleBrightness
    private val _lyricsColor = MutableStateFlow(0xFFFFFFFF.toInt())
    /** Color of lyrics text (ARGB). 0 = take it from the album cover. */
    val lyricsColor: StateFlow<Int> = _lyricsColor

    /** Radial lyrics shadow: how long it stretches, and how far a light blob reaches the text. */
    private val _shadowSize = MutableStateFlow(1f)
    val shadowSize: StateFlow<Float> = _shadowSize
    fun setShadowSize(v: Float) { _shadowSize.value = v; prefs().edit().putFloat("shadow_size", v).apply() }
    private val _shadowReach = MutableStateFlow(1f)
    val shadowReach: StateFlow<Float> = _shadowReach
    fun setShadowReach(v: Float) { _shadowReach.value = v; prefs().edit().putFloat("shadow_reach", v).apply() }

    fun setLiveBrightness(v: Float) { _liveBrightness.value = v; prefs().edit().putFloat("live_brightness", v).apply() }
    fun setIdleBrightness(v: Float) { _idleBrightness.value = v; prefs().edit().putFloat("idle_brightness", v).apply() }
    fun setLyricsColor(argb: Int) { _lyricsColor.value = argb; prefs().edit().putInt("lyrics_color", argb).apply() }

    private val _karaoke = MutableStateFlow(false)
    /** Beta: the sung line fills up word by word, like karaoke. Off until turned on. */
    val karaoke: StateFlow<Boolean> = _karaoke
    fun setKaraoke(on: Boolean) { _karaoke.value = on; prefs().edit().putBoolean("karaoke", on).apply() }

    private val _bassVibration = MutableStateFlow(false)
    /** Phone vibrates on bass hits, stronger bass = stronger buzz. Off by default. */
    val bassVibration: StateFlow<Boolean> = _bassVibration
    fun setBassVibration(on: Boolean) { _bassVibration.value = on; prefs().edit().putBoolean("bass_vibration", on).apply() }

    fun init(context: Context) {
        ctx = context.applicationContext
        _bassVibration.value = prefs().getBoolean("bass_vibration", false)
        _karaoke.value = prefs().getBoolean("karaoke", false)
        val layout = prefs().getString("home_layout", null)
        _homeLayout.value = HomeLayout.entries.firstOrNull { it.name == layout } ?: HomeLayout.GRID
        val sort = prefs().getString("home_sort", null)
        _homeSort.value = HomeSort.entries.firstOrNull { it.name == sort } ?: HomeSort.TITLE
        _liveBrightness.value = prefs().getFloat("live_brightness", 1f)
        _shadowSize.value = prefs().getFloat("shadow_size", 1f)
        _shadowReach.value = prefs().getFloat("shadow_reach", 1f)
        _idleBrightness.value = prefs().getFloat("idle_brightness", 1f)
        _lyricsColor.value = prefs().getInt("lyrics_color", 0xFFFFFFFF.toInt())
        _crossfadeSec.value = prefs().getInt("crossfade", 6)
        _mixOn.value = prefs().getBoolean("mix_on", false)
        val mix = prefs().getString("mix_style", null)
        _mixStyle.value = MixStyle.entries.firstOrNull { it.name == mix } ?: MixStyle.AUTO
        _liveBackground.value = prefs().getBoolean("live_bg", true)
        _coverBeat.value = prefs().getBoolean("cover_beat", true)
        _vinylMode.value = prefs().getBoolean("vinyl_mode", false)
        val style = prefs().getString("live_style", null)
        _liveStyle.value = LiveStyle.entries.firstOrNull { it.name == style } ?: LiveStyle.GLOW
        val saved = prefs().getString("theme", null)
        _theme.value = AppTheme.entries.firstOrNull { it.name == saved } ?: AppTheme.SYSTEM
    }

    fun setTheme(theme: AppTheme) {
        _theme.value = theme
        prefs().edit().putString("theme", theme.name).apply()
    }

    private fun prefs() = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
}

/** Which tracks are fully saved on the phone (played once = kept for offline). */
object Downloads {
    private val _done = MutableStateFlow<Set<Int>>(emptySet())
    val done: StateFlow<Set<Int>> = _done

    fun observe(scope: CoroutineScope) {
        scope.launch {
            Td.fileUpdates.collect { f ->
                if (f.local.isDownloadingCompleted) {
                    if (f.id !in _done.value) _done.value = _done.value + f.id
                } else if (f.id in _done.value) {
                    _done.value = _done.value - f.id
                }
            }
        }
    }

    suspend fun check(fileId: Int) {
        val f = try { Td.send(TdApi.GetFile(fileId)) } catch (e: Exception) { return }
        if (f.local.isDownloadingCompleted && fileId !in _done.value) _done.value = _done.value + fileId
    }

    /** Size of downloaded music and covers, in bytes. */
    suspend fun cacheSize(): Long = Td.send(TdApi.GetStorageStatisticsFast()).filesSize

    suspend fun clear() {
        Td.send(
            TdApi.OptimizeStorage(
                0, 0, 0, 0,
                arrayOf(TdApi.FileTypeAudio(), TdApi.FileTypeDocument(), TdApi.FileTypeThumbnail(), TdApi.FileTypeVideo()),
                LongArray(0), LongArray(0), false, 20
            )
        )
        _done.value = emptySet()
    }
}
