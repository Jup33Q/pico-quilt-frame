package com.pico.quilt.app.platform

import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

/**
 * LaunchActivity — the SDK stub launcher declared as the manifest LAUNCHER
 * activity (AndroidManifest.xml).
 *
 * Why a stub: all spatial lifecycle (Stage, tracking, attachment panels)
 * lives in the Spatial SDK's SpatialLaunchActivity base; the app side only
 * needs a concrete subclass for the manifest entry. The stage-style
 * meta-data (pico.spatial.stage.style=1 = Mixed VST passthrough) is read
 * from the manifest by the SDK at stage creation — see the hard-constraint
 * note there and PLAN §7-31/34.
 */
class LaunchActivity : SpatialLaunchActivity()
