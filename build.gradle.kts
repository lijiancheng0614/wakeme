// 顶层构建。版本与 PICO Spatial SDK 官方 sample 对齐（AGP 8.8.2 / Kotlin 2.0.0 / BOM 6.3.4）
plugins {
    kotlin("jvm") version "2.0.0" apply false
    kotlin("android") version "2.0.0" apply false
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.0" apply false
}