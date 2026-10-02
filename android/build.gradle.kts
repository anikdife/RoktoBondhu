// Top-level build file. Versions pinned here are what I'm confident are
// stable and compatible with each other as of my knowledge cutoff -- by
// the time you build this, Android Studio will likely offer an upgrade
// via its Gradle/AGP upgrade assistant. Take it; there's no reason to
// stay pinned to these once newer stable versions exist.
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.23" apply false
    id("com.google.gms.google-services") version "4.4.1" apply false
}
