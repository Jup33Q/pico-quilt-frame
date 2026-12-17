package com.pico.quilt.app

import com.pico.quilt.app.content.QuiltFrameImmersive
import com.pico.quilt.app.content.QuiltFrameStage
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage

/**
 * Immersive Stage id (D1 dual-mode, HMD_EYE_DESIGN.md §2): the non-default
 * Stage that the transport-bar toggle opens via
 * `SpatialNavigator.openStage(id = IMMERSIVE_STAGE_ID, style = StageStyle.Mixed)`
 * to enter Full Space (HMD + eye tracking only available there). Declared in
 * the DSL here (non-default Stages need no manifest entry — official
 * WelcomeSpace sample pattern), opened/closed dynamically.
 */
const val IMMERSIVE_STAGE_ID = "immersive"

/**
 * mainApp — the app's single-container composition root (Spatial SDK entry).
 *
 * Why this shape: the SDK template boots through SpatialApplication →
 * `launch(::mainApp)`, handing a SpatialAppScope that must open a container
 * before any content is composed. PicoTheme is the SDK-recommended chrome
 * (the theme supplies the colorScheme/typography the quilt UI reads). The
 * whole product is the one QuiltFrameStage content tree.
 *
 * Shared Space migration (2026-12-16, SHARESPACE_DESIGN.md): the container
 * switched from `DefaultStage` (a Stage ⇒ PICO OS 6 **Full Space**, exclusive)
 * to `DefaultWindowContainer` (a WindowContainer ⇒ **Shared Space**, the
 * PICO OS 6 multi-app co-existence mode). Per the official SpaceState rule
 * "an application that opens a Stage runs in a full space", Shared Space is
 * only reachable via WindowContainer (Planar/Volumetric). The VST passthrough
 * *requirement* is preserved by Shared Space's built-in real-environment
 * background (the manifest `pico.spatial.stage.style` key no longer applies —
 * it configures a Stage); passthrough equivalence is verified on device
 * (SHARESPACE_DESIGN §3 R1 / §4) before this is considered done.
 *
 * D1 dual-mode (2026-12-17, HMD_EYE_DESIGN.md §2, user ruling): a second,
 * non-default `Stage` is declared alongside the default WindowContainer. The
 * transport-bar toggle opens it (`openStage(id = IMMERSIVE_STAGE_ID,
 * style = StageStyle.Mixed)`) to enter Full Space — the only space state where
 * HMDTrackingProvider and EyeTrackingProvider emit data — and the immersive
 * panel's "Return" closes it (closeStage()) back to Shared Space. Non-default
 * Stages are declared in this DSL (no manifest entry needed; official
 * WelcomeSpace sample pattern) and opened/closed dynamically.
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                QuiltFrameStage()
            }
        }
        // D1 dual-mode: the Shared Space WindowContainer above is the product's
        // main container; this non-default Stage is the on-demand Full Space
        // immersive focus mode (HMD + eye tracking). StageStyle is chosen at
        // open time (StageStyle.Mixed → VST passthrough, HMD_EYE_DESIGN §2).
        Stage(
            id = IMMERSIVE_STAGE_ID,
            immersion = Immersion(default = 100, min = 0, max = 100),
        ) {
            PicoTheme {
                QuiltFrameImmersive()
            }
        }
    }
