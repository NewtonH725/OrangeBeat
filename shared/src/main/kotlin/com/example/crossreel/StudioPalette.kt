package com.example.crossreel

/**
 * Single Source of Truth per i token cromatici Studio (ARGB hex) condivisi tra Android e Desktop,
 * mantenendo il modulo :shared puro Kotlin senza dipendenze UI.
 */
object StudioPalette {
    const val APP_BACKGROUND = 0xFF0F0E0DL
    const val SURFACE_BASE = 0xFF141312L
    const val SURFACE_DIM = 0xFF141312L
    const val SURFACE_CONTAINER_LOWEST = 0xFF181716L
    const val SURFACE_CONTAINER_LOW = 0xFF1C1B19L
    const val SURFACE_CONTAINER = 0xFF22201EL
    const val SURFACE_CONTAINER_HIGH = 0xFF2C2926L
    const val SURFACE_CONTAINER_HIGHEST = 0xFF373430L

    const val FLAME_ORANGE = 0xFFFC6000L
    const val PRIMARY_CONTAINER = 0xFF3D1600L
    const val ON_PRIMARY_CONTAINER = 0xFFFFDBCCL

    const val WARM_AMBER = 0xFFFFB74DL
    const val SECONDARY_CONTAINER = 0xFF422B00L
    const val ON_SECONDARY_CONTAINER = 0xFFFFDF9EL

    const val TERTIARY_CORAL = 0xFFFF8A65L
    const val OUTLINE = 0xFF8A827AL
    const val OUTLINE_VARIANT = 0xFF3A3633L

    const val TEXT_PRIMARY = 0xFFEBE0D9L
    const val TEXT_SECONDARY = 0xFFC7BFB7L
    const val TEXT_MUTED = 0xFF8A827AL
}
