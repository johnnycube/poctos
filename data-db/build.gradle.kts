import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The SQLDelight store: schema, queries and the adapters behind the app-scoped persistence ports. Android opens the
// database through SQLCipher (docs/decisions/0003); the JVM target uses the sqlite driver for tests and later desktop.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.sqldelight)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    android {
        namespace = "io.github.johnnycube.poctos.data.db"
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
        // Instrumented tests prove what only a device can: the SQLCipher file is unreadable without the key and lives
        // in noBackupFilesDir. Run with :data-db:connectedAndroidDeviceTest; `build` does not need a device.
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(project(":domain"))
            api(libs.sqldelight.runtime)
            implementation(libs.sqldelight.coroutines)
        }
        commonTest.dependencies {
            implementation(project(":domain-testing"))
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.turbine)
        }
        jvmMain.dependencies {
            implementation(libs.sqldelight.driver.jvm)
        }
        androidMain.dependencies {
            implementation(libs.sqldelight.driver.android)
            implementation(libs.sqlcipher.android)
            implementation(libs.androidx.sqlite)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(kotlin("test"))
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.ext.junit)
            implementation(libs.androidx.test.core)
            implementation(libs.kotlinx.coroutines.test)
        }
        iosMain.dependencies {
            implementation(libs.sqldelight.driver.native)
        }
    }
}

sqldelight {
    databases {
        create("PoctosDatabase") {
            packageName.set("io.github.johnnycube.poctos.data.db")
            // Upsert (INSERT ... ON CONFLICT DO UPDATE) needs SQLite 3.24. Android always runs the SQLite bundled
            // with SQLCipher, iOS 14 ships 3.32, the JVM driver bundles a current SQLite.
            dialect(libs.sqldelight.sqlite.dialect)
            // Every schema change ships as a migration file. `check` applies the migrations to
            // each committed schema snapshot and compares the result with the current schema.
            // After a schema change, add the next .sqm migration and run
            // generateCommonMainPoctosDatabaseSchema to commit the new snapshot.
            schemaOutputDirectory.set(layout.projectDirectory.dir("src/commonMain/sqldelight/databases"))
            verifyMigrations.set(true)
        }
    }
}
