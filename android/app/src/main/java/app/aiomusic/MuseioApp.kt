package app.aiomusic

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import okhttp3.OkHttpClient

class MuseioApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Net.load(this)
        Thread { Updater.cleanup(this) }.start()
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(OkHttpClient.Builder().addInterceptor(Net.auth).build())
        .build()
}
