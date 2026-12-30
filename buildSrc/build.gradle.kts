plugins {
    `kotlin-dsl`
}

gradlePlugin {
    plugins {
        register("tlgen") {
            id = "org.telegram.tlgen"
            implementationClass = "org.telegram.tlgen.TlgenPlugin"
        }
        register("tlMethods") {
            id = "org.telegram.tl-methods"
            implementationClass = "org.telegram.tlgen.TlMethodsPlugin"
        }
        register("lottiePreParser") {
            id = "org.telegram.lottie-meta"
            implementationClass = "org.telegram.lottie.LottieMetaPlugin"
        }
    }
}

repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
}

dependencies {
    implementation(gradleApi())
    implementation("com.squareup.moshi:moshi:1.15.0")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.0")
    implementation("com.github.javaparser:javaparser-core:3.25.4")
    implementation("com.android.tools.build:gradle:9.5.2")
    implementation("com.google.code.gson:gson:2.14.0")
}

// Dev entry point for the TL code generator, runs without configuring the Android build:
// ./gradlew -p buildSrc tlgenDev -PtlgenArgs="analyze"
tasks.register<JavaExec>("tlgenDev") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.telegram.tlgen.TlgenCliKt")
    workingDir = rootDir.parentFile
    args = (project.findProperty("tlgenArgs") as String? ?: "").split(" ").filter { it.isNotBlank() }
    maxHeapSize = "4g"
}
