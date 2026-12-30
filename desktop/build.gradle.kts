import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

plugins {
    kotlin("jvm") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("org.jetbrains.compose") version "1.9.3"
}

// Same secrets as the Android build (TG_API_ID / TG_API_HASH). Without them the app asks on first launch.
val tgApiId = System.getenv("TG_API_ID")?.trim()?.toIntOrNull() ?: 0
val tgApiHash = System.getenv("TG_API_HASH")?.trim() ?: ""
val buildNumber = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
val appVersion = "1.0.$buildNumber"

// JavaFX is used only for audio playback (MP3 / AAC / M4A / WAV).
val fxPlatform = System.getProperty("os.name").lowercase().let {
    when {
        "win" in it -> "win"
        "mac" in it -> "mac"
        else -> "linux"
    }
}
val fxVersion = "21.0.5"

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.json:json:20240303")
    // QR code for logging in by scanning it with the phone, like Telegram Desktop.
    implementation("com.google.zxing:core:3.5.3")
    // Media keys and global shortcuts while the window is minimized.
    implementation("com.github.kwhat:jnativehook:2.2.2")
    for (m in listOf("base", "graphics", "media")) {
        implementation("org.openjfx:javafx-$m:$fxVersion:$fxPlatform")
    }
}


// BuildInfo.kt with the version and Telegram keys, like BuildConfig on Android.
val genDir = layout.buildDirectory.dir("generated/buildinfo")
val genBuildInfo by tasks.registering {
    val id = tgApiId
    val hash = tgApiHash
    val version = appVersion
    inputs.property("id", id)
    inputs.property("hash", hash)
    inputs.property("version", version)
    outputs.dir(genDir)
    doLast {
        val f = genDir.get().file("com/flabuis/tgmusic/desktop/BuildInfo.kt").asFile
        f.parentFile.mkdirs()
        f.writeText(
            """
            package com.flabuis.tgmusic.desktop

            object BuildInfo {
                const val VERSION = "$version"
                const val TG_API_ID = $id
                const val TG_API_HASH = "$hash"
            }
            """.trimIndent()
        )
    }
}
// TdApi.java / Client.java (src/main/java) come from the same TDLib build as the Android app; CI copies them.
kotlin {
    sourceSets.main { kotlin.srcDir(genDir) }
}
tasks.named("compileKotlin") { dependsOn(genBuildInfo) }

compose.desktop {
    application {
        mainClass = "com.flabuis.tgmusic.desktop.MainKt"
        // Small heap: the app has to run on a 4 GB laptop next to a browser.
        jvmArgs += listOf("-Xmx384m", "-XX:+UseSerialGC", "-Dfile.encoding=UTF-8")
        // Windows7.kt asks Java whether Aero is on; that class is internal.
        jvmArgs += "--add-exports=java.desktop/sun.awt=ALL-UNNAMED"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "TgMusic"
            packageVersion = appVersion
            description = "Музыка из твоих Telegram-групп"
            vendor = "Flabuis"
            // tdjni.dll (CI puts it in resources/windows).
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            modules("java.desktop", "java.logging", "java.prefs", "java.net.http", "jdk.unsupported", "jdk.crypto.ec", "java.naming")
            windows {
                menu = true
                shortcut = true
                dirChooser = true
                perUserInstall = true
                menuGroup = "TgMusic"
                upgradeUuid = "6f1d1f4e-6b8a-4c55-9a0e-2b7c1c3f9d21"
            }
        }
    }
}

// Windows 7 may not have the C++ runtime at all, and DLLs are looked up next to TgMusic.exe first.
// Java brings that runtime along in runtime/bin, so a copy beside the exe is enough for every DLL.
tasks.withType<AbstractJPackageTask>().configureEach {
    if (name == "createDistributable") doLast {
        val app = destinationDir.get().asFile.resolve("TgMusic")
        val runtime = Regex("(api-ms-win-.*|ucrtbase|vcruntime140.*|msvcp140.*)\\.dll")
        app.resolve("runtime/bin").listFiles { f -> runtime.matches(f.name) }.orEmpty()
            .forEach { it.copyTo(app.resolve(it.name), overwrite = true) }
    }
    // The installer packs exactly that folder instead of putting together its own.
    if (name == "packageMsi") {
        val image = tasks.named<AbstractJPackageTask>("createDistributable")
        dependsOn(image)
        appImage.set(image.flatMap { it.destinationDir.dir("TgMusic") })
    }
}
