import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val vaultDir = layout.buildDirectory.dir("generated/vault-assets").get().asFile
val packAudio by tasks.registering {
    val source = file("src/main/assets")
    inputs.dir(source)
    outputs.dir(vaultDir)
    doLast {
        vaultDir.deleteRecursively()
        val sha = { b: ByteArray -> MessageDigest.getInstance("SHA-256").digest(b) }
        val key = SecretKeySpec(sha("Swift Clock: A Brothers: audio vault v1".toByteArray()), "AES")
        val random = SecureRandom()
        source.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(source).invariantSeparatorsPath
            if (f.extension.lowercase() in setOf("mp3", "m4a", "ogg", "wav")) {
                val out = File(vaultDir, "vault/" + sha(rel.toByteArray()).joinToString("") { "%02x".format(it) })
                out.parentFile.mkdirs()
                val nonce = ByteArray(12).also { random.nextBytes(it) }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
                cipher.updateAAD(rel.toByteArray())
                out.writeBytes(nonce + cipher.doFinal(f.readBytes()))
            } else {
                val out = File(vaultDir, rel)
                out.parentFile.mkdirs()
                f.copyTo(out, overwrite = true)
            }
        }
    }
}
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Assets")) dependsOn(packAudio)
}
val keyFile = rootProject.file("signing/talking-clock-signing.p12")
val keyPass = rootProject.file("signing/keystore-password.txt").readText().trim()
android {
    namespace = "com.abrothers.swiftclock"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.abrothers.swiftclock"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    sourceSets.getByName("main").assets.setSrcDirs(listOf(vaultDir))
    signingConfigs {
        create("release") {
            storeFile = keyFile
            storePassword = keyPass
            keyAlias = "talkingclock"
            keyPassword = keyPass
            storeType = "pkcs12"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles("proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    lint { checkReleaseBuilds = false }
    packaging { resources { excludes += listOf("/META-INF/*.version", "/kotlin/**", "/DebugProbesKt.bin", "/kotlin-tooling-metadata.json") } }
    applicationVariants.all {
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName = "Swift-Clock.apk"
        }
    }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
dependencies { coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4") }
