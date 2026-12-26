package com.felixwrn.wrnchat

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import com.felixwrn.wrnchat.data.ChatRepository
import com.felixwrn.wrnchat.data.Endpoints
import com.felixwrn.wrnchat.data.SettingsStore

open class App : Application(), ImageLoaderFactory {
    open val endpoints = Endpoints()
    val settings by lazy { SettingsStore(this) }
    val chat by lazy { ChatRepository(settings, endpoints, bundledBadges = assets.open("badges.json").bufferedReader().use { it.readText() }) }
    val alerts by lazy { Alerts(this, settings) }

    /** Startet die Verbindung, sobald die App zum ersten Mal sichtbar wird. */
    val session by lazy {
        chat.onLive = { channel, message -> alerts.onMessage(channel.name, message) }
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = chat.networkAvailable()
            },
        )
        chat
    }

    override fun newImageLoader() = ImageLoader.Builder(this).components {
        if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
    }.build()
}
