import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The credential vault and the database key on Android: AndroidKeyStore keys (StrongBox, else TEE, never software),
// BiometricPrompt with a CryptoObject, client certificate keys as non-exportable Keystore keys. Android only; other
// platforms get their own vault when their shells start.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

kotlin {
    android {
        namespace = "io.github.johnnycube.poctos.data.vault"
        compileSdk {
            version = release(libs.versions.android.compile.sdk.major.get().toInt()) {
                minorApiLevel = libs.versions.android.compile.sdk.minor.get().toInt()
            }
        }
        buildToolsVersion = libs.versions.android.build.tools.get()
        minSdk = libs.versions.android.min.sdk.get().toInt()
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        // File format, AEAD binding, key import and the vault's state machine run on the JVM with software keys.
        withHostTestBuilder {}
        // The Keystore itself only exists on a device: run with :data-vault:connectedAndroidDeviceTest.
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    sourceSets {
        androidMain.dependencies {
            implementation(project(":domain"))
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.androidx.biometric)
            implementation(libs.androidx.fragment)
        }
        getByName("androidHostTest").dependencies {
            implementation(project(":domain-testing"))
            implementation(kotlin("test"))
            implementation(libs.junit4)
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(kotlin("test"))
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.ext.junit)
            implementation(libs.androidx.test.core)
            implementation(libs.androidx.test.uiautomator)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
