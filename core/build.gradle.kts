import org.jetbrains.kotlin.gradle.dsl.JvmTarget
plugins { id("java-library"); id("org.jetbrains.kotlin.jvm") }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
dependencies { api("org.jsoup:jsoup:1.17.2") }
