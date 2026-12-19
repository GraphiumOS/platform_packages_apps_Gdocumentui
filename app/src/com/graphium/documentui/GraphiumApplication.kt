package com.graphium.documentui

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.svg.SvgDecoder
import coil3.video.VideoFrameDecoder
import com.graphium.documentui.core.data.di.GraphiumContainer
import com.graphium.documentui.core.data.di.GraphiumContainerProvider

class GraphiumApplication : Application(), GraphiumContainerProvider, SingletonImageLoader.Factory {

    override lateinit var container: GraphiumContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = GraphiumContainer(this)
        container.schedulePeriodicIndex()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(SvgDecoder.Factory())
                add(VideoFrameDecoder.Factory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
    }
}
