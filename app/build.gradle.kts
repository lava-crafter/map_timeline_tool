/*
Copyright 2026 Muchen Jiang (lava-crafter)

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
*/

import java.io.File
import java.io.ByteArrayOutputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.DefaultTask
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.OutputDirectory
import org.w3c.dom.Element
import org.xml.sax.SAXException
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget


data class OssDependencyLicense(
    val group: String,
    val name: String,
    val version: String,
    val licenses: List<Pair<String, String?>>
)

data class OssManualNotice(
    val displayName: String,
    val licenseName: String,
    val licenseUrl: String?,
    val notice: String?
)

fun parsePomLicenses(pomFile: File): List<Pair<String, String?>> {
    return runCatching {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        factory.isXIncludeAware = false
        factory.isExpandEntityReferences = false
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> throw SAXException("External entities are not allowed in POM files") }
        val document = pomFile.inputStream().use { input -> builder.parse(input) }
        val licenseNodes = document.getElementsByTagName("license")
        buildList {
            for (index in 0 until licenseNodes.length) {
                val node = licenseNodes.item(index) as? Element ?: continue
                val name = node.getElementsByTagName("name").item(0)?.textContent?.trim().orEmpty()
                val url = node.getElementsByTagName("url").item(0)?.textContent?.trim().orEmpty()
                if (name.isNotBlank() || url.isNotBlank()) {
                    add(name.ifBlank { "Unknown License" } to url.ifBlank { null })
                }
            }
        }
    }.getOrDefault(emptyList())
}

fun locatePomInGradleCache(gradleUserHome: File, group: String, module: String, version: String): File? {
    val moduleDir = File(gradleUserHome, "caches/modules-2/files-2.1/$group/$module/$version")
    if (!moduleDir.exists()) return null
    return moduleDir.walkTopDown().firstOrNull { file ->
        file.isFile && file.extension == "pom"
    }
}

fun parseManualOssNotices(file: File): List<OssManualNotice> {
    if (!file.exists()) return emptyList()

    return file.readLines(Charsets.UTF_8).mapIndexedNotNull { index, rawLine ->
        val line = rawLine.trim()
        if (line.isBlank() || line.startsWith("#")) {
            return@mapIndexedNotNull null
        }

        val parts = line.split('|', limit = 4).map { it.trim() }
        require(parts.size == 4) {
            "Invalid manual OSS notice format in ${file.path}:${index + 1}. Expected: displayName|licenseName|licenseUrl|notice"
        }

        OssManualNotice(
            displayName = parts[0],
            licenseName = parts[1],
            licenseUrl = parts[2].ifBlank { null },
            notice = parts[3].ifBlank { null }
        )
    }
}

abstract class GenerateOssMenuResourcesTask : DefaultTask() {
    @get:OutputDirectory
    abstract val outputResDir: DirectoryProperty
}

val generateOssMenuResources = tasks.register<GenerateOssMenuResourcesTask>("generateOssMenuResources") {
    outputResDir.set(layout.buildDirectory.dir("generated/oss_menu_resources/res"))
    inputs.files(configurations.getByName("releaseRuntimeClasspath"))
    inputs.file(projectDir.resolve("src/main/oss/manual_notices.csv"))

    doLast {
        val runtimeConfig = configurations.getByName("releaseRuntimeClasspath")
        val modules = runtimeConfig.incoming.resolutionResult.allComponents
            .mapNotNull { component ->
                (component.id as? ModuleComponentIdentifier)?.let { id ->
                    Triple(id.group, id.module, id.version)
                }
            }
            .distinct()
            .sortedWith(compareBy({ it.first }, { it.second }, { it.third }))

        val gradleUserHome = gradle.gradleUserHomeDir
        val dependencies = modules.map { (group, name, version) ->
            val pomFile = locatePomInGradleCache(gradleUserHome, group, name, version)
            val licenses = pomFile?.let(::parsePomLicenses).orEmpty()
            OssDependencyLicense(group = group, name = name, version = version, licenses = licenses)
        }
        val manualNotices = parseManualOssNotices(projectDir.resolve("src/main/oss/manual_notices.csv"))

        val outputDir = outputResDir.get().dir("raw").asFile
        outputDir.mkdirs()
        val licensesFile = File(outputDir, "third_party_licenses")
        val metadataFile = File(outputDir, "third_party_license_metadata")

        val licenseBlob = ByteArrayOutputStream()
        val metadataLines = mutableListOf<String>()
        var offset = 0

        dependencies.forEach { dependency ->
            val id = "${dependency.group}:${dependency.name}:${dependency.version}"
            val entryText = buildString {
                append(id).append('\n')
                if (dependency.licenses.isEmpty()) {
                    append("License information is unavailable in the artifact POM.")
                } else {
                    dependency.licenses.forEach { (licenseName, licenseUrl) ->
                        append(licenseName)
                        if (!licenseUrl.isNullOrBlank()) {
                            append(" - ").append(licenseUrl)
                        }
                        append('\n')
                    }
                }
                append('\n')
            }
            val bytes = entryText.toByteArray(Charsets.UTF_8)
            metadataLines.add("$offset:${bytes.size} $id")
            licenseBlob.write(bytes)
            offset += bytes.size
        }

        manualNotices.forEach { notice ->
            val entryText = buildString {
                append(notice.displayName).append('\n')
                append(notice.licenseName)
                if (!notice.licenseUrl.isNullOrBlank()) {
                    append(" - ").append(notice.licenseUrl)
                }
                append('\n')
                if (!notice.notice.isNullOrBlank()) {
                    append(notice.notice).append('\n')
                }
                append('\n')
            }
            val bytes = entryText.toByteArray(Charsets.UTF_8)
            metadataLines.add("$offset:${bytes.size} ${notice.displayName}")
            licenseBlob.write(bytes)
            offset += bytes.size
        }

        if (dependencies.isEmpty() && manualNotices.isEmpty()) {
            val fallbackText = "No third-party dependency metadata found.\n\n"
            val bytes = fallbackText.toByteArray(Charsets.UTF_8)
            metadataLines.add("0:${bytes.size} Open Source Licenses")
            licenseBlob.write(bytes)
        }

        licensesFile.writeBytes(licenseBlob.toByteArray())
        metadataFile.writeText(metadataLines.joinToString("\n"), Charsets.UTF_8)
    }
}

