plugins {
    id("com.android.application") version "9.4.1" apply false
    id("org.jetbrains.kotlin.jvm") version "2.2.10" apply false
    id("ru.vyarus.animalsniffer") version "2.0.1" apply false
    id("org.jetbrains.kotlin.android") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("app.cash.paparazzi") version "2.0.0-alpha05.1" apply false
    id("com.android.library") version "9.4.1" apply false
    id("org.jetbrains.kotlin.multiplatform") version "2.2.10" apply false
    id("org.jetbrains.compose") version "1.7.3" apply false
}

// PROBE ONLY (probe/hillshade-edges), never for main: the same app with the newer MapLibre
subprojects { configurations.all { resolutionStrategy.force("org.maplibre.gl:android-sdk-opengl:13.8.1") } }
