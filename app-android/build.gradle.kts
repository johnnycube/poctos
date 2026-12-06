import com.android.build.api.artifact.SingleArtifact
import io.github.johnnycube.poctos.buildlogic.VerifyReleaseManifest
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.metro)
}

android {
    namespace = "io.github.johnnycube.poctos"
    compileSdk {
        version = release(libs.versions.android.compile.sdk.major.get().toInt()) {
            minorApiLevel = libs.versions.android.compile.sdk.minor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.android.build.tools.get()

    defaultConfig {
        applicationId = "io.github.johnnycube.poctos"
        minSdk = libs.versions.android.min.sdk.get().toInt()
        targetSdk = libs.versions.android.target.sdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
    }

    // AGP otherwise adds the dependency list to the APK signing block, encrypted so that only Google Play can read it.
    // poctos is not distributed through Play, and F-Droid rejects APKs with blobs nobody else can check.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources {
            // Bouncy Castle (TLS 1.3 with Ed25519 for talos-kmp) ships the same licence in each jar: keep one copy.
            pickFirsts += "META-INF/LICENSE.md"
        }
    }

    testOptions {
        // Robolectric tests read the real manifest and the XML resources (network security config, backup rules).
        unitTests.isIncludeAndroidResources = true
    }
}

androidComponents {
    // Release hygiene (security review, finding 24). A debuggable release must not even configure, so the check sits
    // on the finalized DSL; the merged manifest check below catches what libraries or manifest edits add.
    finalizeDsl { extension ->
        val release = extension.buildTypes.getByName("release")
        check(!release.isDebuggable && !release.isJniDebuggable) { "The release build type must not be debuggable." }
    }

    onVariants(selector().withBuildType("release")) { variant ->
        val taskName = "verify${variant.name.replaceFirstChar { it.uppercase() }}Manifest"
        val verify = tasks.register<VerifyReleaseManifest>(taskName) {
            group = "verification"
            description = "Fails if the merged ${variant.name} manifest is debuggable or exports more than the launcher."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            allowedExported.set(setOf("io.github.johnnycube.poctos.app.MainActivity"))
            // Only the system and the shell hold DUMP; the profile installer receiver of androidx uses it.
            allowedGuardPermissions.set(setOf("android.permission.DUMP"))
            report.set(layout.buildDirectory.file("reports/release-manifest/${variant.name}.txt"))
        }
        tasks.matching { it.name == "check" || it.name == "assemble${variant.name.replaceFirstChar { c -> c.uppercase() }}" }
            .configureEach { dependsOn(verify) }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Robolectric's Android framework jars come through Gradle, so gradle/verification-metadata.xml checks them, and the
// tests run Robolectric offline from that directory instead of letting it download from Maven Central.
// One configuration per jar: in a single one, Gradle's conflict resolution would keep only the highest version.
val robolectricAndroidAll = listOf(libs.robolectric.android.all.sdk30, libs.robolectric.android.all.sdk36).map { jar ->
    configurations.detachedConfiguration(dependencies.create("${jar.get().module}:${jar.get().version}")).apply {
        isTransitive = false
    }
}
val robolectricJars = tasks.register<Sync>("robolectricAndroidAll") {
    from(robolectricAndroidAll)
    into(layout.buildDirectory.dir("robolectric/android-all"))
}
tasks.withType<Test>().configureEach {
    val jarDir = robolectricJars.map { it.destinationDir.absolutePath }
    inputs.files(robolectricJars).withPropertyName("robolectricAndroidAll").withNormalizer(ClasspathNormalizer::class)
    systemProperty("robolectric.offline", "true")
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Drobolectric.dependency.dir=${jarDir.get()}") })
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":navigation"))
    implementation(project(":ui-kit"))
    implementation(project(":feature-shell"))
    implementation(project(":feature-clusters"))
    implementation(project(":feature-machines"))
    implementation(project(":data-db"))
    implementation(project(":data-vault"))
    implementation(project(":data-talos"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.savedstate)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)

    // The demo clusters of debug builds are served by the hand-written fakes (src/debug). Release never sees them;
    // build-logic fails any release configuration that reaches domain-testing.
    debugImplementation(project(":domain-testing"))

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(project(":domain-testing"))
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Instrumented tests on an emulator: ./gradlew :app-android:connectedDebugAndroidTest
    androidTestImplementation(kotlin("test"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
