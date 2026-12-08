import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/**
 * Signature release.
 * Les secrets ne sont jamais versionnés : ils vivent dans
 * ~/.secrets/armoire-keystore.properties (chmod 600), ou dans des variables
 * d'environnement. Si rien n'est trouvé, la release reste non signée (build
 * de secours) au lieu de casser.
 */
fun keystoreProperties(): Properties? {
    val candidates = listOf(
        File(System.getProperty("user.home"), ".secrets/armoire-keystore.properties"),
        File("/root/.secrets/armoire-keystore.properties"),
    )
    val file = candidates.firstOrNull { it.exists() } ?: return null
    return Properties().apply { file.inputStream().use { load(it) } }
}

fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

val ksProps = keystoreProperties()

android {
    namespace = "com.fabrice.armoire"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fabrice.armoire"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "2.7.0"
        // Le modèle OCR ML Kit pèse 11 Mo par architecture. On ne livre que arm64-v8a,
        // qui couvre tous les téléphones Android récents (2018+).
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    if (ksProps != null) {
        val storePath = env("ARMOIRE_KEYSTORE") ?: ksProps.getProperty("storeFile")
        val storeFileValue = storePath?.let { File(it) }
        if (storeFileValue != null && storeFileValue.exists()) {
            signingConfigs {
                create("release") {
                    storeFile = storeFileValue
                    storePassword = env("ARMOIRE_STORE_PASSWORD")
                        ?: ksProps.getProperty("storePassword")
                    keyAlias = env("ARMOIRE_KEY_ALIAS") ?: ksProps.getProperty("keyAlias")
                    keyPassword = env("ARMOIRE_KEY_PASSWORD")
                        ?: ksProps.getProperty("keyPassword")
                }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

/**
 * Copie l'APK release sous son nom de livraison : Armoire-v1.0.0.apk.
 * Lancer `./gradlew assembleRelease copyReleaseApk`.
 */
tasks.register("copyReleaseApk") {
    dependsOn("assembleRelease")
    doLast {
        val dir = layout.buildDirectory.dir("outputs/apk/release").get().asFile
        val apk = File(dir, "app-release.apk")
        if (!apk.exists()) {
            throw GradleException("APK release introuvable : ${apk.absolutePath}")
        }
        val v = android.defaultConfig.versionName
        val target = File(dir, "Armoire-v$v.apk")
        apk.copyTo(target, overwrite = true)
        println("APK livré : ${target.absolutePath}")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Caméra + lecture de codes-barres hors ligne
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")

    // OCR hors ligne (modèle latin embarqué, pas de téléchargement)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.compose.ui:ui-tooling-preview")

    // Tests JVM du lecteur d'ordonnance (aucune dépendance Android).
    testImplementation("junit:junit:4.13.2")
}
