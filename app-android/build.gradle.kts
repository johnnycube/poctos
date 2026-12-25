import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.HostTestBuilder
import io.github.johnnycube.poctos.buildlogic.ApkLicences
import io.github.johnnycube.poctos.buildlogic.LicenceAssets
import io.github.johnnycube.poctos.buildlogic.Licences
import io.github.johnnycube.poctos.buildlogic.PlayBundle
import io.github.johnnycube.poctos.buildlogic.ReleaseSigning
import io.github.johnnycube.poctos.buildlogic.Sbom
import io.github.johnnycube.poctos.buildlogic.VerifyApkLicences
import io.github.johnnycube.poctos.buildlogic.VerifyBundleIsRelease
import io.github.johnnycube.poctos.buildlogic.VerifyLicenceIndex
import io.github.johnnycube.poctos.buildlogic.VerifyReleaseManifest
import io.github.johnnycube.poctos.buildlogic.VerifySameCode
import io.github.johnnycube.poctos.buildlogic.VerifySbom
import io.github.johnnycube.poctos.buildlogic.WriteSbom
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.metro)
}

// Signing, see docs/RELEASING.md. Two tasks sign, each with a key of its own: releaseApk the APK with the release key, playBundle
// the bundle for Google Play with the upload key. Only an invocation that names one of them reads its key, from outside the
// repository: POCTOS_RELEASE_KEYSTORE or POCTOS_PLAY_UPLOAD_KEYSTORE names it, as a Gradle property or an environment variable.
// build, check, assembleRelease and bundleRelease build unsigned files and read no key file, with or without a keystore on the
// machine. Without its key each of the two tasks refuses to run.
val signing = ReleaseSigning.resolve(
    taskNames = gradle.startParameter.taskNames,
    setting = { name -> providers.gradleProperty(name).orElse(providers.environmentVariable(name)).orNull },
    injected = providers.gradlePropertiesPrefixedBy(ReleaseSigning.INJECTED_SIGNING).get().keys,
    userHome = File(System.getProperty("user.home")),
    baseDir = rootDir,
)
// The upload key is not among AGP's keys: AGP would sign the APK with it too.
val releaseKey = (signing as? ReleaseSigning.Key)?.takeIf { it.use == ReleaseSigning.Use.RELEASE }
val uploadKey = (signing as? ReleaseSigning.Key)?.takeIf { it.use == ReleaseSigning.Use.PLAY_UPLOAD }

// What must not be signed stops here, before the first task: the command line can name releaseApk without running it
// (`help --task releaseApk`), and AGP would sign a bundle with the release key too.
gradle.taskGraph.whenReady {
    ReleaseSigning.refusal(signing, allTasks.map { it.path }, project.path)?.let { throw GradleException(it) }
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
        versionCode = 13
        versionName = "1.0.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (releaseKey != null) {
            create("release") {
                storeFile = releaseKey.keystore
                storeType = "pkcs12"
                // One password for store and key (docs/RELEASING.md).
                storePassword = releaseKey.password
                keyAlias = releaseKey.alias
                keyPassword = releaseKey.password
                // Android 11 (minSdk 30) verifies APK Signature Scheme v3, so the JAR signature (v1) would add nothing.
                // v2 stays for tools that read only v2; v3 carries the certificate lineage for a future key rotation.
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = false
            }
        }
    }

    buildTypes {
        release {
            if (releaseKey != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // AGP otherwise writes the commit into META-INF/version-control-info.textproto, or an error when it finds no
            // .git folder, as in a git worktree or a source archive: the same source gave two APKs (docs/RELEASING.md,
            // "Reproduce a release"). The release's tag names the commit.
            vcsInfo.include = false
        }
        // The release build on an emulator (docs/RELEASING.md, "The minified check"): the same code, R8 run and rules as
        // release, but an app of its own that is debuggable when installed, so the vault accepts the emulator's software
        // Keystore. The build type itself is not debuggable: for a debuggable one R8 runs without its optimizations, and
        // the check would prove a different app. The flag comes from src/minified/AndroidManifest.xml instead, and
        // verifyMinifiedIsRelease compares the two APKs file by file. Never signed with the release key.
        create("minified") {
            initWith(getByName("release"))
            applicationIdSuffix = ".minified"
            versionNameSuffix = "-minified"
            // "this." keeps the line: F-Droid's build server deletes every line that starts with "signingConfig =" before it
            // builds (fdroidserver's remove_signing_keys), and without it the check below stops the build.
            this.signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    // The minified build is the release code: it compiles src/release, not a copy of it.
    sourceSets.getByName("minified").kotlin.directories += "src/release/kotlin"

    buildFeatures {
        compose = true
    }

    // AGP otherwise adds the dependency list to the APK signing block and to the bundle, encrypted so that only Google Play can
    // read it. F-Droid rejects APKs with blobs nobody else can check, and the SBOM says the same in the open.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources {
            // Bouncy Castle (TLS 1.3 with Ed25519 for talos-kmp) ships the same licence in each jar: keep one copy.
            pickFirsts += "META-INF/LICENSE.md"
            // The jars of talos-kmp-protocol carry the MPL text for the Talos protocol definitions. The licences screen ships
            // it already as MPL-2.0.txt, and the APK stays the one a checkout of the library gives. Their LICENSE and NOTICE
            // are left out by default; the screen has both.
            excludes += "META-INF/LICENSE-MPL-2.0"
        }
    }

    testOptions {
        // Robolectric tests read the real manifest and the XML resources (network security config, backup rules).
        unitTests.isIncludeAndroidResources = true
    }
}