val signingPropertiesFile = File(System.getProperty("user.home"), ".android/release-signing.properties")
val signingProperties = Properties().apply {
    if (signingPropertiesFile.isFile) {
        signingPropertiesFile.inputStream().use { load(it) }
    }
}

fun signingValue(name: String, envName: String): String? {
    return signingProperties.getProperty(name)
        ?: providers.gradleProperty(name).orNull
        ?: System.getenv(envName)
}

val releaseStoreFile = File(
    signingProperties.getProperty(
        "storeFile",
        File(System.getProperty("user.home"), ".android/my-release-key.jks").absolutePath
    )
)
val releaseStorePassword = signingValue("storePassword", "RELEASE_STORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "RELEASE_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "RELEASE_KEY_PASSWORD")
val releaseSigningReady = releaseStoreFile.isFile &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

plugins {
    id("com.android.application")
    id("com.google.devtools.ksp")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.lavacrafter.maptimelinetool"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.lavacrafter.maptimelinetool"
        minSdk = 24
        targetSdk = 37
        versionCode = 23
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    bundle {
        // The in-app language picker needs every language installed, not only the device's.
        language { enableSplit = false }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        jniLibs {
            keepDebugSymbols += "**/libandroidx.graphics.path.so"
        }
    }

    lint {
        // Track existing findings without hiding new lint regressions in subsequent changes.
        baseline = file("lint-baseline.xml")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            if (releaseSigningReady) {
                signingConfig = signingConfigs.create("release").apply {
                    storeFile = releaseStoreFile
                    storePassword = requireNotNull(releaseStorePassword)
                    keyAlias = requireNotNull(releaseKeyAlias)
                    keyPassword = requireNotNull(releaseKeyPassword)
                }
            }

            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    sourceSets {
        getByName("androidTest") {
            assets.directories.add("schemas")
        }
    }
}

androidComponents {
    onVariants(selector().all()) { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(
            generateOssMenuResources,
            GenerateOssMenuResourcesTask::outputResDir
        )
    }
}

// Play rejects apps that request background location for a feature that works in the foreground. A library could
// merge the permission in unnoticed, so check the final release manifest.
val verifyReleasePermissions = tasks.register("verifyReleasePermissions") {
    val manifests = layout.buildDirectory.dir("intermediates/merged_manifests/release")
    dependsOn("processReleaseManifest")
    inputs.dir(manifests)
    doLast {
        val files = manifests.get().asFile.walkTopDown().filter { it.name == "AndroidManifest.xml" }.toList()
        check(files.isNotEmpty()) { "No merged release manifest found in ${manifests.get().asFile}" }
        files.forEach { file ->
            check("ACCESS_BACKGROUND_LOCATION" !in file.readText()) { "Background location is declared in $file" }
        }
    }
}

// Gradle must not configure release signing for debug/test, but must never emit an unsigned release.
gradle.taskGraph.whenReady {
    if (!releaseSigningReady && allTasks.any { task ->
            task.project == project && task.name in setOf("packageRelease", "signReleaseBundle", "packageReleaseBundle")
        }) {
        error(
            "Release signing is not configured. Create ~/.android/release-signing.properties with storePassword, keyAlias, and keyPassword, or set RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD. The keystore defaults to ~/.android/my-release-key.jks."
        )
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2026.06.00"))

    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("com.google.android.material:material:1.14.0")

    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")

    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("com.google.android.gms:play-services-location:21.4.0")

    implementation("com.google.android.gms:play-services-oss-licenses:17.5.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.06.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // Compose pulls in 3.5.0, which calls a method Android 17 removed.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test:core-ktx:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
