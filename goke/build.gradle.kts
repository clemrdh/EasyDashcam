import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jlleitschuh.gradle.ktlint")
    id("io.gitlab.arturbosch.detekt")
}

val nativeRoot = layout.buildDirectory.dir("native/libs")
val androidAbis = listOf("arm64-v8a", "armeabi-v7a")
val nativeNames = listOf("libgoke.so", "libposters.so")
val jniOutput = layout.buildDirectory.dir("gokeJniLibs")

// Native builds are explicit. Do not fetch a toolchain or FFmpeg during Gradle sync.
val verifyGokeNative by tasks.registering {
    val root = nativeRoot
    val paths = androidAbis.flatMap { abi -> nativeNames.map { name -> "$abi/$name" } }
    doLast {
        val missing = paths.filterNot { root.get().file(it).asFile.isFile }
        check(missing.isEmpty()) {
            "Run bash goke/native/build.sh before assembling Goke. Missing: $missing"
        }
    }
}

val stageGokeNative by tasks.registering(Sync::class) {
    dependsOn(verifyGokeNative)
    from(nativeRoot) {
        androidAbis.forEach { abi -> include("$abi/*.so") }
    }
    into(jniOutput)
}

android {
    namespace = "com.juanm.easydashcam"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.juanm.easydashcam.goke5"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "0.3.0-goke-6"
        ndk { abiFilters.addAll(androidAbis) }
    }

    buildTypes.getByName("debug").isDebuggable = false
    buildFeatures.compose = true
    sourceSets.getByName("main").jniLibs.srcDir(jniOutput)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Match the root app's Kotlin 2.0 workaround and explicit SDK/dependency pins.
        disable += setOf("NullSafeMutableLiveData", "GradleDependency", "OldTargetApi", "ObsoleteSdkInt")
    }
}

tasks.named("preBuild") { dependsOn(stageGokeNative) }

tasks.withType<Test>().configureEach {
    val host = nativeRoot.get().dir("host").asFile
    if (nativeNames.all { host.resolve(it).isFile }) {
        inputs.dir(host)
        systemProperty("java.library.path", host.absolutePath)
        systemProperty("goke.native.test", "true")
        systemProperty("goke.posters.test", "true")
    }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
