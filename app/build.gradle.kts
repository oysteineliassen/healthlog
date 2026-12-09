// Rekonstruert fra bibliotekversjonene i app-debug.apk (originalen var ikke med i opplastingen).
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")
}

android {
    namespace = "no.healthlog.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "no.healthlog.app"
        minSdk = 26
        targetSdk = 36
        // Byggnummeret fra GitHub Actions, så hver ny APK har høyere versjon enn forrige.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "1.0.${System.getenv("GITHUB_RUN_NUMBER") ?: "lokal"}"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Fast nøkkel i repoet: uten den lager hver CI-maskin sin egen, og Android nekter da
    // å oppdatere appen (krever avinstallering). Brukes også for release-bygget, siden
    // appen bare installeres direkte (ikke via Play) - da kan release oppdatere en
    // installert debug-versjon uten avinstallering. Ikke hemmelig; ikke bruk den i Play.
    // Egen, hemmelig utgivelsesnøkkel: settes i CI fra GitHub-hemmeligheter (se
    // SIGNERING.md). Uten dem brukes den åpne debug-nøkkelen som før.
    val releaseKeystore = System.getenv("HEALTHLOG_KEYSTORE_FILE")?.takeIf { it.isNotBlank() && file(it).exists() }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("HEALTHLOG_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("HEALTHLOG_KEY_ALIAS")
                keyPassword = System.getenv("HEALTHLOG_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
            // R8 krymper bibliotekene (mest ikonpakken) og fjerner ubrukte ressurser.
            // Appens egen kode beholdes urørt (se proguard-rules.pro), så refleksjon og
            // stakkspor i krasjrapporter fungerer som før.
            isMinifyEnabled = true
            isShrinkResources = true
            // Appkoden er ikke obfuskert, så mapping-fil trengs ikke - og opplastingen
            // ville krevd nettilgang til Firebase fra byggemaskinen.
            configure<com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension> {
                mappingFileUploadEnabled = false
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.navigation:navigation-compose:2.9.4")
    implementation("androidx.datastore:datastore-preferences:1.0.0")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("androidx.health.connect:connect-client:1.1.0")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    implementation("com.android.billingclient:billing-ktx:7.1.1")
    implementation("com.google.firebase:firebase-crashlytics:19.3.0")
    // Tekstgjenkjenning på telefonen for hurtigregistrering fra Garmin-skjermbilder.
    // Modellen hentes av Google Play-tjenester (se meta-data i manifestet), så APK-en
    // blir ikke stor.
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")

    // Røyktesten (app/src/androidTest) - kjøres på emulator i CI.
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
