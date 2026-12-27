import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDir("../shared-pdf")
}
sourceSets["main"].resources.srcDir("../fonts")

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.apache.pdfbox:pdfbox:2.0.32")
    implementation("org.xerial:sqlite-jdbc:3.46.1.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
}

val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

compose.desktop {
    application {
        mainClass = "tr.emre.gazetem.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx1g")
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi)
            packageName = "Benim Gazetem"
            packageVersion = "1.0.$run"
            description = "Yapay zekâsız kişisel dijital gazete"
            vendor = "Emre"
            modules("java.sql", "java.naming", "jdk.crypto.ec", "java.desktop", "jdk.localedata", "jdk.charsets", "jdk.unsupported")
            macOS { bundleID = "tr.emre.gazetem"; dockName = "Benim Gazetem" }
            windows {
                menuGroup = "Benim Gazetem"; shortcut = true; menu = true; perUserInstall = true
                upgradeUuid = "6f1c2a3e-8b0d-4e5a-9f7c-2d4b1a6e9c30"
            }
        }
    }
}
