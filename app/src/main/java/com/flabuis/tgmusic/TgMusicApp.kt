package com.flabuis.tgmusic

import android.app.Application
import com.flabuis.tgmusic.anime.AnimeDownloads
import com.flabuis.tgmusic.anime.AnimeHistory
import com.flabuis.tgmusic.data.Access
import com.flabuis.tgmusic.data.CoverArt
import com.flabuis.tgmusic.data.Downloads
import com.flabuis.tgmusic.data.Equalizer
import com.flabuis.tgmusic.data.Library
import com.flabuis.tgmusic.data.ListenStats
import com.flabuis.tgmusic.data.Lyrics
import com.flabuis.tgmusic.data.Settings
import com.flabuis.tgmusic.data.MixEdits
import com.flabuis.tgmusic.data.Updater
import com.flabuis.tgmusic.player.MixAnalyzer
import kotlinx.coroutines.MainScope
import com.flabuis.tgmusic.td.ApiConfig
import com.flabuis.tgmusic.td.Td

class TgMusicApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ApiConfig.init(this)
        Library.init(this)
        ListenStats.init(this)
        CoverArt.init(this)
        Equalizer.init(this)
        AnimeHistory.init(this)
        AnimeDownloads.init(this)
        Settings.init(this)
        MixAnalyzer.init(this)
        MixEdits.init(this)
        Access.init(this)
        Updater.init(this)
        Td.init(this)
        Downloads.observe(MainScope())
        Lyrics.start(this, MainScope())
    }
}
