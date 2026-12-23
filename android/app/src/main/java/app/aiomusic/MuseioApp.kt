package app.aiomusic

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import okhttp3.OkHttpClient

class MuseioApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Platform.tv = packageName.startsWith("app.museio.tv")
        Net.load(this)
        Thread {
            Updater.cleanup(this)
            ArtProvider.trimAll(this)
        }.start()
    }

    override fun newImageLoader(): ImageLoader {
        val maxBytes = if (Platform.tv) 64L * 1024 * 1024 else 340L * 1024 * 1024
        return ImageLoader.Builder(this)
            .okHttpClient(OkHttpClient.Builder().addInterceptor(Net.auth).build())
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(maxBytes)
                    .build()
            }
            .build()
    }
}