androidComponents {
    // Release hygiene. A debuggable release must not even configure, so the check sits
    // on the finalized DSL; the merged manifest check below catches what libraries or manifest edits add.
    finalizeDsl { extension ->
        val release = extension.buildTypes.getByName("release")
        check(!release.isDebuggable && !release.isJniDebuggable) { "The release build type must not be debuggable." }
        // The minified check build may be installed beside a release and must never pass for one or update one.
        val minified = extension.buildTypes.getByName("minified")
        check(minified.applicationIdSuffix == ".minified" && minified.signingConfig?.name == "debug") {
            "The minified build type must keep its own application id and the debug signature."
        }
        check(!minified.isDebuggable && minified.isMinifyEnabled && minified.isShrinkResources) {
            "The minified build type must be built like release: R8 leaves its optimizations out of a debuggable build type."
        }
    }

    // The licence texts travel in every APK: ui-kit/licenses (fonts and glyph sets) and app-android/licenses
    // (libraries, the Talos protocol definitions and the index of the licence screen), unchanged, as the assets under
    // licenses/, where the in-app screen shows them. The repository keeps the one source.
    val licenceSource = files(ApkLicences.SOURCES.map { rootProject.layout.projectDirectory.dir(it) })
    onVariants { variant ->
        val copy = tasks.register<LicenceAssets>("${variant.name}LicenceAssets") { licences.from(licenceSource) }
        variant.sources.assets?.addGeneratedSourceDirectory(copy, LicenceAssets::outputDir)
    }
    // The release APK and the index are checked in `check`, so `./gradlew build` fails when a text is missing or changed
    // or a library ships without its licence; releaseApk depends on both checks, whatever else the invocation names.
    onVariants(selector().withBuildType("release")) { variant ->
        val verify = tasks.register<VerifyApkLicences>("verifyReleaseLicences") {
            group = "verification"
            description = "Fails unless the release APK holds every text of the licence folders, unchanged, under assets/licenses/."
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            licences.from(licenceSource)
            report.set(layout.buildDirectory.file("reports/release-licences.txt"))
        }
        // What a build file names by its path, `files("x.jar")`, in the app or in any module: none may ship.
        val namelessFiles = variant.runtimeConfiguration.incoming
            .artifactView { componentFilter { it !is ModuleComponentIdentifier && it !is ProjectComponentIdentifier } }
            .artifacts.resolvedArtifacts.map { Sbom.nameless(it) }
        // The screen lists what the index says, so the index is held against what the release APK is built from.
        val index = tasks.register<VerifyLicenceIndex>("verifyLicenceIndex") {
            group = "verification"
            description = "Fails unless every library of the release runtime classpath has its licence in the index of the licence screen."
            licences.from(licenceSource)
            // The root NOTICE, which the index copies unchanged.
            appNotice.set(rootProject.layout.projectDirectory.file("NOTICE"))
            // The NOTICE that talos-kmp's jars carry, which the index copies unchanged.
            libraryJars.from(
                variant.runtimeConfiguration.incoming.artifactView {
                    componentFilter {
                        it is ModuleComponentIdentifier && it.group == "io.github.johnnycube" && it.module == "talos-kmp-client-jvm"
                    }
                }.files,
            )
            // A checkout of talos-kmp (taloskmp.local) gives other module names and jars without the NOTICE: then those two
            // checks of its entry are left out, and every other one runs.
            libraryFromCheckout.set(providers.gradleProperty("taloskmp.local").isPresent)
            // The module's group and name: an included build such as a checkout of the library appears as it does from Maven. The
            // root build's own projects are not libraries.
            val resolution = variant.runtimeConfiguration.incoming.resolutionResult
            modules.set(
                resolution.rootComponent.map {
                    resolution.allComponents
                        .filter { component ->
                            val id = component.id
                            !(id is ProjectComponentIdentifier && id.build.buildPath == ":")
                        }
                        .mapNotNull { component -> component.moduleVersion?.let { "${it.group}:${it.name}" } }
                        .toSortedSet()
                },
            )
            pomLicences.set(
                resolution.rootComponent.map {
                    Licences.ofPoms(project, resolution.allComponents.map { it.id }.filterIsInstance<ModuleComponentIdentifier>())
                },
            )
            nameless.set(namelessFiles)
            report.set(layout.buildDirectory.file("reports/licence-index.txt"))
        }
        // What the release APK is built from, for its GitHub release and the vulnerability scan (docs/RELEASING.md, "The SBOM").
        val classpath = variant.runtimeConfiguration.incoming
        // Only what comes from a repository has a file to take the sum of; a checkout of talos-kmp (taloskmp.local) has none.
        val files = classpath.artifactView { componentFilter { it is ModuleComponentIdentifier } }.artifacts.resolvedArtifacts
        val shipped = classpath.resolutionResult.rootComponent.zip(files) { root, artifacts -> Sbom.libraries(root, artifacts) }
        tasks.register<WriteSbom>("writeSbom") {
            group = "publishing"
            description = "Lists what the release APK is built from, as CycloneDX."
            versionName.set(variant.outputs.single().versionName)
            libraries.set(shipped)
            nameless.set(namelessFiles)
            direct.set(classpath.resolutionResult.rootComponent.map { Sbom.direct(it) })
            licences.from(licenceSource)
            sbom.set(layout.buildDirectory.file("outputs/sbom/poctos-${android.defaultConfig.versionName}.cdx.json"))
        }
        val verifySbom = tasks.register<VerifySbom>("verifySbom") {
            group = "verification"
            description = "Fails unless the list of writeSbom has every library that the release APK names, in its version."
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            libraries.set(shipped)
            report.set(layout.buildDirectory.file("reports/sbom.txt"))
        }
        tasks.matching { it.name == "check" }.configureEach { dependsOn(verify, index, verifySbom) }
    }

    // The tests of src/test already run against debug and release; the minified build is the release code.
    beforeVariants(selector().withBuildType("minified")) { variant -> variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.enable = false }

    // The minified check on an emulator proves the release build only while both hold the same code.
    val verifyMinified = tasks.register<VerifySameCode>("verifyMinifiedIsRelease") {
        group = "verification"
        description = "Fails unless the minified APK holds the files of the release APK: dex, libraries, resources, assets."
        // The manifest and the resource table are not compared: their sources are checked instead, what src/minified
        // adds and that src/release holds only the Kotlin the minified build compiles too.
        minifiedSources.set(layout.projectDirectory.dir("src/minified"))
        releaseSources.set(layout.projectDirectory.dir("src/release"))
        report.set(layout.buildDirectory.file("reports/minified-is-release.txt"))
    }
    onVariants(selector().withBuildType("release")) { variant ->
        verifyMinified.configure { releaseApk.set(variant.artifacts.get(SingleArtifact.APK)) }
    }
    onVariants(selector().withBuildType("minified")) { variant ->
        verifyMinified.configure { minifiedApk.set(variant.artifacts.get(SingleArtifact.APK)) }
    }
    // No minified APK is assembled without the comparison: what goes onto the emulator is the checked one.
    tasks.matching { it.name == "check" || it.name == "assembleMinified" }.configureEach { dependsOn(verifyMinified) }

    onVariants(selector().withBuildType("release")) { variant ->
        val taskName = "verify${variant.name.replaceFirstChar { it.uppercase() }}Manifest"
        val verify = tasks.register<VerifyReleaseManifest>(taskName) {
            group = "verification"
            description =
                "Fails if the merged ${variant.name} manifest is debuggable, exports more than the launcher or sees more than pock8s."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            allowedExported.set(setOf("io.github.johnnycube.poctos.app.MainActivity"))
            // Only the system and the shell hold DUMP; the profile installer receiver of androidx uses it.
            allowedGuardPermissions.set(setOf("android.permission.DUMP"))
            // pock8s, for "Open in pock8s"; no other app can be seen.
            allowedQueries.set(setOf("io.github.johnnycube.pock8s"))
            report.set(layout.buildDirectory.file("reports/release-manifest/${variant.name}.txt"))
        }
        tasks.matching { it.name == "check" || it.name == "assemble${variant.name.replaceFirstChar { c -> c.uppercase() }}" }
            .configureEach { dependsOn(verify) }
    }

    // The bundle for Google Play. Google builds its APKs from it, so what was tested as the release APK has to be in it.
    onVariants(selector().withBuildType("release")) { variant ->
        val unsigned = variant.artifacts.get(SingleArtifact.BUNDLE)
        tasks.register<VerifyBundleIsRelease>("verifyBundleIsRelease") {
            group = "verification"
            description = "Fails unless the release bundle holds the files of the release APK: dex, libraries, assets."
            releaseApk.set(variant.artifacts.get(SingleArtifact.APK))
            bundle.set(unsigned)
            report.set(layout.buildDirectory.file("reports/bundle-is-release.txt"))
        }
        tasks.register<PlayBundle>("playBundle") {
            group = "build"
            description = "Signs the release bundle for Google Play with the upload key, into build/outputs/play."
            // The checks of releaseApk, on the unsigned APK of the same code, and that the bundle holds that code.
            dependsOn("verifyReleaseManifest", "verifyReleaseLicences", "verifyLicenceIndex", "verifySbom", "verifyBundleIsRelease")
            unsignedBundle.set(unsigned)
            fileName.set("poctos-${android.defaultConfig.versionName}.aab")
            key.set(uploadKey)
            outputDir.set(layout.buildDirectory.dir("outputs/play"))
        }
    }

    // Signing settings that are present but broken fail the release packaging with the reason instead of producing an
    // unsigned APK; every other task, `./gradlew build` on a machine without settings included, is unaffected.
    val signingProblem = (signing as? ReleaseSigning.Misconfigured)?.problem
    val checkSigning = tasks.register("checkReleaseSigning") {
        group = "verification"
        description = "Fails if releaseApk was asked for and the signing settings cannot sign (docs/RELEASING.md)."
        doLast { if (signingProblem != null) throw GradleException("$signingProblem See docs/RELEASING.md.") }
    }
    tasks.matching { it.name == "packageRelease" }.configureEach { dependsOn(checkSigning) }

    onVariants(selector().withBuildType("release")) { variant ->
        val apkName = "poctos-${android.defaultConfig.versionName}.apk"
        val unsignedReason = (signing as? ReleaseSigning.Unsigned)?.reason ?: signingProblem
        val outputDir = layout.buildDirectory.dir("outputs/release")
        // A task of its own, so that it fails before anything is copied: the unsigned APK is excluded below, and the Sync
        // would leave the list of what the app is built from alone.
        val requireKey = tasks.register("requireReleaseKey") {
            group = "verification"
            description = "Fails unless the release key signs the release APK (docs/RELEASING.md)."
            doLast {
                if (unsignedReason != null) {
                    throw GradleException("releaseApk needs the release key. $unsignedReason See docs/RELEASING.md.")
                }
            }
        }
        // The files attached to the GitHub Release, in app-android/build/outputs/release: poctos-<version>.apk, its SHA-256 in
        // sha256sum format and the list of what it is built from.
        tasks.register<Sync>("releaseApk") {
            group = "build"
            description = "Copies the signed release APK to build/outputs/release/$apkName with its SHA-256 and its SBOM."
            // What is published has passed the manifest and licence checks, also when nothing else of the invocation asks
            // for them.
            dependsOn(requireKey, "verify${variant.name.replaceFirstChar { it.uppercase() }}Manifest")
            dependsOn("verifyReleaseLicences", "verifyLicenceIndex", "verifySbom")
            from(variant.artifacts.get(SingleArtifact.APK)) {
                include("*.apk")
                // An unsigned build of the same variant may have left its APK in the directory.
                exclude("*-unsigned.apk")
                rename { apkName }
            }
            from(tasks.named("writeSbom"))
            into(outputDir)
            doLast {
                val apk = outputDir.get().file(apkName).asFile
                val digest = MessageDigest.getInstance("SHA-256").digest(apk.readBytes()).joinToString("") { "%02x".format(it) }
                outputDir.get().file("$apkName.sha256").asFile.writeText("$digest  $apkName\n")
            }
        }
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
    implementation(project(":feature-logs"))
    implementation(project(":data-db"))
    implementation(project(":data-vault"))
    implementation(project(":data-talos"))
    implementation(project(":data-talos-writes"))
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
    // The QR scanner: CameraX for the picture and the frames, ZXing to decode them on the device.
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)
    // CameraX's API has Guava's ListenableFuture, and the version it asks for has a known fault (GHSA-xxph-c9ww-hj94).
    constraints { implementation(libs.guava.android) }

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
