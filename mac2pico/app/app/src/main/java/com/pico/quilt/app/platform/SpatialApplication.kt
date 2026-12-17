package com.pico.quilt.app.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.pico.quilt.app.mainApp
import com.pico.quilt.app.net.QuiltController

/**
 * SpatialApplication — app bootstrap (manifest android:name).
 *
 * Order matters: QuiltController.init(this) must run BEFORE launch(::mainApp)
 * because the controller's first composition reads (cacheDir for the
 * quilt cache / last-quilt marker, the variant-registry assets) all resolve
 * appContext here — composing first would race the init and drop the
 * restored quilt (the M1.3 "quilt 无法显示" regression class, PLAN §7-40).
 * launch(::mainApp) then hands the SDK scope to the composition root
 * (Main.kt); nothing else belongs in this class.
 */
class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        QuiltController.init(this)
        launch(::mainApp)
    }
}
