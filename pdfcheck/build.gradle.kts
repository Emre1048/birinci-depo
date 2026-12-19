import org.jetbrains.kotlin.gradle.dsl.JvmTarget
plugins { id("org.jetbrains.kotlin.jvm"); application }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDir("../shared-pdf")
}
dependencies {
    implementation(project(":core"))
    implementation("org.apache.pdfbox:pdfbox:2.0.32")
}
application { mainClass.set("tr.emre.gazetem.pdf.CiCheckKt") }
tasks.named<JavaExec>("run") { workingDir = rootProject.projectDir; jvmArgs("-Dfile.encoding=UTF-8") }
