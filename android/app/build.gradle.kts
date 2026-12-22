plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

val hermesAbis: List<String> = (project.findProperty("hermesAbi") as String?)
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?: listOf("arm64-v8a")

val hermesVersionCode: Int =
    (project.findProperty("hermesVersionCode") as String?)?.toIntOrNull() ?: 1
val hermesVersionName: String =
    (project.findProperty("hermesVersionName") as String?) ?: "0.1.0"

android {
    namespace = "com.nousresearch.hermes"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nousresearch.hermes"
        minSdk = 24
        targetSdk = 35
        versionCode = hermesVersionCode
        versionName = hermesVersionName

        ndk {
            abiFilters += hermesAbis
        }
    }

    val ksPath = System.getenv("HERMES_KEYSTORE_PATH")
    val ksPass = System.getenv("HERMES_KEYSTORE_PASSWORD")
    val ksAlias = System.getenv("HERMES_KEY_ALIAS")
    val ksKeyPass = System.getenv("HERMES_KEY_PASSWORD")

    signingConfigs {
        if (!ksPath.isNullOrBlank() && !ksPass.isNullOrBlank() && !ksAlias.isNullOrBlank()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = ksPass
                storeType = "PKCS12"
                keyAlias = ksAlias
                keyPassword = ksKeyPass ?: ksPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let {
                signingConfig = it
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

chaquopy {
    defaultConfig {
        version = "3.13"

        val buildPy = project.findProperty("chaquopy.buildPython") as String?
        if (!buildPy.isNullOrBlank()) {
            buildPython(buildPy)
        }

        pip {
            options("--find-links", "$projectDir/wheels")
            install("-r", "$projectDir/requirements-android.txt")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.google.android.material:material:1.12.0")
}
