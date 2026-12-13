import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    application
}

// 产物压到 Java 11，Android 才吃得下；不锁 toolchain，跟着本机 JDK 走
java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    testImplementation(kotlin("test"))
}

application {
    mainClass.set("com.wakeme.preview.RenderKt")
}

tasks.test {
    useJUnitPlatform()
    testLogging { showStandardStreams = true }
}

// 离线预览：不戴头显也能看"房间被点名"前后长什么样
tasks.register<JavaExec>("preview") {
    group = "verification"
    description = "把合成房间渲染成 PNG：灰房间 / 点名中 / 苏醒后"
    mainClass.set("com.wakeme.preview.RenderKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = projectDir
}