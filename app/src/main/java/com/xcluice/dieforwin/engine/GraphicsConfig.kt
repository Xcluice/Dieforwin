package com.xcluice.dieforwin.engine

/** Quality presets for the Settings > Performance page. AUTO picks one from the device's memory and cores. */
enum class GfxPreset(val label: String) {
    AUTO("AUTO"), LOW("BATTERY"), BALANCED("BALANCED"), HIGH("HIGH")
}

/** Live graphics options read by the renderer (GL thread) and edited from Settings (UI thread). */
class GraphicsConfig {
    @Volatile var preset: GfxPreset = GfxPreset.AUTO
    @Volatile var shadows = true
    @Volatile var bloom = true
    /** Enables 3D skeletal/weapon/camera/UI animations; disabled in Battery mode (auto on Android 8.0/8.1 Oreo). */
    @Volatile var animations = true
    /** Fraction of the screen resolution the 3D scene is drawn at (the HUD always stays sharp). */
    @Volatile var resolution = 1.0f
    /** Frames per second limit, 0 = unlimited. */
    @Volatile var fpsCap = 60

    /** Applies a preset's values; AUTO resolves to a concrete preset first. */
    fun apply(p: GfxPreset, autoChoice: GfxPreset) {
        preset = p
        when (if (p == GfxPreset.AUTO) autoChoice else p) {
            GfxPreset.LOW -> { shadows = false; bloom = false; animations = false; resolution = 0.5f; fpsCap = 30 }
            GfxPreset.BALANCED -> { shadows = true; bloom = false; animations = true; resolution = 0.8f; fpsCap = 60 }
            else -> { shadows = true; bloom = true; animations = true; resolution = 1.0f; fpsCap = 60 }
        }
    }

    companion object {
        val RESOLUTIONS = floatArrayOf(0.5f, 0.6f, 0.75f, 0.9f, 1.0f)
        val FPS_CAPS = intArrayOf(30, 45, 60, 90, 0)

        /** Chooses a preset from RAM class (MB), core count and the system's own low-RAM flag. */
        fun autoPreset(lowRam: Boolean, memoryClassMb: Int, cores: Int, sdkInt: Int = 30): GfxPreset = when {
            lowRam || memoryClassMb <= 128 || cores <= 4 || sdkInt in 1..27 -> GfxPreset.LOW
            memoryClassMb <= 256 || cores <= 6 -> GfxPreset.BALANCED
            else -> GfxPreset.HIGH
        }

        fun nextResolution(cur: Float): Float {
            val i = RESOLUTIONS.indexOfFirst { kotlin.math.abs(it - cur) < 0.01f }
            return RESOLUTIONS[(i + 1).mod(RESOLUTIONS.size)]
        }

        fun nextFpsCap(cur: Int): Int {
            val i = FPS_CAPS.indexOf(cur)
            return FPS_CAPS[(i + 1).mod(FPS_CAPS.size)]
        }
    }
}
