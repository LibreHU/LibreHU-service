package org.librehu.service.platform

import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaCodecList

/** What is told by looking at the ROM rather than by the head unit's profile. */
object Present {
    /** A MediaTek hardware decoder: the only one that knows `vdec-lowlatency`. */
    val mediaTekDecoder: Boolean by lazy {
        runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { it.name.startsWith("OMX.MTK.", true) || it.name.startsWith("c2.mtk.", true) } }
            .getOrDefault(false)
    }

    fun app(
        context: Context,
        pkg: String,
    ): Boolean = runCatching { context.packageManager.getPackageInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS) }.isSuccess
}
